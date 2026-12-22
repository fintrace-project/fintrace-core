-- An operation's or anchor's time becomes a real moment plus the UTC offset it was entered at.
-- The stored values are local times in FINTRACE_LEGACY_ZONE; each row gets the offset that zone had on its own
-- date, so a summer row and a winter row can differ by an hour.
DO
$$
    BEGIN
        IF '${legacyZone}' = '' THEN
            IF EXISTS (SELECT 1 FROM t_events)
                OR EXISTS (SELECT 1 FROM t_operations)
                OR EXISTS (SELECT 1 FROM t_balance_anchors) THEN
                RAISE EXCEPTION 'FINTRACE_LEGACY_ZONE must name the zone stored times were written in';
            END IF;
        ELSE
            PERFORM now() AT TIME ZONE '${legacyZone}';
        END IF;
    END
$$;

CREATE FUNCTION pg_temp.fn_from_legacy(p_value timestamp) RETURNS timestamptz
    LANGUAGE sql
    STABLE
AS
$$
SELECT p_value AT TIME ZONE COALESCE(NULLIF('${legacyZone}', ''), 'UTC');
$$;

-- The offset in seconds (positive east of UTC): the local time minus the same moment's time in UTC.
-- extract(timezone …) would be shorter but reports the session's zone, not the legacy one
CREATE FUNCTION pg_temp.fn_legacy_offset(p_value timestamp) RETURNS integer
    LANGUAGE sql
    STABLE
AS
$$
SELECT extract(epoch FROM p_value - (pg_temp.fn_from_legacy(p_value) AT TIME ZONE 'UTC'))::integer;
$$;

-- Fill the offset before changing the type: it is computed from the local time the column still holds
ALTER TABLE t_operations
    ADD COLUMN occurred_offset integer;

UPDATE t_operations
SET occurred_offset = pg_temp.fn_legacy_offset(occurred_at);

ALTER TABLE t_operations
    ALTER COLUMN occurred_at TYPE timestamptz USING pg_temp.fn_from_legacy(occurred_at),
    ALTER COLUMN occurred_offset SET NOT NULL;

ALTER TABLE t_balance_anchors
    ADD COLUMN occurred_offset integer;

UPDATE t_balance_anchors
SET occurred_offset = pg_temp.fn_legacy_offset(occurred_at);

ALTER TABLE t_balance_anchors
    ALTER COLUMN occurred_at TYPE timestamptz USING pg_temp.fn_from_legacy(occurred_at),
    ALTER COLUMN occurred_offset SET NOT NULL;

-- Events get no offset column: the offset is kept in each event's payload
ALTER TABLE t_events
    ALTER COLUMN occurred_at TYPE timestamptz USING pg_temp.fn_from_legacy(occurred_at);

DROP FUNCTION pg_temp.fn_legacy_offset(timestamp);
DROP FUNCTION pg_temp.fn_from_legacy(timestamp);
