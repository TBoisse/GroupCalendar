import os
import secrets
from datetime import date, datetime, time
from typing import Annotated, Literal

from fastapi import APIRouter, Depends, HTTPException, Path, Request, Response, UploadFile
from pydantic import BaseModel, Field, field_validator
from sqlalchemy import select
from sqlalchemy.orm import Session, selectinload

from .auth import authenticate, create_user, email_valid, make_token, optional_user, password_strong
from .config import UPLOAD_DIR
from .db import get_db
from .models import Category, Completion, Group, Item, Membership, User, new_invite_token
from .images import MAX_BYTES, InvalidImage, clean_photo
from .ratelimit import RateLimited, check_login, check_register, login_failed, login_succeeded
from .recurrence import occurrences

router = APIRouter(prefix="/api")

DEFAULT_COLOR = "#94B4EB"
Language = Literal["fr", "en", "es"]
EditPolicy = Literal["all", "creator"]
LIST_MARKERS = "-*+?!"
# Ids are PostgreSQL INTEGER columns: a value outside their range is a 422, not a database error
MAX_ID = 2**31 - 1
Id = Annotated[int, Field(ge=1, le=MAX_ID)]
IdPath = Annotated[int, Path(ge=1, le=MAX_ID)]
# Text limits: generous for real use, small enough that nobody can bloat the database or the responses
GROUP_DESCRIPTION_MAX = 2000
ITEM_DESCRIPTION_MAX = 5000
EMAIL_MAX = 255
PASSWORD_MAX = 128


def current_user(user: User | None = Depends(optional_user)) -> User:
    if not user:
        raise HTTPException(401, "Not authenticated")
    return user


# Serializers

def user_json(u: User) -> dict:
    return {
        "id": u.id,
        "email": u.email,
        "first_name": u.first_name,
        "photo_url": f"/uploads/{u.photo}" if u.photo else None,
        "language": u.language,
    }


def member_json(m: Membership) -> dict:
    return {**user_json(m.user), "nickname": m.nickname, "display_name": m.display_name, "is_admin": m.is_admin}


def group_json(g: Group, base_url: str) -> dict:
    return {
        "id": g.id,
        "name": g.name,
        "description": g.description,
        "auto_list": g.auto_list,
        "edit_policy": g.edit_policy,
        "invite_url": f"{base_url}join/{g.invite_token}",
        "members": [member_json(m) for m in g.memberships],
        "categories": [{"id": c.id, "name": c.name, "color": c.color} for c in g.categories],
    }


def item_json(item: Item, start: datetime, done_days: set[date], editable: bool = True, checkable: bool = True) -> dict:
    return {
        "id": item.id,
        "kind": item.kind,
        "title": item.title,
        "description": item.description,
        "all_day": item.all_day,
        "start": start.isoformat(),
        "end": (start + (item.end_at - item.start_at)).isoformat(),
        "series_start": item.start_at.isoformat(),
        "series_end": item.end_at.isoformat(),
        "recurrence": item.recurrence,
        "monthly_mode": item.monthly_mode,
        "recurrence_until": item.recurrence_until.isoformat() if item.recurrence_until else None,
        "category_id": item.category_id,
        "color": item.category.color if item.category else DEFAULT_COLOR,
        "creator_id": item.creator_id,
        "people": [u.id for u in item.people],
        "hidden": item.hidden,
        "done": start.date() in done_days,
        "checked": item.checked_lines.get(check_key(item, start.date()), []) if item.kind == "list" else [],
        "can_edit": editable,
        "can_check": item.kind == "list" and checkable,
    }


# Access helpers

def get_group(db: Session, group_id: int, user: User) -> Group:
    membership = db.get(Membership, (group_id, user.id))
    if not membership:
        raise HTTPException(404, "Group not found")
    return membership.group


def get_admin_group(db: Session, group_id: int, user: User) -> Group:
    """Only admins change the group settings (details, options, invite link, colors, admins)."""
    group = get_group(db, group_id, user)
    if not db.get(Membership, (group_id, user.id)).is_admin:
        raise HTTPException(403, "Only the group admins can do this")
    return group


