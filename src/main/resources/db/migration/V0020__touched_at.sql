ALTER TABLE t_workspaces
    ADD COLUMN touched_at timestamp;

ALTER TABLE t_accounts
    ADD COLUMN touched_at timestamp;

ALTER TABLE t_categories
    ADD COLUMN touched_at timestamp;
