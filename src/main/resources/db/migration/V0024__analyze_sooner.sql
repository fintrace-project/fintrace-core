-- Re-analyse these tables after 1% of their rows change, not PostgreSQL's 10%. A workspace imported into a
-- table that already holds many others is otherwise invisible to the planner until much more is written,
-- and a query planned for a near-empty workspace can run thousands of times slower. The fixed part of the
-- threshold stays at its default, so small tables are analysed as often as before.
ALTER TABLE t_operations
    SET (autovacuum_analyze_scale_factor = 0.01);

ALTER TABLE t_balance_anchors
    SET (autovacuum_analyze_scale_factor = 0.01);

ALTER TABLE t_events
    SET (autovacuum_analyze_scale_factor = 0.01);
