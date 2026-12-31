-- One row per (bucket, currency, day), so each day converts at its own rate (M3 D6); a quiet bucket answers one zero
-- row. Every operation counts on its own local day. p_include_transfers counts transfer legs by their sign; a
-- category filter leaves them out, a leg having no category.
DROP FUNCTION IF EXISTS fn_cashflow_series(uuid, timestamp, timestamp, text, timestamp, uuid[], boolean);
DROP FUNCTION IF EXISTS fn_cashflow_series(uuid, timestamp, timestamp, text, timestamp, uuid[], boolean, boolean);
CREATE
OR REPLACE FUNCTION fn_cashflow_series(
    p_workspace_id uuid,
    p_first_start timestamp,        -- local wall-clock bounds, like every row's fn_local_time
    p_last_start timestamp,
    p_unit text,                    -- 'day' | 'week' | 'month' | 'year': the step, and date_trunc's field
    p_until timestamp,              -- the requested `to` + 1 day
    p_account_ids uuid[],           -- NULL for all accounts
    p_include_archived boolean,
    p_include_transfers boolean,
    p_category_ids uuid[] DEFAULT NULL -- NULL for all categories; the caller resolves the subtrees
) RETURNS TABLE (bucket_start date, day date, currency char(3), income numeric(19, 4), expense numeric(19, 4),
                 net numeric(19, 4), operations bigint)
    LANGUAGE sql
    STABLE
    PARALLEL SAFE
AS
$$
WITH accounts AS (SELECT id, currency
                  FROM t_accounts
                  WHERE workspace_id = p_workspace_id
                    AND (p_include_archived OR NOT archived)
                    AND (p_account_ids IS NULL OR id = ANY (p_account_ids))),
     currencies AS (SELECT DISTINCT currency FROM accounts),
     buckets AS (SELECT b AS starts
                 FROM generate_series(p_first_start, p_last_start, ('1 ' || p_unit)::interval) AS b),
     operations AS (SELECT o.*, fn_local_time(o.occurred_at, o.occurred_offset) AS local_at
                    FROM t_operations o
                    WHERE o.workspace_id = p_workspace_id),
     -- Signed amounts (expenses negative): income as it is, expense negated to a magnitude, net the plain sum
     flows AS (SELECT date_trunc(p_unit, o.local_at)                   AS starts,
                      date_trunc('day', o.local_at)                    AS day,
                      a.currency,
                      SUM(o.amount) FILTER (WHERE o.kind = 'INCOME'
                          OR (o.kind = 'TRANSFER' AND o.amount > 0))   AS income,
                      -SUM(o.amount) FILTER (WHERE o.kind = 'EXPENSE'
                          OR (o.kind = 'TRANSFER' AND o.amount < 0))   AS expense,
                      SUM(o.amount)                                    AS net,
                      COUNT(*)                                         AS operations
               FROM operations o
                        JOIN accounts a ON a.id = o.account_id
               WHERE (p_include_transfers OR o.kind <> 'TRANSFER')
                 AND (p_category_ids IS NULL OR o.category_id = ANY (p_category_ids))
                 AND o.local_at >= p_first_start
                 AND o.local_at < p_until
               GROUP BY 1, 2, 3)
SELECT bk.starts::date,
       f.day::date,
       c.currency,
       COALESCE(f.income, 0)::numeric(19, 4),
       COALESCE(f.expense, 0)::numeric(19, 4),
       COALESCE(f.net, 0)::numeric(19, 4),
       COALESCE(f.operations, 0)
FROM buckets bk
         LEFT JOIN currencies c ON TRUE
         LEFT JOIN flows f ON f.starts = bk.starts AND f.currency = c.currency
ORDER BY bk.starts, c.currency, f.day;
$$;
