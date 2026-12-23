-- One row per (bucket, currency): each account's balance at the end of its bucket's last day, summed per
-- currency. A bucket with no account in the selection still answers one row, its currency NULL.
DROP FUNCTION IF EXISTS fn_balance_series(uuid, timestamp, timestamp, interval, timestamp, uuid[], boolean);
DROP FUNCTION IF EXISTS fn_balance_series(uuid, date, date, interval, date, uuid[], boolean);

CREATE
OR REPLACE FUNCTION fn_balance_series(
    p_workspace_id uuid,
    p_first_start date,
    p_last_start date,
    p_step interval,
    p_to date,                      -- the requested `to`, the last bucket's last day
    p_account_ids uuid[],           -- NULL for all accounts
    p_include_archived boolean
) RETURNS TABLE (bucket_start date, currency char(3), total numeric(19, 4))
    LANGUAGE sql
    STABLE
    PARALLEL SAFE
AS
$$
WITH buckets AS (SELECT b::date                                   AS starts,
                        LEAST((b + p_step)::date - 1, p_to)       AS last_day
                 FROM generate_series(p_first_start::timestamp, p_last_start::timestamp, p_step) AS b),
     accounts AS (SELECT id, currency
                  FROM t_accounts
                  WHERE workspace_id = p_workspace_id
                    AND (p_include_archived OR NOT archived)
                    AND (p_account_ids IS NULL OR id = ANY (p_account_ids)))
SELECT bk.starts,
       a.currency,
       SUM(fn_balance_at_end_of(p_workspace_id, a.id, bk.last_day))::numeric(19, 4)
FROM buckets bk
         LEFT JOIN accounts a ON TRUE
GROUP BY bk.starts, a.currency
ORDER BY bk.starts, a.currency;
$$;
