-- Every stored event's times in the shape its payload class now reads: occurredAt keeps its wall-clock text and
-- gains the offset FINTRACE_LEGACY_ZONE had on its date, computed as V0022 did for the projections, so the log and
-- the projections agree; recordedAt becomes the same moment in UTC, ending in Z.
DO
$$
    BEGIN
        IF '${legacyZone}' = '' THEN
            IF EXISTS (SELECT 1 FROM t_events) THEN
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

-- '+03:00' or '-05:00': the local time minus the same moment's time in UTC
CREATE FUNCTION pg_temp.fn_legacy_offset_text(p_value timestamp) RETURNS text
    LANGUAGE sql
    STABLE
AS
$$
SELECT CASE WHEN offset_seconds < 0 THEN '-' ELSE '+' END
           || to_char(make_interval(secs => abs(offset_seconds)), 'HH24:MI')
FROM (SELECT extract(epoch FROM p_value - (pg_temp.fn_from_legacy(p_value) AT TIME ZONE 'UTC'))::integer
                 AS offset_seconds) AS o;
$$;

-- Microseconds kept, trailing zeros dropped as Jackson writes them
CREATE FUNCTION pg_temp.fn_utc_text(p_value timestamp) RETURNS text
    LANGUAGE sql
    STABLE
AS
$$
SELECT regexp_replace(to_char(pg_temp.fn_from_legacy(p_value) AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US'),
                      '\.?0+$', '') || 'Z';
$$;

UPDATE t_events
SET payload = jsonb_set(payload, '{recordedAt}',
                        to_jsonb(pg_temp.fn_utc_text((payload ->> 'recordedAt')::timestamp)))
WHERE payload ? 'recordedAt';

UPDATE t_events
SET payload = jsonb_set(payload, '{occurredAt}',
                        to_jsonb((payload ->> 'occurredAt')
                                     || pg_temp.fn_legacy_offset_text((payload ->> 'occurredAt')::timestamp)))
WHERE payload ? 'occurredAt';

DROP FUNCTION pg_temp.fn_utc_text(timestamp);
DROP FUNCTION pg_temp.fn_legacy_offset_text(timestamp);
DROP FUNCTION pg_temp.fn_from_legacy(timestamp);
