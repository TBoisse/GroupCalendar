"""Visitors per day, without cookies.

A visitor is a hash of the day, the secret key and either the signed-in user (site or app, so the count is exact
for them) or, for everyone else, the IP address and the browser. Only today's hashes are stored, to tell new
visitors from known ones: past days are folded into one count per day and their hashes deleted.
"""

import hashlib
import hmac
import re
import threading
from datetime import date

from fastapi import Request
from sqlalchemy import delete, func, select
from sqlalchemy.orm import Session

from .auth import user_id_from_token
from .config import SECRET_KEY
from .db import SessionLocal
from .models import DailyVisits, Visit
from .ratelimit import client_ip

SKIPPED_PATHS = ("/static/", "/uploads/", "/favicon")
BOTS = re.compile(r"bot|crawl|spider|slurp|preview|monitor|curl|wget|python|go-http|headless", re.I)

_lock = threading.Lock()
_day: date | None = None
_seen: set[str] = set()  # today's visitors already stored, so a visitor costs one database write per day
_folded: date | None = None  # last day the previous days were folded


def visitor_key(request: Request, day: date) -> tuple[str, bool] | None:
    """(hash, signed in) for a request worth counting, None for assets and robots."""
    if request.url.path.startswith(SKIPPED_PATHS):
        return None
    agent = request.headers.get("user-agent", "")
    if not agent or BOTS.search(agent):
        return None
    user_id = user_id_from_token(request)
    who = f"user:{user_id}" if user_id is not None else f"ip:{client_ip(request)}|{agent}|{request.headers.get('accept-language', '')}"
    digest = hmac.new(SECRET_KEY.encode(), f"{day.isoformat()}|{who}".encode(), hashlib.sha256).hexdigest()
    return digest, user_id is not None


def is_new(key: str, today: date) -> bool:
    """True the first time this process sees the visitor today (the database decides after a restart)."""
    global _day
    with _lock:
        if _day != today:
            _day = today
            _seen.clear()
        if key in _seen:
            return False
        _seen.add(key)
        return True


def record(key: str, signed_in: bool, today: date) -> None:
    global _folded
    with SessionLocal() as db:
        db.merge(Visit(day=today, visitor=key, signed_in=signed_in))
        if _folded != today:  # first visitor of the day
            fold_past_days(db, today)
            _folded = today
        db.commit()


def fold_past_days(db: Session, today: date) -> None:
    """Turn the hashes of the days before today into one count per day, then forget them."""
    rows = db.execute(
        select(Visit.day, func.count(), func.count().filter(Visit.signed_in)).where(Visit.day < today).group_by(Visit.day)
    ).all()
    for day, visitors, signed_in in rows:
        known = db.get(DailyVisits, day)
        if known:
            known.visitors += visitors
            known.signed_in += signed_in
        else:
            db.add(DailyVisits(day=day, visitors=visitors, signed_in=signed_in))
    if rows:
        db.execute(delete(Visit).where(Visit.day < today))