def groups_needing_admin(db: Session, user: User) -> list[Group]:
    """Groups the user is the only admin of while other members remain: someone must be promoted first."""
    groups = db.scalars(select(Group).join(Membership).where(Membership.user_id == user.id, Membership.is_admin)).all()
    return [
        g for g in groups
        if len(g.memberships) > 1 and not any(m.is_admin for m in g.memberships if m.user_id != user.id)
    ]


def get_item(db: Session, item_id: int, user: User) -> Item:
    item = db.get(Item, item_id)
    if not item:
        raise HTTPException(404, "Item not found")
    get_group(db, item.group_id, user)
    if not can_see(item, user):
        raise HTTPException(404, "Item not found")
    return item


def get_editable_item(db: Session, item_id: int, user: User) -> Item:
    item = get_item(db, item_id, user)
    if not can_edit(item, get_group(db, item.group_id, user), user):
        raise HTTPException(403, "Only the creator can modify this item")
    return item


def can_edit(item: Item, group: Group, user: User) -> bool:
    # an item whose creator deleted their account is open to the whole group
    return group.edit_policy == "all" or item.creator_id in (user.id, None)


def can_see(item: Item, user: User) -> bool:
    """A hidden item only exists for its participants."""
    return not item.hidden or user in item.people


def can_check(item: Item, user: User) -> bool:
    """List participants can tick lines; a list without participants is open to the whole group."""
    return not item.people or user in item.people


# Lists: every description line starts with the same marker, one of LIST_MARKERS

def validate_list(description: str) -> None:
    if description and (description[0] not in LIST_MARKERS or any(line[:1] != description[0] for line in description.split("\n"))):
        raise HTTPException(422, f"Every line of a list must start with the same marker ({LIST_MARKERS})")


def check_key(item: Item, day: date) -> str:
    """Each occurrence of a repeating list has its own checks."""
    return "once" if item.recurrence == "none" else day.isoformat()


def line_text(line: str) -> str:
    return line[1:].strip()


def remap_checked(old_description: str, checked: list[int], new_description: str) -> list[int]:
    """Keep lines checked across an edit by matching their text."""
    old_lines = old_description.split("\n")
    pending = [line_text(old_lines[i]) for i in checked if i < len(old_lines)]
    result = []
    for i, line in enumerate(new_description.split("\n") if new_description else []):
        if line_text(line) in pending:
            pending.remove(line_text(line))
            result.append(i)
    return result


def get_category(db: Session, category_id: int, user: User) -> Category:
    category = db.get(Category, category_id)
    if not category:
        raise HTTPException(404, "Category not found")
    get_admin_group(db, category.group_id, user)
    return category


def invited_group(db: Session, token: str) -> Group:
    group = db.scalar(select(Group).where(Group.invite_token == token))
    if not group:
        raise HTTPException(404, "Invalid invite link")
    return group


def join_group(db: Session, token: str, user: User) -> Group:
    group = invited_group(db, token)
    if not db.get(Membership, (group.id, user.id)):
        db.add(Membership(group_id=group.id, user_id=user.id))
        db.commit()
    return group


# Auth and profile

class RegisterIn(BaseModel):
    email: str = Field(min_length=3, max_length=EMAIL_MAX)
    password: str = Field(max_length=PASSWORD_MAX)
    first_name: str = Field(min_length=1, max_length=100)
    language: Language = "fr"

    @field_validator("email")
    @classmethod
    def valid_email(cls, value: str) -> str:
        if not email_valid(value):
            raise ValueError("Invalid email address")
        return value

    @field_validator("password")
    @classmethod
    def strong_password(cls, value: str) -> str:
        if not password_strong(value):
            raise ValueError("Password needs at least 8 characters, a digit and a special character")
        return value


class LoginIn(BaseModel):
    email: str = Field(max_length=EMAIL_MAX)
    password: str = Field(max_length=PASSWORD_MAX)


def too_many(e: RateLimited) -> HTTPException:
    return HTTPException(429, f"Too many attempts, try again in {e.minutes} min", headers={"Retry-After": str(e.retry_after)})


@router.post("/auth/register")
def register(data: RegisterIn, request: Request, db: Session = Depends(get_db)):
    try:
        check_register(request)
    except RateLimited as e:
        raise too_many(e)
    user = create_user(db, data.email, data.password, data.first_name, data.language)
    if not user:
        raise HTTPException(409, "Email already registered")
    return {"token": make_token(user.id), "user": user_json(user)}


