"""Staff panel: find, suspend and delete accounts, usage statistics and visitors.

Only users with users.is_staff (set in the database, see the README) reach it; everyone else gets a 404.
Staff accounts cannot be suspended or deleted from the panel, the staff member's own included.
"""

from datetime import date, datetime, timedelta

from typing import Literal

from fastapi import APIRouter, Depends, HTTPException, Query, Request
from pydantic import BaseModel
from sqlalchemy import func, literal, or_, select
from sqlalchemy.orm import Session

from .api import MAX_ID, IdPath, current_user, delete_account
from .auth import web_user
from .db import get_db
from .models import Category, DailyVisits, Group, Item, Membership, User, Visit
from .visits import fold_past_days
from .web import render

router = APIRouter()

PAGE_SIZE = 50
# Activity is recorded since early December 2026: an account never seen since counts from that day
NEVER_SEEN_SINCE = date(2026, 12, 1)
DAYS_SHOWN = 30
KINDS = ("task", "event", "list")


def staff_api_user(user: User = Depends(current_user)) -> User:
    if not user.is_staff:
        raise HTTPException(404, "Not Found")
    return user


def staff_web_user(user: User = Depends(web_user)) -> User:
    if not user.is_staff:
        raise HTTPException(404, "Not Found")
    return user


def target_user(db: Session, user_id: int) -> User:
    target = db.get(User, user_id)
    if not target:
        raise HTTPException(404, "User not found")
    if target.is_staff:
        raise HTTPException(403, "Staff accounts are managed in the database")
    return target


# Users

Sort = Literal["created_desc", "created_asc", "seen_desc", "seen_asc", "groups_desc", "groups_asc", "blocks_desc", "blocks_asc"]
SORTS: tuple[str, ...] = Sort.__args__


def sort_column(sort: str):
    field = sort.rsplit("_", 1)[0]
    if field == "seen":  # never seen counts from NEVER_SEEN_SINCE, as displayed
        return func.coalesce(User.last_seen_at, literal(datetime.combine(NEVER_SEEN_SINCE, datetime.min.time())))
    if field == "groups":
        return select(func.count()).where(Membership.user_id == User.id).correlate(User).scalar_subquery()
    if field == "blocks":
        return select(func.count()).where(Item.creator_id == User.id).correlate(User).scalar_subquery()
    return User.created_at


