-- An offset within ±18 h, as java.time.ZoneOffset allows. fn_balance_series relies on it: two rows' offsets then
-- differ by at most 36 h, the window it searches for operations before an anchor but on a later local day.
ALTER TABLE t_operations
    ADD CONSTRAINT chk_t_operations_occurred_offset
        CHECK (occurred_offset BETWEEN -64800 AND 64800);

ALTER TABLE t_balance_anchors
    ADD CONSTRAINT chk_t_balance_anchors_occurred_offset
        CHECK (occurred_offset BETWEEN -64800 AND 64800);