@router.post("/auth/login")
def login(data: LoginIn, request: Request, db: Session = Depends(get_db)):
    try:
        check_login(request, data.email)
    except RateLimited as e:
        raise too_many(e)
    user = authenticate(db, data.email, data.password)
    if not user:
        login_failed(data.email)
        raise HTTPException(401, "Invalid email or password")
    login_succeeded(data.email)
    if user.suspended_at:
        raise HTTPException(403, "This account is suspended")
    return {"token": make_token(user.id), "user": user_json(user)}


class ProfileIn(BaseModel):
    first_name: str | None = Field(default=None, min_length=1, max_length=100)
    language: Language | None = None


@router.get("/me")
def me(user: User = Depends(current_user)):
    return user_json(user)


@router.patch("/me")
def update_me(data: ProfileIn, user: User = Depends(current_user), db: Session = Depends(get_db)):
    if data.first_name is not None:
        user.first_name = data.first_name.strip()
    if data.language is not None:
        user.language = data.language
    db.commit()
    return user_json(user)


@router.post("/me/photo")
def upload_photo(file: UploadFile, user: User = Depends(current_user), db: Session = Depends(get_db)):
    content = file.file.read(MAX_BYTES + 1)
    if len(content) > MAX_BYTES:
        raise HTTPException(413, "Image too large (5 MB max)")
    try:
        content, ext = clean_photo(content)
    except InvalidImage as e:
        raise HTTPException(415, str(e))
    name = f"{secrets.token_hex(12)}.{ext}"
    with open(os.path.join(UPLOAD_DIR, name), "wb") as f:
        f.write(content)
    if user.photo:
        try:
            os.remove(os.path.join(UPLOAD_DIR, user.photo))
        except OSError:
            pass
    user.photo = name
    db.commit()
    return user_json(user)


@router.delete("/me", status_code=204)
def delete_me(response: Response, user: User = Depends(current_user), db: Session = Depends(get_db)):
    """Delete the account: the items it created or is the only participant of, and the groups left without members.
    Refused (409) while the user is the only admin of a group that has other members: promote one of them first."""
    orphaned = groups_needing_admin(db, user)
    if orphaned:
        names = ", ".join(g.name for g in orphaned)
        raise HTTPException(409, f"You are the only admin of {names}: make another member admin first")
    delete_account(db, user)
    response.delete_cookie("token")


def delete_account(db: Session, user: User) -> None:
    """Remove a user and what only they used. In a group they were the only admin of (deleted by the staff),
    the longest-standing member becomes admin."""
    for group in groups_needing_admin(db, user):
        next(m for m in group.memberships if m.user_id != user.id).is_admin = True
    group_ids = db.scalars(select(Membership.group_id).where(Membership.user_id == user.id)).all()
    for item in db.scalars(select(Item).where(Item.creator_id == user.id)).all():
        db.delete(item)
    for item in db.scalars(select(Item).where(Item.people.contains(user))).all():
        if item.creator_id != user.id and len(item.people) == 1:
            db.delete(item)
    for membership in db.scalars(select(Membership).where(Membership.user_id == user.id)).all():
        db.delete(membership)
    db.flush()
    for group in db.scalars(select(Group).where(Group.id.in_(group_ids))).all():
        if not db.scalar(select(Membership.user_id).where(Membership.group_id == group.id).limit(1)):
            db.delete(group)  # its items and completions go with it (ON DELETE CASCADE)
    photo = user.photo
    db.delete(user)
    db.commit()
    if photo:
        try:
            os.remove(os.path.join(UPLOAD_DIR, photo))
        except OSError:
            pass


# Groups

class GroupIn(BaseModel):
    name: str = Field(min_length=1, max_length=100)
    description: str = Field(default="", max_length=GROUP_DESCRIPTION_MAX)
    auto_list: bool = True
    edit_policy: EditPolicy = "all"


class GroupPatch(BaseModel):
    name: str | None = Field(default=None, min_length=1, max_length=100)
    description: str | None = Field(default=None, max_length=GROUP_DESCRIPTION_MAX)
    auto_list: bool | None = None
    edit_policy: EditPolicy | None = None


