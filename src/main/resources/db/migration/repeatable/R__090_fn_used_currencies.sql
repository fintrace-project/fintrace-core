-- Every currency Core can be asked to convert: each account's and each workspace's default, across all
-- workspaces but DELETED ones. Deliberately unscoped: it feeds the rate cache's warm-up, not a tenant's read.
DROP FUNCTION IF EXISTS fn_used_currencies();

CREATE
OR REPLACE FUNCTION fn_used_currencies()
    RETURNS TABLE (currency char(3))
    LANGUAGE sql
    STABLE
    PARALLEL SAFE
AS
$$
SELECT a.currency
FROM t_accounts a
         JOIN t_workspaces w ON w.id = a.workspace_id
WHERE w.status <> 'DELETED'
UNION
SELECT w.default_currency
FROM t_workspaces w
WHERE w.status <> 'DELETED'
ORDER BY currency
$$;
