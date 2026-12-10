from pathlib import Path

from fastapi import APIRouter, Depends, Form, Request
from fastapi.responses import RedirectResponse
from fastapi.templating import Jinja2Templates
from jinja2 import pass_context
from sqlalchemy import select
from sqlalchemy.orm import Session

from .api import EMAIL_MAX, PASSWORD_MAX, IdPath, get_group, group_json, groups_needing_admin, invited_group, join_group
from .auth import authenticate, create_user, email_valid, make_token, optional_user, password_strong, web_user
from .db import get_db
from .i18n import DEFAULT_LANGUAGE, LANGUAGES, STRINGS, translate
from .models import Group, Membership, User
from .ratelimit import RateLimited, check_login, check_register, login_failed, login_succeeded

templates = Jinja2Templates(directory=Path(__file__).parent / "templates")
templates.env.globals["t"] = pass_context(lambda ctx, key, **values: translate(ctx["lang"], key, **values))
templates.env.globals["languages"] = LANGUAGES
router = APIRouter()


def render(request: Request, name: str, user: User | None = None, status_code: int = 200, **ctx):
    lang = user.language if user else ctx.pop("lang", None) or request.query_params.get("lang")
    lang = lang if lang in LANGUAGES else DEFAULT_LANGUAGE
    return templates.TemplateResponse(request, name, {"user": user, "lang": lang, "strings": STRINGS[lang], **ctx}, status_code)


def safe_next(url: str) -> str:
    return url if url.startswith("/") and not url.startswith("//") else "/groups"


def logged_in(user: User, next_url: str) -> RedirectResponse:
    response = RedirectResponse(safe_next(next_url), 303)
    response.set_cookie("token", make_token(user.id), httponly=True, samesite="lax", max_age=60 * 60 * 24 * 365)
    return response


@router.get("/")
def index(user: User | None = Depends(optional_user)):
    return RedirectResponse("/groups" if user else "/login")


@router.get("/login")
def login_page(request: Request, next: str = "/groups", suspended: bool = False):
    return render(request, "auth.html", mode="login", next=next, error="error_suspended" if suspended else None)


@router.post("/login")
def login(
    request: Request,
    email: str = Form(max_length=EMAIL_MAX),
    password: str = Form(max_length=PASSWORD_MAX),
    next: str = Form("/groups", max_length=2000),
    language: str = Form(DEFAULT_LANGUAGE, max_length=10),
    db: Session = Depends(get_db),
):
    ctx = {"mode": "login", "next": next, "email": email, "lang": language}
    try:
        check_login(request, email)
    except RateLimited as e:
        return render(request, "auth.html", status_code=429, error="error_too_many", error_values={"minutes": e.minutes}, **ctx)
    user = authenticate(db, email, password)
    if not user:
        login_failed(email)
        return render(request, "auth.html", status_code=400, error="error_credentials", **ctx)
    login_succeeded(email)
    if user.suspended_at:
        return render(request, "auth.html", status_code=403, error="error_suspended", **ctx)
    return logged_in(user, next)


@router.get("/register")
def register_page(request: Request, next: str = "/groups"):
    return render(request, "auth.html", mode="register", next=next)


@router.post("/register")
def register(
    request: Request,
    email: str = Form(max_length=EMAIL_MAX),
    password: str = Form(max_length=PASSWORD_MAX),
    password_confirm: str = Form(max_length=PASSWORD_MAX),
    first_name: str = Form(max_length=100),
    next: str = Form("/groups", max_length=2000),
    language: str = Form(DEFAULT_LANGUAGE, max_length=10),
    db: Session = Depends(get_db),
):
    language = language if language in LANGUAGES else DEFAULT_LANGUAGE
    ctx = {"mode": "register", "next": next, "email": email, "first_name": first_name, "lang": language}
    error = (
        "error_email_invalid" if not email_valid(email)
        else "error_password_weak" if not password_strong(password)
        else "error_password_mismatch" if password != password_confirm
        else None
    )
    if error:
        return render(request, "auth.html", status_code=400, error=error, **ctx)
    try:
        check_register(request)
    except RateLimited as e:
        return render(request, "auth.html", status_code=429, error="error_too_many", error_values={"minutes": e.minutes}, **ctx)
    user = create_user(db, email, password, first_name, language)
    if not user:
        return render(request, "auth.html", status_code=400, error="error_email_taken", **ctx)
    return logged_in(user, next)


@router.post("/logout")
def logout():
    response = RedirectResponse("/login", 303)
    response.delete_cookie("token")
    return response


@router.get("/groups")
def groups_page(request: Request, user: User = Depends(web_user), db: Session = Depends(get_db)):
    groups = db.scalars(select(Group).join(Membership).where(Membership.user_id == user.id).order_by(Group.name)).all()
    return render(request, "groups.html", user, groups=groups)


@router.get("/groups/{group_id}")
def group_page(group_id: IdPath, request: Request, user: User = Depends(web_user), db: Session = Depends(get_db)):
    group = get_group(db, group_id, user)
    return render(request, "group.html", user, group=group, data=group_json(group, str(request.base_url)))


@router.get("/groups/{group_id}/settings")
def settings_page(group_id: IdPath, request: Request, user: User = Depends(web_user), db: Session = Depends(get_db)):
    group = get_group(db, group_id, user)
    data = group_json(group, str(request.base_url))
    return render(request, "settings.html", user, group=group, data=data, me=db.get(Membership, (group_id, user.id)))


@router.get("/profile")
def profile_page(request: Request, user: User = Depends(web_user), db: Session = Depends(get_db), delete: bool = False):
    # the delete dialog asks to name a new admin for each group the user is the only admin of
    return render(request, "profile.html", user, open_delete=delete, successions=groups_needing_admin(db, user))


@router.get("/delete-account")
def delete_account_page(request: Request, user: User | None = Depends(optional_user)):
    """Public page explaining how to delete an account (the URL given to the Play Store)."""
    return render(request, "delete_account.html", user)


@router.get("/join/{token}")
def join_page(token: str, request: Request, user: User = Depends(web_user), db: Session = Depends(get_db)):
    """Only shows the invitation: joining is a POST, so a link or an image cannot make someone join."""
    group = invited_group(db, token)
    if db.get(Membership, (group.id, user.id)):
        return RedirectResponse(f"/groups/{group.id}", 303)
    return render(request, "join.html", user, group=group, token=token)


@router.post("/join/{token}")
def join(token: str, user: User = Depends(web_user), db: Session = Depends(get_db)):
    return RedirectResponse(f"/groups/{join_group(db, token, user).id}", 303)