class NicknameIn(BaseModel):
    nickname: str = Field(default="", max_length=100)


class AdminIn(BaseModel):
    is_admin: bool


class CategoryIn(BaseModel):
    name: str = Field(min_length=1, max_length=50)
    color: str = Field(pattern=r"^#[0-9a-fA-F]{6}$")


@router.get("/groups")
def list_groups(request: Request, user: User = Depends(current_user), db: Session = Depends(get_db)):
    groups = db.scalars(select(Group).join(Membership).where(Membership.user_id == user.id).order_by(Group.name))
    return [group_json(g, str(request.base_url)) for g in groups]


@router.post("/groups")
def create_group(data: GroupIn, request: Request, user: User = Depends(current_user), db: Session = Depends(get_db)):
    group = Group(name=data.name.strip(), description=data.description.strip(), auto_list=data.auto_list, edit_policy=data.edit_policy)
    group.memberships.append(Membership(user=user, is_admin=True))
    db.add(group)
    db.commit()
    return group_json(group, str(request.base_url))


@router.get("/groups/{group_id}")
def read_group(group_id: IdPath, request: Request, user: User = Depends(current_user), db: Session = Depends(get_db)):
    return group_json(get_group(db, group_id, user), str(request.base_url))


@router.patch("/groups/{group_id}")
def update_group(group_id: IdPath, data: GroupPatch, request: Request, user: User = Depends(current_user), db: Session = Depends(get_db)):
    group = get_admin_group(db, group_id, user)
    if data.name is not None:
        group.name = data.name.strip()
    if data.description is not None:
        group.description = data.description.strip()
    if data.auto_list is not None:
        group.auto_list = data.auto_list
    if data.edit_policy is not None:
        group.edit_policy = data.edit_policy
    db.commit()
    return group_json(group, str(request.base_url))


@router.post("/groups/{group_id}/invite")
def regenerate_invite(group_id: IdPath, request: Request, user: User = Depends(current_user), db: Session = Depends(get_db)):
    """Replace the invite link: the previous one stops working at once."""
    group = get_admin_group(db, group_id, user)
    group.invite_token = new_invite_token()
    db.commit()
    return group_json(group, str(request.base_url))


@router.patch("/groups/{group_id}/me")
def update_nickname(group_id: IdPath, data: NicknameIn, user: User = Depends(current_user), db: Session = Depends(get_db)):
    get_group(db, group_id, user)
    membership = db.get(Membership, (group_id, user.id))
    membership.nickname = data.nickname.strip() or None
    db.commit()
    return member_json(membership)


@router.patch("/groups/{group_id}/members/{user_id}")
def set_admin(group_id: IdPath, user_id: IdPath, data: AdminIn, user: User = Depends(current_user), db: Session = Depends(get_db)):
    """Admins promote members to admin or remove the role (their own included), as long as one admin remains."""
    group = get_admin_group(db, group_id, user)
    membership = db.get(Membership, (group_id, user_id))
    if not membership:
        raise HTTPException(404, "Member not found")
    if not data.is_admin and membership.is_admin and not any(m.is_admin for m in group.memberships if m.user_id != user_id):
        raise HTTPException(409, "A group needs at least one admin")
    membership.is_admin = data.is_admin
    db.commit()
    return member_json(membership)


@router.delete("/groups/{group_id}/members/{user_id}", status_code=204)
def remove_member(group_id: IdPath, user_id: IdPath, user: User = Depends(current_user), db: Session = Depends(get_db)):
    """Admins remove another member, admins included. The items they created stay, open to the whole group;
    they leave the participants, and the hidden items nobody else takes part in go."""
    get_admin_group(db, group_id, user)
    if user_id == user.id:
        raise HTTPException(422, "You cannot remove yourself")
    membership = db.get(Membership, (group_id, user_id))
    if not membership:
        raise HTTPException(404, "Member not found")
    removed = membership.user
    for item in db.scalars(select(Item).where(Item.group_id == group_id).options(selectinload(Item.people))).all():
        if item.creator_id == user_id:
            item.creator_id = None
        if removed in item.people:
            item.people.remove(removed)
            if item.hidden and not item.people:
                db.delete(item)
    db.delete(membership)
    db.commit()


