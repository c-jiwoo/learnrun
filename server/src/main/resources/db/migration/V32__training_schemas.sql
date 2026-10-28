CREATE SCHEMA training;
CREATE SCHEMA training_link;

-- 원본 계정/run 삭제와 독립적으로 정리할 수 있어야 하므로 private 식별자에는 FK를 두지 않는다.
CREATE TABLE training_link.pseudonym_links (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    training_consent_id uuid NOT NULL UNIQUE,
    pseudonym_key uuid NOT NULL UNIQUE,
    created_at timestamptz NOT NULL,
    revoked_at timestamptz,
    purge_due_at timestamptz
);
CREATE INDEX ON training_link.pseudonym_links (user_id);
CREATE TABLE training_link.pseudonym_run_links (
    run_id uuid PRIMARY KEY,
    pseudonym_link_id uuid NOT NULL REFERENCES training_link.pseudonym_links(id) ON DELETE CASCADE,
    source_ref_key uuid NOT NULL UNIQUE,
    run_started_at timestamptz NOT NULL,
    start_revision bigint NOT NULL DEFAULT 0,
    tracking_revision bigint NOT NULL DEFAULT 0,
    report_revision bigint NOT NULL DEFAULT 0,
    judgement_revision bigint NOT NULL DEFAULT 0
);
CREATE INDEX ON training_link.pseudonym_run_links (pseudonym_link_id, run_started_at, run_id);
CREATE TABLE training_link.training_jobs (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    run_id uuid NOT NULL UNIQUE,
    reason text NOT NULL DEFAULT 'RUN_SECTION_APPLIED',
    enqueued_at timestamptz NOT NULL,
    attempts integer NOT NULL DEFAULT 0,
    last_error text
);
CREATE TABLE training.training_records (
    source_ref_key uuid PRIMARY KEY,
    pseudonym_key uuid NOT NULL,
    consent_text_version text NOT NULL,
    consent_agreed_at timestamptz NOT NULL,
    sequence_index integer NOT NULL,
    day_of_week integer NOT NULL,
    start_hour_local integer NOT NULL,
    days_since_previous integer,
    start_conditions jsonb NOT NULL,
    outcome jsonb NOT NULL,
    signals jsonb NOT NULL,
    recommendation jsonb,
    environment jsonb NOT NULL,
    next_run jsonb,
    supplemented_at jsonb NOT NULL,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL
);
CREATE INDEX ON training.training_records (pseudonym_key);
CREATE INDEX ON training.training_records (expires_at);

DO $$ BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'learnrun_training_api') THEN
        CREATE ROLE learnrun_training_api NOLOGIN;
    END IF;
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'learnrun_training_pipeline') THEN
        CREATE ROLE learnrun_training_pipeline NOLOGIN;
    END IF;
END $$;
REVOKE ALL ON SCHEMA training, training_link FROM PUBLIC;
REVOKE ALL ON ALL TABLES IN SCHEMA training, training_link FROM PUBLIC;
GRANT USAGE ON SCHEMA training, training_link TO learnrun_training_api;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA training, training_link TO learnrun_training_api;
GRANT USAGE ON SCHEMA training TO learnrun_training_pipeline;
GRANT SELECT ON ALL TABLES IN SCHEMA training TO learnrun_training_pipeline;
