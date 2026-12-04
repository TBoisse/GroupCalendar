import os

DATABASE_URL = os.environ.get("DATABASE_URL", "postgresql+psycopg://calendar:calendar@localhost:5432/calendar")
SECRET_KEY = os.environ.get("SECRET_KEY", "dev-secret")
UPLOAD_DIR = os.environ.get("UPLOAD_DIR", "uploads")
