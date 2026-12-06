# GroupCalendar

Shared group calendar: groups, invite links, tasks, events and checklists with recurrence and color categories.

## Run

```
docker compose up -d --build
```

Open http://localhost:8000. Set `SECRET_KEY` in the environment (or a `.env` file) for production.

Volumes: `pgdata` (database) and `uploads` (profile photos).

## Local development

```
cd backend
uv sync
npm install && npm run css          # Tailwind v4 watcher, writes app/static/app.css
DATABASE_URL=postgresql+psycopg://... uv run uvicorn app.main:app --reload
```

## Database migrations (Alembic)

Migrations run automatically (`alembic upgrade head`) when the web container starts.
After changing `app/models.py`, generate a revision:

```
cd backend
DATABASE_URL=postgresql+psycopg://... uv run alembic revision --autogenerate -m "describe change"
```

Review the generated file in `migrations/versions/` before committing.

## Languages

French (default), English and Spanish. Strings live in `app/i18n/{fr,en,es}.json` and are shared by the templates and the JS.
Users pick a language at sign up and can change it on their profile.

## API

The web pages and the future Android app share the JSON API under `/api`.
Authenticate with `POST /api/auth/login` and send `Authorization: Bearer <token>`.

| Method | Path | Purpose |
| --- | --- | --- |
| POST | /api/auth/register, /api/auth/login | Get a token |
| GET, PATCH | /api/me | Profile (first name, language) |
| POST | /api/me/photo | Upload profile photo (multipart `file`) |
| GET, POST | /api/groups | List / create groups |
| GET, PATCH | /api/groups/{id} | Group details, members, categories, invite link, options `auto_list` and `edit_policy` (`all` or `creator`) |
| PATCH | /api/groups/{id}/me | Set own nickname in the group |
| POST | /api/join/{token} | Join from invite link |
| POST | /api/groups/{id}/categories | Add color category |
| PATCH, DELETE | /api/categories/{id} | Edit / delete color category |
| GET | /api/groups/{id}/occurrences?start=&end= | Expanded tasks and events for a date range |
| POST | /api/groups/{id}/items | Create task, event or list (`kind`); a list description has every line starting with the same marker `-*+?!` |
| PATCH, DELETE | /api/items/{id} | Edit / delete (whole series); 403 if `edit_policy` is `creator` and you are not the creator (see `can_edit` on occurrences) |
| POST | /api/items/{id}/done | Mark one task occurrence done `{day, done}` |
| POST | /api/items/{id}/check | Check / uncheck a list line `{line, text, checked}` (shared by everyone); 403 unless you are a participant (or the list has none), 409 if `text` no longer matches the line |
