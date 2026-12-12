-- One-off: realign flyway_schema_history after Phase 2 migrations V17–V29 were consolidated into V17–V20.
--
-- Use only on a database where the old V17–V29 have all been applied. The consolidated files create
-- exactly the same schema, so nothing is re-run here: the 13 old history rows are replaced by the
-- 4 rows Flyway expects for the new files. A database still at V16 or below needs no script:
-- it upgrades normally.
--
--   psql "$DB_URL" -v ON_ERROR_STOP=1 -f deploy/flyway/realign-phase2-history.sql
--
-- Stop every backend first. The old rows are kept in flyway_schema_history_backup_phase2.
-- The checksums below are locked by FlywayUpgradeIntegrationTest: if a V17–V20 file changes,
-- that test fails until they are updated here.

BEGIN;

LOCK TABLE flyway_schema_history IN ACCESS EXCLUSIVE MODE;

DO $$
DECLARE
    expected TEXT[] := ARRAY[
        'V17__create_booking_idempotency.sql',
        'V18__prevent_vehicle_schedule_overlap.sql',
        'V19__create_verification_outbox.sql',
        'V20__index_public_trip_search.sql',
        'V21__expand_booking_total.sql',
        'V22__index_booking_and_trip_lifecycle.sql',
        'V23__add_user_token_version.sql',
        'V24__create_password_resets.sql',
        'V25__refund_cancelled_trip_bookings.sql',
        'V26__hold_seats_before_confirmation.sql',
        'V27__store_times_in_vietnam_time.sql',
        'V28__create_refresh_tokens.sql',
        'V29__add_admin_totp_2fa.sql'];
    found TEXT[];
BEGIN
    SELECT array_agg(script ORDER BY version::int) INTO found
      FROM flyway_schema_history
     WHERE version IS NOT NULL AND version::int >= 17 AND success;
    IF found IS DISTINCT FROM expected THEN
        RAISE EXCEPTION 'Not a database with the old Phase 2 migrations V17–V29 all applied (found: %). Nothing changed.',
            coalesce(array_to_string(found, ', '), 'none');
    END IF;
    IF EXISTS (SELECT 1 FROM flyway_schema_history WHERE NOT success) THEN
        RAISE EXCEPTION 'flyway_schema_history has a failed migration; resolve it first. Nothing changed.';
    END IF;
END $$;

CREATE TABLE flyway_schema_history_backup_phase2 AS
    SELECT * FROM flyway_schema_history WHERE version IS NOT NULL AND version::int >= 17;

DELETE FROM flyway_schema_history WHERE version IS NOT NULL AND version::int >= 17;

INSERT INTO flyway_schema_history
    (installed_rank, version, description, type, script, checksum, installed_by, execution_time, success)
SELECT base.rank + v.n, v.version, v.description, 'SQL', v.script, v.checksum, current_user, 0, TRUE
  FROM (SELECT max(installed_rank) AS rank FROM flyway_schema_history) base,
       (VALUES
           (1, '17', 'booking integrity and lifecycle', 'V17__booking_integrity_and_lifecycle.sql', 718736895),
           (2, '18', 'account security', 'V18__account_security.sql', 259124432),
           (3, '19', 'query indexes', 'V19__query_indexes.sql', -478425868),
           (4, '20', 'store times in vietnam time', 'V20__store_times_in_vietnam_time.sql', 2060781416)
       ) AS v(n, version, description, script, checksum);

COMMIT;
