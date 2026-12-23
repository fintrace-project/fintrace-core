-- The balance at the end of a day: the newest anchor on or before that day, by each row's own local date,
-- plus the operations after it whose own local date is on or before the day.
DROP FUNCTION IF EXISTS fn_balance_at_end_of(uuid, uuid, date);

CREATE
OR REPLACE FUNCTION fn_balance_at_end_of(
    p_workspace_id uuid,
    p_account_id uuid,
    p_day date
) RETURNS numeric(19, 4)
    LANGUAGE sql
    STABLE
    PARALLEL SAFE
AS
$$
WITH anchor AS (SELECT value, occurred_at
                FROM t_balance_anchors
                WHERE workspace_id = p_workspace_id
                  AND account_id = p_account_id
                  AND fn_local_time(occurred_at, occurred_offset)::date <= p_day
                ORDER BY occurred_at DESC, id DESC
                LIMIT 1)
SELECT (
           COALESCE((SELECT value FROM anchor), 0)
               + COALESCE((SELECT SUM(amount)
                           FROM t_operations
                           WHERE workspace_id = p_workspace_id
                             AND account_id = p_account_id
                             AND fn_local_time(occurred_at, occurred_offset)::date <= p_day
                             AND occurred_at > COALESCE((SELECT occurred_at FROM anchor),
                                                        '-infinity' ::timestamptz)), 0)
           ) ::numeric(19, 4);
$$;
