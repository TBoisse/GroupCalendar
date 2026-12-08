FROM node:22-alpine AS css
WORKDIR /src
COPY package.json ./
RUN npm install
COPY app ./app
RUN npx @tailwindcss/cli -i app/static/input.css -o app/static/app.css --minify

FROM python:3.13-slim
COPY --from=ghcr.io/astral-sh/uv:0.12.13 /uv /bin/uv
WORKDIR /srv
ENV UV_COMPILE_BYTECODE=1 UV_LINK_MODE=copy
COPY pyproject.toml uv.lock ./
RUN uv sync --frozen --no-dev --no-install-project
COPY app ./app
COPY migrations ./migrations
COPY --from=css /src/app/static/app.css ./app/static/app.css
CMD ["sh", "-c", "uv run --no-sync alembic upgrade head && exec uv run --no-sync uvicorn app.main:app --host 0.0.0.0 --port 8002 --proxy-headers --forwarded-allow-ips '*'"]
