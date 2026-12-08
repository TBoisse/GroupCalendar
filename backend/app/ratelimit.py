"""In-memory rate limits for sign-up and sign-in (the app runs as a single process)."""

import math
import threading
import time
from collections import deque

from fastapi import Request

REGISTER_LIMIT, REGISTER_WINDOW = 10, 60 * 60  # sign-ups per IP per hour
LOGIN_LIMIT, LOGIN_WINDOW = 10, 60  # sign-in attempts per IP per minute
EMAIL_FAILURES, EMAIL_LOCK = 5, 15 * 60  # failed sign-ins that lock an email, and for how long

_lock = threading.Lock()
_hits: dict[str, deque[float]] = {}
_failures: dict[str, deque[float]] = {}
_locked_until: dict[str, float] = {}
_calls = 0


class RateLimited(Exception):
    def __init__(self, retry_after: float):
        self.retry_after = max(1, math.ceil(retry_after))

    @property
    def minutes(self) -> int:
        return math.ceil(self.retry_after / 60)


def client_ip(request: Request) -> str:
    """The address the front nginx saw: the last X-Forwarded-For entry, the only one a client cannot forge."""
    forwarded = request.headers.get("x-forwarded-for", "").split(",")[-1].strip()
    return forwarded or (request.client.host if request.client else "unknown")


def _recent(store: dict[str, deque[float]], key: str, window: float, now: float) -> deque[float]:
    times = store.setdefault(key, deque())
    while times and times[0] <= now - window:
        times.popleft()
    return times


def _sweep(now: float) -> None:
    """Forget keys with nothing recent, so memory does not grow with every address and email seen."""
    for store, window in ((_hits, max(REGISTER_WINDOW, LOGIN_WINDOW)), (_failures, EMAIL_LOCK)):
        for key in [k for k, times in store.items() if not times or times[-1] <= now - window]:
            del store[key]
    for key in [k for k, until in _locked_until.items() if until <= now]:
        del _locked_until[key]


def _hit(key: str, limit: int, window: float) -> None:
    global _calls
    now = time.monotonic()
    with _lock:
        _calls += 1
        if _calls % 1000 == 0:
            _sweep(now)
        times = _recent(_hits, key, window, now)
        if len(times) >= limit:
            raise RateLimited(times[0] + window - now)
        times.append(now)


def check_register(request: Request) -> None:
    _hit(f"register:{client_ip(request)}", REGISTER_LIMIT, REGISTER_WINDOW)


def check_login(request: Request, email: str) -> None:
    """Count a sign-in attempt; refuse it when the IP is too fast or the email is locked.

    Emails are locked whether or not an account exists, so a lock reveals nothing.
    """
    _hit(f"login:{client_ip(request)}", LOGIN_LIMIT, LOGIN_WINDOW)
    with _lock:
        until = _locked_until.get(_email_key(email), 0)
    if until > time.monotonic():
        raise RateLimited(until - time.monotonic())


def login_failed(email: str) -> None:
    key, now = _email_key(email), time.monotonic()
    with _lock:
        failures = _recent(_failures, key, EMAIL_LOCK, now)
        failures.append(now)
        if len(failures) >= EMAIL_FAILURES:
            _locked_until[key] = now + EMAIL_LOCK
            failures.clear()


def login_succeeded(email: str) -> None:
    with _lock:
        _failures.pop(_email_key(email), None)


def _email_key(email: str) -> str:
    return email.strip().lower()


def reset() -> None:
    """Forget every counter (tests)."""
    with _lock:
        _hits.clear()
        _failures.clear()
        _locked_until.clear()
