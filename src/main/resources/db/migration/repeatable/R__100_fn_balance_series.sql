-- One row per (bucket, currency): each account's balance at the end of its bucket's last day, summed per
-- currency. A bucket with no account in the selection still answers one row, its currency NULL.
--
-- The same figures as fn_balance_at_end_of, in one pass rather than one call per bucket and account. At the end
-- of day D an account holds A.value - P(A) + C(D) + R(A, D):
--   A - the anchor fn_balance_at_end_of picks: greatest by (occurred_at, id) among those on or before D;
--   P - the operations at or before A's instant;
--   C - the operations on or before D, by their own local day;
--   R - the operations before A's instant but on a local day after D. Only mixed offsets make these, within
--       36 hours before A, since V0025 bounds every offset to ±18 h.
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
-- MATERIALIZED throughout: inside a function the planner estimates one row per CTE and would rebuild each per bucket
WITH buckets AS (SELECT b::date                             AS starts,
                        LEAST((b + p_step)::date - 1, p_to) AS last_day
                 FROM generate_series(p_first_start::timestamp, p_last_start::timestamp, p_step) AS b),
     accounts AS (SELECT id, currency
                  FROM t_accounts
                  WHERE workspace_id = p_workspace_id
                    AND (p_include_archived OR NOT archived)
                    AND (p_account_ids IS NULL OR id = ANY (p_account_ids))),
     operations AS MATERIALIZED (SELECT o.account_id,
                                        o.occurred_at,
                                        fn_local_time(o.occurred_at, o.occurred_offset)::date AS day,
                                        o.amount
                                 FROM t_operations o
                                          JOIN accounts a ON a.id = o.account_id
                                 WHERE o.workspace_id = p_workspace_id),
     anchors AS MATERIALIZED (SELECT b.account_id,
                                     b.id,
                                     b.occurred_at,
                                     fn_local_time(b.occurred_at, b.occurred_offset)::date AS day,
                                     b.value
                              FROM t_balance_anchors b
                                       JOIN accounts a ON a.id = b.account_id
                              WHERE b.workspace_id = p_workspace_id),
     -- the anchors ever picked: none on an earlier or the same day outranks them
     picked AS MATERIALIZED (SELECT a.*
                             FROM anchors a
                             WHERE NOT EXISTS (SELECT 1
                                               FROM anchors x
                                               WHERE x.account_id = a.account_id
                                                 AND x.day <= a.day
                                                 AND (x.occurred_at, x.id) > (a.occurred_at, a.id))),
     -- A.value - P(A); an operation at the anchor's own instant sorts before it, so P counts it
     picked_base AS (SELECT anchor_id, account_id, day, value - preceding AS base
                     FROM (SELECT anchor_id,
                                  account_id,
                                  day,
                                  value,
                                  SUM(amount) OVER (PARTITION BY account_id ORDER BY occurred_at, k
                                      ROWS UNBOUNDED PRECEDING) AS preceding
                           FROM (SELECT account_id, occurred_at, 0 AS k, amount,
                                        NULL::uuid AS anchor_id, NULL::date AS day, NULL::numeric AS value
                                 FROM operations
                                 UNION ALL
                                 SELECT account_id, occurred_at, 1, 0, id, day, value
                                 FROM picked) by_instant) running
                     WHERE anchor_id IS NOT NULL),
     straddlers AS MATERIALIZED (SELECT p.id AS anchor_id, s.day, s.amount
                                 FROM picked p
                                          CROSS JOIN LATERAL (
                                     SELECT fn_local_time(o.occurred_at, o.occurred_offset)::date AS day,
                                            o.amount
                                     FROM t_operations o
                                     WHERE o.workspace_id = p_workspace_id
                                       AND o.account_id = p.account_id
                                       AND o.occurred_at <= p.occurred_at
                                       AND o.occurred_at > p.occurred_at - interval '36 hours') s
                                 WHERE s.day > p.day),
     -- C(D) and the anchor in force, in day order: an operation, then an anchor, then a bucket's end on one day
     by_day AS (SELECT account_id, day, k, bucket, anchor_id, base,
                       SUM(amount) OVER running AS on_or_before,
                       COUNT(anchor_id) OVER running AS anchor_seq
                FROM (SELECT account_id, day, 0 AS k, amount,
                             NULL::uuid AS anchor_id, NULL::numeric AS base, NULL::date AS bucket
                      FROM operations
                      UNION ALL
                      SELECT account_id, day, 1, 0, anchor_id, base, NULL
                      FROM picked_base
                      UNION ALL
                      SELECT a.id, bk.last_day, 2, 0, NULL, NULL, bk.starts
                      FROM buckets bk
                               CROSS JOIN accounts a) rows_by_day
                WINDOW running AS (PARTITION BY account_id ORDER BY day, k ROWS UNBOUNDED PRECEDING)),
     in_force AS (SELECT account_id, day, k, bucket, on_or_before,
                         FIRST_VALUE(anchor_id) OVER since_anchor AS anchor_id,
                         FIRST_VALUE(base) OVER since_anchor      AS base
                  FROM by_day
                  WINDOW since_anchor AS (PARTITION BY account_id, anchor_seq ORDER BY day, k)),
     balances AS (SELECT f.bucket,
                         f.account_id,
                         COALESCE(f.base, 0) + COALESCE(f.on_or_before, 0) + COALESCE(r.amount, 0) AS balance
                  FROM in_force f
                           LEFT JOIN LATERAL (SELECT SUM(s.amount) AS amount
                                              FROM straddlers s
                                              WHERE s.anchor_id = f.anchor_id
                                                AND s.day > f.day) r ON f.anchor_id IS NOT NULL
                  WHERE f.k = 2)
SELECT bk.starts,
       a.currency,
       COALESCE(SUM(b.balance), 0)::numeric(19, 4)
FROM buckets bk
         LEFT JOIN balances b ON b.bucket = bk.starts
         LEFT JOIN accounts a ON a.id = b.account_id
GROUP BY bk.starts, a.currency
ORDER BY bk.starts, a.currency;
$$;
