-- Times the system records itself (when a row was created, changed or touched) become real moments.
-- They were stored as local times in the zone the server ran in, which only FINTRACE_LEGACY_ZONE names.
-- Operation and anchor times are converted separately, in the next migration.
DO
$$
    BEGIN
        IF '${legacyZone}' = '' THEN
            -- Users count too: one is created on the first request, before any workspace or event
            IF EXISTS (SELECT 1 FROM t_users) OR EXISTS (SELECT 1 FROM t_events) THEN
                RAISE EXCEPTION 'FINTRACE_LEGACY_ZONE must name the zone stored times were written in';
            END IF;
        ELSE
            -- Stops on a misspelt zone name before anything is converted
            PERFORM now() AT TIME ZONE '${legacyZone}';
        END IF;
    END
$$;

-- With no zone the database is empty, so UTC is only a placeholder and converts nothing
CREATE FUNCTION pg_temp.fn_from_legacy(p_value timestamp) RETURNS timestamptz
    LANGUAGE sql
    STABLE
AS
$$
SELECT p_value AT TIME ZONE COALESCE(NULLIF('${legacyZone}', ''), 'UTC');
$$;

ALTER TABLE t_events
    ALTER COLUMN recorded_at TYPE timestamptz USING pg_temp.fn_from_legacy(recorded_at);

ALTER TABLE t_operations
    ALTER COLUMN recorded_at TYPE timestamptz USING pg_temp.fn_from_legacy(recorded_at);

ALTER TABLE t_balance_anchors
    ALTER COLUMN recorded_at TYPE timestamptz USING pg_temp.fn_from_legacy(recorded_at);

ALTER TABLE t_accounts
    ALTER COLUMN recorded_at TYPE timestamptz USING pg_temp.fn_from_legacy(recorded_at),
    ALTER COLUMN touched_at TYPE timestamptz USING pg_temp.fn_from_legacy(touched_at);

ALTER TABLE t_categories
    ALTER COLUMN recorded_at TYPE timestamptz USING pg_temp.fn_from_legacy(recorded_at),
    ALTER COLUMN touched_at TYPE timestamptz USING pg_temp.fn_from_legacy(touched_at);

ALTER TABLE t_workspaces
    ALTER COLUMN created_at TYPE timestamptz USING pg_temp.fn_from_legacy(created_at),
    ALTER COLUMN updated_at TYPE timestamptz USING pg_temp.fn_from_legacy(updated_at),
    ALTER COLUMN deleted_at TYPE timestamptz USING pg_temp.fn_from_legacy(deleted_at),
    ALTER COLUMN import_started_at TYPE timestamptz USING pg_temp.fn_from_legacy(import_started_at),
    ALTER COLUMN touched_at TYPE timestamptz USING pg_temp.fn_from_legacy(touched_at);

ALTER TABLE t_users
    ALTER COLUMN created_at TYPE timestamptz USING pg_temp.fn_from_legacy(created_at);

ALTER TABLE t_import_jobs
    ALTER COLUMN started_at TYPE timestamptz USING pg_temp.fn_from_legacy(started_at),
    ALTER COLUMN finished_at TYPE timestamptz USING pg_temp.fn_from_legacy(finished_at);

DROP FUNCTION pg_temp.fn_from_legacy(timestamp);
