import hashlib
import hmac
import os
import re
from datetime import datetime, timedelta

from fastapi import Depends, Request
from itsdangerous import BadSignature, URLSafeSerializer
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from .config import SECRET_KEY
from .db import get_db
from .models import User

serializer = URLSafeSerializer(SECRET_KEY, salt="auth")


class LoginRequired(Exception):
    pass


class AccountSuspended(Exception):
    """A request carrying the session of a suspended account (403 on the API, back to the sign-in page on the site)."""


LAST_SEEN_STEP = timedelta(hours=1)  # last_seen_at is written at most once per hour and user


def _scrypt(password: str, salt: bytes) -> bytes:
    return hashlib.scrypt(password.encode(), salt=salt, n=2**14, r=8, p=1)


def hash_password(password: str) -> str:
    salt = os.urandom(16)
    return f"{salt.hex()}${_scrypt(password, salt).hex()}"


# name@domain.tld: no spaces, quotes or brackets in the name; letters, digits and inner hyphens in the domain labels
EMAIL_RE = re.compile(r"[^@\s\x00-\x1f\"<>()\[\],;:\\]{1,64}@(?=.{1,253}$)(?:[^\W_](?:[\w-]{0,61}[^\W_])?\.)+[^\W\d_]{2,63}")


def email_valid(email: str) -> bool:
    return EMAIL_RE.fullmatch(email.strip()) is not None


def password_strong(password: str) -> bool:
    """At least 8 characters, one digit and one special character (neither a letter, a digit nor a space)."""
    return (
        len(password) >= 8
        and any(c in "0123456789" for c in password)
        and any(not c.isalnum() and not c.isspace() for c in password)
    )


def make_token(user_id: int) -> str:
    return serializer.dumps(user_id)


# Hashed when the email is unknown, so an unknown email takes as long to refuse as a wrong password
_DUMMY_HASH = hash_password(os.urandom(16).hex())


def authenticate(db: Session, email: str, password: str) -> User | None:
    user = db.scalar(select(User).where(func.lower(User.email) == email.strip().lower()))
    salt, digest = (user.password_hash if user else _DUMMY_HASH).split("$")
    ok = hmac.compare_digest(_scrypt(password, bytes.fromhex(salt)).hex(), digest)
    return user if user and ok else None


def create_user(db: Session, email: str, password: str, first_name: str, language: str) -> User | None:
    email = email.strip().lower()
    if db.scalar(select(User).where(User.email == email)):
        return None
    user = User(email=email, password_hash=hash_password(password), first_name=first_name.strip(), language=language)
    db.add(user)
    db.commit()
    return user


def user_id_from_token(request: Request) -> int | None:
    """The id in the request's token (bearer header or cookie), without any database access."""
    header = request.headers.get("Authorization", "")
    token = header[7:] if header.startswith("Bearer ") else request.cookies.get("token")
    try:
        return serializer.loads(token) if token else None
    except BadSignature:
        return None


def optional_user(request: Request, db: Session = Depends(get_db)) -> User | None:
    user_id = user_id_from_token(request)
    user = db.get(User, user_id) if user_id is not None else None
    if user and user.suspended_at:
        raise AccountSuspended()
    now = datetime.now()
    if user and (not user.last_seen_at or now - user.last_seen_at >= LAST_SEEN_STEP):
        user.last_seen_at = now
        db.commit()
    return user


def web_user(user: User | None = Depends(optional_user)) -> User:
    if not user:
        raise LoginRequired()
    return user