@router.get("/join/{token}")
def invite_preview(token: str, user: User = Depends(current_user), db: Session = Depends(get_db)):
    """What an invite link leads to, without joining: clients ask before calling POST."""
    group = invited_group(db, token)
    return {
        "id": group.id,
        "name": group.name,
        "description": group.description,
        "member_count": len(group.memberships),
        "is_member": db.get(Membership, (group.id, user.id)) is not None,
    }


@router.post("/join/{token}")
def join(token: str, request: Request, user: User = Depends(current_user), db: Session = Depends(get_db)):
    return group_json(join_group(db, token, user), str(request.base_url))


@router.post("/groups/{group_id}/categories")
def create_category(group_id: IdPath, data: CategoryIn, user: User = Depends(current_user), db: Session = Depends(get_db)):
    get_admin_group(db, group_id, user)
    category = Category(group_id=group_id, name=data.name.strip(), color=data.color.lower())
    db.add(category)
    db.commit()
    return {"id": category.id, "name": category.name, "color": category.color}


@router.patch("/categories/{category_id}")
def update_category(category_id: IdPath, data: CategoryIn, user: User = Depends(current_user), db: Session = Depends(get_db)):
    category = get_category(db, category_id, user)
    category.name, category.color = data.name.strip(), data.color.lower()
    db.commit()
    return {"id": category.id, "name": category.name, "color": category.color}


@router.delete("/categories/{category_id}", status_code=204)
def delete_category(category_id: IdPath, user: User = Depends(current_user), db: Session = Depends(get_db)):
    db.delete(get_category(db, category_id, user))
    db.commit()


# Items

class ItemIn(BaseModel):
    kind: Literal["task", "event", "list"]
    title: str = Field(min_length=1, max_length=200)
    description: str = Field(default="", max_length=ITEM_DESCRIPTION_MAX)
    all_day: bool = True
    start: datetime
    end: datetime
    category_id: Id | None = None
    recurrence: Literal["none", "weekly", "monthly"] = "none"
    monthly_mode: Literal["date", "weekday"] = "date"
    people: list[Id] = []
    occurrence: date | None = None  # occurrence the edit was made from (defaults to today)
    hidden: bool | None = None  # only the participants see it; None keeps the current value (clients without the option)


class DoneIn(BaseModel):
    day: date
    done: bool


class CheckIn(BaseModel):
    day: date  # occurrence start day
    line: int = Field(ge=0)
    text: str = Field(max_length=ITEM_DESCRIPTION_MAX)  # the line as the client sees it, rejected if the list changed meanwhile
    checked: bool


def apply_item(db: Session, item: Item, data: ItemIn, group: Group) -> None:
    all_day = data.all_day or data.kind != "event"
    start, end = data.start.replace(tzinfo=None), data.end.replace(tzinfo=None)
    if all_day:
        start, end = datetime.combine(start.date(), time.min), datetime.combine(end.date(), time.min)
    if end < start:
        raise HTTPException(422, "End must be after start")
    if data.category_id is not None and data.category_id not in {c.id for c in group.categories}:
        raise HTTPException(422, "Unknown category")
    members = {m.user_id: m.user for m in group.memberships}
    people = [members[uid] for uid in dict.fromkeys(data.people) if uid in members]
    hidden = bool(item.hidden) if data.hidden is None else data.hidden
    if hidden and not people:
        raise HTTPException(422, "A hidden item needs participants")
    # Setting "never" from an occurrence of a series stops it there: that occurrence and the earlier ones stay, later ones go
    recurrence, until = data.recurrence, None
    cutoff = data.occurrence or date.today()
    if recurrence == "none" and item.recurrence_until:
        recurrence, until = item.recurrence, item.recurrence_until  # already stopped: the form shows "never", keep the end
    elif recurrence == "none" and item.recurrence not in (None, "none") and item.start_at.date() < cutoff and start.date() < cutoff:
        recurrence, until = item.recurrence, cutoff
    description = data.description.strip()
    checked = {}
    if data.kind == "list":
        validate_list(description)
        if item.kind == "list":
            old = item.checked_lines
            # one-off <-> repeating: the one-off occurrence is the first of the series, its checks follow it;
            # later occurrences have no checks yet
            if item.recurrence == "none" and recurrence != "none":
                old = {start.date().isoformat(): old["once"]} if "once" in old else {}
            elif item.recurrence != "none" and recurrence == "none":
                first = old.get(item.start_at.date().isoformat())
                old = {"once": first} if first else {}
            remapped = {key: remap_checked(item.description, lines, description) for key, lines in old.items()}
            checked = {key: lines for key, lines in remapped.items() if lines}
    item.checked_lines = checked
    item.kind, item.title, item.description = data.kind, data.title.strip(), description
    item.all_day, item.start_at, item.end_at = all_day, start, end
    item.category_id, item.recurrence, item.monthly_mode = data.category_id, recurrence, data.monthly_mode
    item.recurrence_until = until
    item.people, item.hidden = people, hidden


