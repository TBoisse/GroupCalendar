import os
from pathlib import Path
from urllib.parse import quote

from fastapi import FastAPI, Request
from fastapi.responses import RedirectResponse
from fastapi.staticfiles import StaticFiles

from . import api, web
from .auth import LoginRequired
from .config import UPLOAD_DIR

os.makedirs(UPLOAD_DIR, exist_ok=True)

app = FastAPI(title="GroupCalendar")
app.mount("/static", StaticFiles(directory=Path(__file__).parent / "static"), name="static")
app.mount("/uploads", StaticFiles(directory=UPLOAD_DIR), name="uploads")
app.include_router(api.router)
app.include_router(web.router)


@app.exception_handler(LoginRequired)
def login_required(request: Request, _: LoginRequired):
    return RedirectResponse(f"/login?next={quote(request.url.path)}", 303)
