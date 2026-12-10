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

## Staff panel

`/admin` (link in the header for staff accounts, 404 for everyone else): search accounts by email or first name,
suspend / reactivate or delete them, usage statistics (users, active users, groups, blocks per type, day-by-day table)
and visitors. Staff accounts cannot be suspended or deleted from the panel.

Staff is set in the database only. To give (or remove with `false`) the role to an existing account:

```
docker compose exec db psql -U calendar -c "UPDATE users SET is_staff = true WHERE email = 'someone@example.com';"
```

Check with `docker compose exec db psql -U calendar -c "SELECT email, is_staff FROM users WHERE is_staff;"`.
The person sees the panel on their next page load, no need to sign in again.

- Suspending an account stops its sessions at once (site and app: API calls answer 403 `This account is suspended`) and refuses sign-in; reactivating restores it.
- Deleting an account works like `DELETE /api/me`; in groups where it was the only admin, the longest-standing member becomes admin.
- Visitors are counted without cookies: one visitor per day is a hash of the day, `SECRET_KEY` and either the account (signed in, site or app)
  or the IP address, browser and language. Only today's hashes are stored; earlier days are kept as one count per day. Robots are skipped.
- Creation dates (`created_at` on users, groups and blocks) did not exist before: rows created earlier carry the migration's date.

## Languages

French (default), English and Spanish. Strings live in `app/i18n/{fr,en,es}.json` and are shared by the templates and the JS.
Users pick a language at sign up and can change it on their profile.

## API

The web pages and the future Android app share the JSON API under `/api`.
Authenticate with `POST /api/auth/login` and send `Authorization: Bearer <token>`.

| Method | Path | Purpose |
| --- | --- | --- |
| POST | /api/auth/register, /api/auth/login | Get a token (password: 8+ characters with a digit and a special character; rate limited, 429 with `Retry-After`; 403 for a suspended account) |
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
| GET | /api/admin/users?q=&page=&sort= | Staff only (404 otherwise): accounts matching an email or first name (every account without `q`), 50 per page: `{users, total, page, pages, sort}`; `sort` is `created`, `seen` (last sign-in), `groups` or `blocks` followed by `_desc` (default `created_desc`) or `_asc` |
| PATCH, DELETE | /api/admin/users/{id} | Staff only: `{suspended}` suspends / reactivates; DELETE deletes the account (403 on staff accounts) |
| GET | /api/admin/stats | Staff only: users, groups, blocks per type, visitors and the last 30 days |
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
