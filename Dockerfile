# The whole service in one image: the backend, which also serves the web dashboard.
FROM node:22-slim AS web
WORKDIR /web
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend .
# Empty: the dashboard uses the address it is served from.
RUN VITE_API_URL= npm run build

FROM python:3.11-slim
ENV PYTHONUNBUFFERED=1 PYTHONDONTWRITEBYTECODE=1 WEB_DIR=/srv/web
WORKDIR /srv
COPY backend/requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY backend/alembic.ini backend/start.sh ./
COPY backend/alembic alembic
COPY backend/scripts scripts
COPY backend/app app
COPY --from=web /web/dist web
RUN useradd --system --no-create-home sautidesk
USER sautidesk
EXPOSE 8000
CMD ["sh", "start.sh"]
