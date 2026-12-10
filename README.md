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
| POST | /api/auth/register, /api/auth/login | Get a token (password: 8+ characters with a digit and a special character; rate limited, 429 with `Retry-After`) |
| GET, PATCH, DELETE | /api/me | Profile (first name, language); DELETE removes the account (see `/delete-account`), 409 while you are the only admin of a group with other members |
| POST | /api/me/photo | Upload profile photo (multipart `file`) |
| GET, POST | /api/groups | List / create groups |
| GET, PATCH | /api/groups/{id} | Group details, members (with `is_admin`), categories, invite link, options `auto_list` and `edit_policy` (`all` or `creator`); PATCH is admin only (403) |
| PATCH | /api/groups/{id}/members/{user_id} | Admin only: `{is_admin}` promotes a member or removes the role (409 if it would leave the group without admin) |
| DELETE | /api/groups/{id}/members/{user_id} | Admin only: remove another member (admins included, not yourself: 422); the items they created stay with no creator (editable by everyone), they leave the participants, and hidden items left without participants are deleted |
| PATCH | /api/groups/{id}/me | Set own nickname in the group |
| POST | /api/groups/{id}/invite | New invite link (the previous one stops working); admin only |
| GET, POST | /api/join/{token} | Preview the invited group (`name`, `member_count`, `is_member`) / join it |
| POST | /api/groups/{id}/categories | Add color category; admin only |
| PATCH, DELETE | /api/categories/{id} | Edit / delete color category; admin only |
| GET | /api/groups/{id}/occurrences?start=&end= | Expanded tasks and events for a date range |
| POST | /api/groups/{id}/items | Create task, event or list (`kind`); a list description has every line starting with the same marker `-*+?!`; `hidden: true` (needs `people`) shows it only to its participants, everyone else gets 404 |
| PATCH, DELETE | /api/items/{id} | Edit / delete (whole series); 403 if `edit_policy` is `creator` and you are not the creator (see `can_edit` on occurrences) |
| POST | /api/items/{id}/done | Mark one task occurrence done `{day, done}` |
| POST | /api/items/{id}/check | Check / uncheck a list line `{line, text, checked}` (shared by everyone); 403 unless you are a participant (or the list has none), 409 if `text` no longer matches the line |

## Android app

Kotlin / Jetpack Compose app in `android/`, talking to the API at `https://gc.creafriendly.fr` (`BASE_URL` in `android/app/build.gradle.kts`).
Translations come straight from `backend/app/i18n`.

```
cd android
./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease    # app/build/outputs/apk/release/app-release.apk (minified)
./gradlew testDebugUnitTest
```

Needs JDK 17 and the Android SDK (`ANDROID_HOME` or `android/local.properties`).
The release APK is signed with the debug key unless `android/keystore.properties` exists (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`).

Offline: every list of groups, group details, profile and calendar range loaded online is saved on the device and shown when the server cannot be reached,
read only (creating, editing, deleting, marking done and checking list lines are hidden until the connection is back).
Invite links (`/join/{token}`) open the app, which shows the group and joins only once the user confirms.

Reminders (local notifications, planned every 6 hours, after each change and after a reboot, from the next 3 days of every group):
30 minutes before an event with a time, 20:00 the day before anything else (tasks, all-day events, lists).
Only for blocks without participants or where the user is one; tasks already done are skipped. Tapping one opens its group.
Each user can turn them off entirely (profile) or for one group (group settings); the choice is saved on the phone and only affects that user.
