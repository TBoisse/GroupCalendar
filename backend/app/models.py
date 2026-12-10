import secrets
from datetime import date, datetime

from sqlalchemy import JSON, Boolean, Column, Date, ForeignKey, Integer, String, Table, Text, func
from sqlalchemy.orm import Mapped, mapped_column, relationship

from .db import Base

item_people = Table(
    "item_people",
    Base.metadata,
    Column("item_id", ForeignKey("items.id", ondelete="CASCADE"), primary_key=True),
    Column("user_id", ForeignKey("users.id", ondelete="CASCADE"), primary_key=True),
)


class User(Base):
    __tablename__ = "users"
    id: Mapped[int] = mapped_column(primary_key=True)
    email: Mapped[str] = mapped_column(String(255), unique=True)
    password_hash: Mapped[str] = mapped_column(String(255))
    first_name: Mapped[str] = mapped_column(String(100), default="")
    photo: Mapped[str | None] = mapped_column(String(255))
    language: Mapped[str] = mapped_column(String(2), default="fr", server_default="fr")
    is_staff: Mapped[bool] = mapped_column(default=False, server_default="false")  # sees the /admin panel; set in the database only
    suspended_at: Mapped[datetime | None]  # a suspended account cannot sign in and its sessions stop working
    created_at: Mapped[datetime] = mapped_column(default=datetime.now, server_default=func.now())
    last_seen_at: Mapped[datetime | None]  # updated at most once an hour


def new_invite_token() -> str:
    return secrets.token_urlsafe(16)


class Group(Base):
    __tablename__ = "groups"
    id: Mapped[int] = mapped_column(primary_key=True)
    name: Mapped[str] = mapped_column(String(100))
    description: Mapped[str] = mapped_column(Text, default="")
    invite_token: Mapped[str] = mapped_column(String(64), unique=True, default=new_invite_token)
    auto_list: Mapped[bool] = mapped_column(default=True, server_default="true")  # continue "-*!?+" lines in descriptions
    edit_policy: Mapped[str] = mapped_column(String(7), default="all", server_default="all")  # all | creator
    memberships: Mapped[list["Membership"]] = relationship(back_populates="group", cascade="all, delete-orphan", order_by="Membership.joined_at")
    categories: Mapped[list["Category"]] = relationship(cascade="all, delete-orphan", order_by="Category.id")
    created_at: Mapped[datetime] = mapped_column(default=datetime.now, server_default=func.now())


class Membership(Base):
    __tablename__ = "memberships"
    group_id: Mapped[int] = mapped_column(ForeignKey("groups.id", ondelete="CASCADE"), primary_key=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), primary_key=True)
    nickname: Mapped[str | None] = mapped_column(String(100))
    is_admin: Mapped[bool] = mapped_column(default=False, server_default="false")  # manages the group settings and the admins
    joined_at: Mapped[datetime] = mapped_column(default=datetime.now)
    group: Mapped[Group] = relationship(back_populates="memberships")
    user: Mapped[User] = relationship(lazy="joined")

    @property
    def display_name(self) -> str:
        return self.nickname or self.user.first_name or self.user.email


class Category(Base):
    __tablename__ = "categories"
    id: Mapped[int] = mapped_column(primary_key=True)
    group_id: Mapped[int] = mapped_column(ForeignKey("groups.id", ondelete="CASCADE"))
    name: Mapped[str] = mapped_column(String(50))
    color: Mapped[str] = mapped_column(String(7))


class Item(Base):
    __tablename__ = "items"
    id: Mapped[int] = mapped_column(primary_key=True)
    group_id: Mapped[int] = mapped_column(ForeignKey("groups.id", ondelete="CASCADE"), index=True)
    creator_id: Mapped[int | None] = mapped_column(ForeignKey("users.id", ondelete="SET NULL"))
    category_id: Mapped[int | None] = mapped_column(ForeignKey("categories.id", ondelete="SET NULL"))
    kind: Mapped[str] = mapped_column(String(5))  # task | event | list
    title: Mapped[str] = mapped_column(String(200))
    description: Mapped[str] = mapped_column(Text, default="")
    all_day: Mapped[bool] = mapped_column(default=True)
    start_at: Mapped[datetime]
    end_at: Mapped[datetime]
    recurrence: Mapped[str] = mapped_column(String(7), default="none")  # none | weekly | monthly
    monthly_mode: Mapped[str] = mapped_column(String(7), default="date")  # date | weekday
    recurrence_until: Mapped[date | None] = mapped_column(Date)  # last day of a repetition that was stopped
    hidden: Mapped[bool] = mapped_column(default=False, server_default="false")  # only the participants see it
    # list: checked line indexes per occurrence, keyed by occurrence day (ISO) or "once" when not repeating
    checked_lines: Mapped[dict[str, list[int]]] = mapped_column(JSON, default=dict, server_default="{}")
    people: Mapped[list[User]] = relationship(secondary=item_people)
    category: Mapped[Category | None] = relationship()
    completions: Mapped[list["Completion"]] = relationship(cascade="all, delete-orphan")
    created_at: Mapped[datetime] = mapped_column(default=datetime.now, server_default=func.now(), index=True)


class Completion(Base):
    """A task occurrence marked as done."""

    __tablename__ = "completions"
    item_id: Mapped[int] = mapped_column(ForeignKey("items.id", ondelete="CASCADE"), primary_key=True)
    day: Mapped[date] = mapped_column(Date, primary_key=True)


class Visit(Base):
    """One visitor of the current day: a daily-salted hash, never an IP or a user id.
    Days before today are folded into DailyVisits and their rows deleted."""

    __tablename__ = "visits"
    day: Mapped[date] = mapped_column(Date, primary_key=True)
    visitor: Mapped[str] = mapped_column(String(64), primary_key=True)
    signed_in: Mapped[bool] = mapped_column(Boolean)


class DailyVisits(Base):
    __tablename__ = "daily_visits"
    day: Mapped[date] = mapped_column(Date, primary_key=True)
    visitors: Mapped[int] = mapped_column(Integer)
    signed_in: Mapped[int] = mapped_column(Integer)
