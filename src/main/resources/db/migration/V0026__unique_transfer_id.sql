-- A transfer is two rows sharing transfer_id. One leg has id < counterpart_id and the other does not,
-- so each transfer_id fits exactly one pair.
CREATE UNIQUE INDEX idx_t_operations_transfer_id_leg
    ON t_operations (transfer_id, (id < counterpart_id))
    WHERE transfer_id IS NOT NULL;
