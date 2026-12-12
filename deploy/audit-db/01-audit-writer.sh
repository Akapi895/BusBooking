#!/bin/sh
# Runs once, when the audit database volume is first created. Creates the append-only runtime account:
# it can read and insert into tables the owner creates (audit_log), never update, delete or alter them.
set -eu
psql -v ON_ERROR_STOP=1 -v writer_password="$AUDIT_WRITER_PASSWORD" \
     --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<'SQL'
CREATE ROLE audit_writer LOGIN PASSWORD :'writer_password';
REVOKE ALL ON DATABASE busbooking_audit FROM PUBLIC;
GRANT CONNECT ON DATABASE busbooking_audit TO audit_writer;
GRANT USAGE ON SCHEMA public TO audit_writer;
ALTER DEFAULT PRIVILEGES FOR ROLE audit_owner IN SCHEMA public GRANT SELECT, INSERT ON TABLES TO audit_writer;
ALTER DEFAULT PRIVILEGES FOR ROLE audit_owner IN SCHEMA public GRANT USAGE ON SEQUENCES TO audit_writer;
SQL
