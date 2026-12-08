import calendar
from collections.abc import Iterator
from datetime import date, datetime, timedelta

from .models import Item


def _nth_weekday(year: int, month: int, weekday: int, n: int) -> date | None:
    first = date(year, month, 1)
    day = first + timedelta(days=(weekday - first.weekday()) % 7 + 7 * (n - 1))
    return day if day.month == month else None


def occurrences(item: Item, range_start: datetime, range_end: datetime) -> Iterator[datetime]:
    """Yield start datetimes of every occurrence of item overlapping the range."""
    start, duration = item.start_at, item.end_at - item.start_at
    if item.recurrence == "weekly":
        step = timedelta(weeks=1)
        candidates = (start + k * step for k in range(max(0, (range_start - duration - start) // step), 10**6))
    elif item.recurrence == "monthly":
        candidates = _monthly(item, max(start, range_start - duration))
    else:
        candidates = iter([start])
    for s in candidates:
        if s > range_end or (item.recurrence_until and s.date() > item.recurrence_until):
            return
        if s + duration >= range_start:
            yield s


def _monthly(item: Item, from_dt: datetime) -> Iterator[datetime]:
    start = item.start_at
    index = from_dt.year * 12 + from_dt.month - 1
    while True:
        year, month = divmod(index, 12)
        month += 1
        if item.monthly_mode == "weekday":
            day = _nth_weekday(year, month, start.weekday(), (start.day - 1) // 7 + 1)
        else:
            day = date(year, month, start.day) if start.day <= calendar.monthrange(year, month)[1] else None
        if day:
            yield datetime.combine(day, start.time())
        elif date(year, month, 1) > from_dt.date() + timedelta(days=3660):
            return
        index += 1
