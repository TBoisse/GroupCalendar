import os
from datetime import date
from pathlib import Path
from urllib.parse import quote

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse, RedirectResponse
from fastapi.staticfiles import StaticFiles
from sqlalchemy.exc import DataError
from starlette.concurrency import run_in_threadpool

from . import admin, api, visits, web
from .auth import AccountSuspended, LoginRequired
from .config import UPLOAD_DIR

os.makedirs(UPLOAD_DIR, exist_ok=True)

app = FastAPI(title="GroupCalendar")
app.mount("/static", StaticFiles(directory=Path(__file__).parent / "static"), name="static")
app.mount("/uploads", StaticFiles(directory=UPLOAD_DIR), name="uploads")
app.include_router(api.router)
app.include_router(admin.router)
app.include_router(web.router)


@app.middleware("http")
async def security_headers(request: Request, call_next):
    response = await call_next(request)
    # Browsers must trust the Content-Type, never guess it from the content
    response.headers["X-Content-Type-Options"] = "nosniff"
    if request.url.path.startswith("/uploads/"):
        # Uploaded files are only ever images: even opened directly, they can run nothing
        response.headers["Content-Security-Policy"] = "default-src 'none'; img-src 'self'; sandbox"
    return response


@app.middleware("http")
async def count_visitor(request: Request, call_next):
    today = date.today()
    key = visits.visitor_key(request, today)
    if key and visits.is_new(key[0], today):
        try:
            await run_in_threadpool(visits.record, key[0], key[1], today)
        except Exception:  # a visit that could not be counted never breaks the page
            pass
    return await call_next(request)


@app.exception_handler(AccountSuspended)
def account_suspended(request: Request, _: AccountSuspended):
    if request.url.path.startswith("/api/"):
        return JSONResponse({"detail": "This account is suspended"}, status_code=403)
    response = RedirectResponse("/login?suspended=1", 303)
    response.delete_cookie("token")
    return response


@app.exception_handler(LoginRequired)
def login_required(request: Request, _: LoginRequired):
    return RedirectResponse(f"/login?next={quote(request.url.path)}", 303)


@app.exception_handler(DataError)
def invalid_value(request: Request, _: DataError):
    """Safety net: a value the database refuses (e.g. a number out of a column's range) is the client's error."""
    return JSONResponse({"detail": "Invalid value"}, status_code=422)
