#!/bin/sh
# Only on first initialization of the local PostgreSQL volume. Flyway grants table privileges.
set -eu
psql -v ON_ERROR_STOP=1 -v app_password="$APP_PASSWORD" \
     --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<'SQL'
CREATE ROLE busbooking_app LOGIN PASSWORD :'app_password';
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
SQL
