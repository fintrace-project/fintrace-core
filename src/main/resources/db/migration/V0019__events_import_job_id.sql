ALTER TABLE t_events
    ADD COLUMN import_job_id uuid;

ALTER TABLE t_events
    ADD CONSTRAINT fk_t_events_import_job_id
        FOREIGN KEY (import_job_id) REFERENCES t_import_jobs (id);
