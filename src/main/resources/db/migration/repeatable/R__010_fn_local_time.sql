-- A row's wall-clock time where it happened: its instant moved by its own offset. Every day bucket, period
-- filter and end-of-day balance reads a row's time through this. The offset is added as an interval because
-- AT TIME ZONE '+02:00' reads it as a POSIX zone and shifts the wrong way.
CREATE
OR REPLACE FUNCTION fn_local_time(
    p_at timestamptz,
    p_offset integer                -- seconds east of UTC
) RETURNS timestamp
    LANGUAGE sql
    IMMUTABLE
    PARALLEL SAFE
AS
$$
SELECT (p_at AT TIME ZONE 'UTC') + make_interval(secs => p_offset);
$$;