def search_users(db: Session, q: str, page: int = 1, sort: str = "created_desc") -> dict:
    """One page of the accounts whose email or first name contains q (every account when q is empty), in the given order."""
    match = []
    q = q.strip()
    if q:
        pattern = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        match = [or_(User.email.ilike(pattern, escape="\\"), User.first_name.ilike(pattern, escape="\\"))]
    total = db.scalar(select(func.count()).select_from(User).where(*match)) or 0
    pages = max(1, -(-total // PAGE_SIZE))
    page = min(max(page, 1), pages)
    sort = sort if sort in SORTS else "created_desc"
    column, ascending = sort_column(sort), sort.endswith("_asc")
    order = (column.asc(), User.id.asc()) if ascending else (column.desc(), User.id.desc())
    stmt = select(User).where(*match).order_by(*order).offset((page - 1) * PAGE_SIZE).limit(PAGE_SIZE)
    return {"users": user_rows(db, db.scalars(stmt).all()), "total": total, "page": page, "pages": pages, "sort": sort}


def user_rows(db: Session, users: list[User]) -> list[dict]:
    today = date.today()
    ids = [u.id for u in users]
    groups = dict(db.execute(select(Membership.user_id, func.count()).where(Membership.user_id.in_(ids)).group_by(Membership.user_id)).all())
    items = dict(db.execute(select(Item.creator_id, func.count()).where(Item.creator_id.in_(ids)).group_by(Item.creator_id)).all())
    return [
        {
            "id": u.id,
            "email": u.email,
            "first_name": u.first_name,
            "is_staff": u.is_staff,
            "created_at": u.created_at.isoformat(timespec="minutes"),
            "last_seen_at": u.last_seen_at.isoformat(timespec="minutes") if u.last_seen_at else None,
            "last_seen_days": ((today - (u.last_seen_at.date() if u.last_seen_at else NEVER_SEEN_SINCE)).days),
            "suspended_at": u.suspended_at.isoformat(timespec="minutes") if u.suspended_at else None,
            "groups": groups.get(u.id, 0),
            "blocks": items.get(u.id, 0),
        }
        for u in users
    ]


# Statistics

def statistics(db: Session) -> dict:
    """Counts only, never what people wrote. Every query is an aggregate run when the panel is opened."""
    now, today = datetime.now(), date.today()
    fold_past_days(db, today)
    db.commit()

    def count(model, *where) -> int:
        return db.scalar(select(func.count()).select_from(model).where(*where)) or 0

    since = {days: now - timedelta(days=days) for days in (1, 7, 30)}
    members_per_group = select(func.count().label("n")).select_from(Membership).group_by(Membership.group_id).subquery()
    by_kind = {kind: {"total": 0, "d7": 0, "d30": 0} for kind in KINDS}
    for kind, total, d7, d30 in db.execute(
        select(
            Item.kind,
            func.count(),
            func.count().filter(Item.created_at >= since[7]),
            func.count().filter(Item.created_at >= since[30]),
        ).group_by(Item.kind)
    ):
        by_kind[kind] = {"total": total, "d7": d7, "d30": d30}

    # One row per day over the last DAYS_SHOWN days, today included
    first_day = today - timedelta(days=DAYS_SHOWN - 1)
    start = datetime.combine(first_day, datetime.min.time())
    signups = per_day(db, User.created_at, start)
    created = per_day(db, Item.created_at, start)
    visits = {v.day: (v.visitors, v.signed_in) for v in db.scalars(select(DailyVisits).where(DailyVisits.day >= first_day))}
    visits[today] = (count(Visit, Visit.day == today), count(Visit, Visit.day == today, Visit.signed_in))
    days = [first_day + timedelta(days=i) for i in range(DAYS_SHOWN)]
    daily = [
        {
            "day": d.isoformat(),
            "visitors": visits.get(d, (0, 0))[0],
            "signed_in": visits.get(d, (0, 0))[1],
            "signups": signups.get(d, 0),
            "blocks": created.get(d, 0),
        }
        for d in reversed(days)
    ]

    return {
        "users": {
            "total": count(User),
            "new_7d": count(User, User.created_at >= since[7]),
            "new_30d": count(User, User.created_at >= since[30]),
            "active_1d": count(User, User.last_seen_at >= since[1]),
            "active_7d": count(User, User.last_seen_at >= since[7]),
            "active_30d": count(User, User.last_seen_at >= since[30]),
            "suspended": count(User, User.suspended_at.is_not(None)),
            "staff": count(User, User.is_staff),
        },
        "groups": {
            "total": count(Group),
            "new_30d": count(Group, Group.created_at >= since[30]),
            "avg_members": round(db.scalar(select(func.avg(members_per_group.c.n))) or 0, 1),
            "max_members": db.scalar(select(func.max(members_per_group.c.n))) or 0,
            "categories": count(Category),
        },
        "blocks": {
            "total": sum(k["total"] for k in by_kind.values()),
            "by_kind": by_kind,
            "recurring": count(Item, Item.recurrence != "none"),
            "hidden": count(Item, Item.hidden),
            "with_category": count(Item, Item.category_id.is_not(None)),
        },
        "visitors": {
            "today": visits[today][0],
            "avg_7d": round(sum(d["visitors"] for d in daily[:7]) / 7, 1),
            "total_30d": sum(d["visitors"] for d in daily),
        },
        "daily": daily,
    }


def per_day(db: Session, column, start: datetime) -> dict[date, int]:
    day = func.date(column)
    rows = db.execute(select(day, func.count()).where(column >= start).group_by(day)).all()
    # PostgreSQL returns dates, SQLite strings
    return {d if isinstance(d, date) else date.fromisoformat(d): n for d, n in rows}


# API

class SuspendIn(BaseModel):
    suspended: bool


@router.get("/api/admin/users")
def api_users(
    q: str = Query(default="", max_length=255),
    page: int = Query(default=1, ge=1, le=MAX_ID),
    sort: Sort = "created_desc",
    _: User = Depends(staff_api_user),
    db: Session = Depends(get_db),
):
    return search_users(db, q, page, sort)


@router.patch("/api/admin/users/{user_id}")
def api_suspend(user_id: IdPath, data: SuspendIn, _: User = Depends(staff_api_user), db: Session = Depends(get_db)):
    """Suspend (sessions stop working at once, sign-in refused) or reactivate an account."""
    target = target_user(db, user_id)
    if data.suspended and not target.suspended_at:
        target.suspended_at = datetime.now()
    elif not data.suspended:
        target.suspended_at = None
    db.commit()
    return user_rows(db, [target])[0]


@router.delete("/api/admin/users/{user_id}", status_code=204)
def api_delete(user_id: IdPath, _: User = Depends(staff_api_user), db: Session = Depends(get_db)):
    delete_account(db, target_user(db, user_id))


@router.get("/api/admin/stats")
def api_stats(_: User = Depends(staff_api_user), db: Session = Depends(get_db)):
    return statistics(db)


# Page

@router.get("/admin")
def admin_page(
    request: Request, q: str = "", page: int = 1, sort: str = "created_desc", user: User = Depends(staff_web_user), db: Session = Depends(get_db)
):
    q = q[:255]
    result = search_users(db, q, min(max(page, 1), MAX_ID), sort)
    return render(request, "admin.html", user, q=q, result=result, sorts=SORTS, stats=statistics(db))