@router.get("/groups/{group_id}/occurrences")
def list_occurrences(group_id: IdPath, start: date, end: date, user: User = Depends(current_user), db: Session = Depends(get_db)):
    group = get_group(db, group_id, user)
    if (end - start).days > 400:
        raise HTTPException(422, "Range too large")
    range_start, range_end = datetime.combine(start, time.min), datetime.combine(end, time.max)
    items = db.scalars(
        select(Item)
        .where(Item.group_id == group_id, Item.start_at <= range_end)
        .options(selectinload(Item.people), selectinload(Item.completions), selectinload(Item.category))
    )
    result = []
    for item in items:
        if not can_see(item, user):
            continue
        done_days = {c.day for c in item.completions}
        editable, checkable = can_edit(item, group, user), can_check(item, user)
        result += [item_json(item, s, done_days, editable, checkable) for s in occurrences(item, range_start, range_end)]
    return sorted(result, key=lambda o: (o["start"], o["title"]))


@router.post("/groups/{group_id}/items")
def create_item(group_id: IdPath, data: ItemIn, user: User = Depends(current_user), db: Session = Depends(get_db)):
    group = get_group(db, group_id, user)
    item = Item(group_id=group_id, creator_id=user.id)
    apply_item(db, item, data, group)
    db.add(item)
    db.commit()
    return item_json(item, item.start_at, set(), checkable=can_check(item, user))


@router.patch("/items/{item_id}")
def update_item(item_id: IdPath, data: ItemIn, user: User = Depends(current_user), db: Session = Depends(get_db)):
    item = get_editable_item(db, item_id, user)
    apply_item(db, item, data, get_group(db, item.group_id, user))
    db.commit()
    return item_json(item, item.start_at, {c.day for c in item.completions}, checkable=can_check(item, user))


@router.delete("/items/{item_id}", status_code=204)
def delete_item(item_id: IdPath, user: User = Depends(current_user), db: Session = Depends(get_db)):
    db.delete(get_editable_item(db, item_id, user))
    db.commit()


@router.post("/items/{item_id}/done", status_code=204)
def set_done(item_id: IdPath, data: DoneIn, user: User = Depends(current_user), db: Session = Depends(get_db)):
    item = get_item(db, item_id, user)
    if item.kind != "task":
        raise HTTPException(422, "Only tasks can be marked as done")
    completion = db.get(Completion, (item_id, data.day))
    if data.done and not completion:
        db.add(Completion(item_id=item_id, day=data.day))
    elif not data.done and completion:
        db.delete(completion)
    db.commit()


@router.post("/items/{item_id}/check")
def set_checked(item_id: IdPath, data: CheckIn, user: User = Depends(current_user), db: Session = Depends(get_db)):
    item = get_item(db, item_id, user)
    if item.kind != "list":
        raise HTTPException(422, "Only list lines can be checked")
    if not can_check(item, user):
        raise HTTPException(403, "Only the list participants can check lines")
    lines = item.description.split("\n") if item.description else []
    if data.line >= len(lines) or lines[data.line] != data.text:
        raise HTTPException(409, "The list has changed, reload it")
    key = check_key(item, data.day)
    checked = sorted(set(item.checked_lines.get(key, [])) - {data.line} | ({data.line} if data.checked else set()))
    item.checked_lines = {k: v for k, v in item.checked_lines.items() if k != key} | ({key: checked} if checked else {})
    db.commit()
    return {"checked": checked}
