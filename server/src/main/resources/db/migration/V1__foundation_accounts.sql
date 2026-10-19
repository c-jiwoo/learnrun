-- 계정·프로필·세션·동의·동기화 보조 표 (data-model 1·2·14·16절, 계약 1.0.0)
-- 1.1.0 열은 V4에서 더한다.

CREATE TABLE users (
    id                    uuid        PRIMARY KEY,
    provider              text        NOT NULL CHECK (provider = 'GOOGLE'),
    provider_subject      text        NOT NULL,
    nickname              text        NOT NULL CHECK (char_length(nickname) BETWEEN 2 AND 12),
    created_at            timestamptz NOT NULL,
    deletion_requested_at timestamptz,
    status                text        NOT NULL CHECK (status IN ('ACTIVE', 'DELETION_PENDING')),
    purge_at              timestamptz,
    age_verified_at       timestamptz NOT NULL,
    age_verified_on       date        NOT NULL,
    -- 삭제 대기 중에도 행을 남겨 같은 Google subject 재가입을 막는다(data-model 1절).
    CONSTRAINT users_provider_subject_key UNIQUE (provider, provider_subject),
    CONSTRAINT users_deletion_state_check CHECK (
        (status = 'ACTIVE' AND deletion_requested_at IS NULL AND purge_at IS NULL)
        OR (status = 'DELETION_PENDING' AND deletion_requested_at IS NOT NULL AND purge_at IS NOT NULL)
    )
);

-- 축·목표 일치와 RECORD 목표 거리 필수는 예약 적용 중 열이 하나씩 바뀌므로 서비스에서 검사한다.
CREATE TABLE user_profiles (
    user_id                       uuid             PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    experience                    text             CHECK (experience IN ('NEW', 'PAST', 'CURRENT')),
    continuous_run_answer_minutes integer          CHECK (continuous_run_answer_minutes >= 0),
    axis                          text             CHECK (axis IN ('DURATION', 'DISTANCE', 'RECORD', 'WEIGHT')),
    target_distance_meters        double precision CHECK (target_distance_meters > 0),
    goal                          jsonb,
    weekly_frequency              integer          CHECK (weekly_frequency BETWEEN 2 AND 5),
    current_weight_kg             numeric(6, 2)    CHECK (current_weight_kg > 0),
    birth_year                    integer          CHECK (birth_year > 0),
    default_run_mode              text             NOT NULL DEFAULT 'PHONE'
        CHECK (default_run_mode IN ('PHONE', 'PHONE_WATCH', 'WATCH')),
    default_phone_position        text             NOT NULL
        CHECK (default_phone_position IN ('POCKET', 'ARMBAND', 'HAND')),
    auto_pause                    boolean          NOT NULL DEFAULT true,
    notification_time             time,
    notification_days             smallint[]       NOT NULL DEFAULT '{}'
        CHECK (notification_days <@ ARRAY[1, 2, 3, 4, 5, 6, 7]::smallint[]),
    watch_connected               boolean          NOT NULL DEFAULT false,
    friend_notification_public    boolean          NOT NULL DEFAULT false,
    revision                      bigint           NOT NULL DEFAULT 0 CHECK (revision >= 0),
    updated_at                    timestamptz      NOT NULL
);

-- refresh JWT는 해시만 보관한다. 재사용이 감지되면 family 전체를 폐기한다(data-model 16절).
CREATE TABLE auth_sessions (
    id                 uuid        PRIMARY KEY,
    user_id            uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    family_id          uuid        NOT NULL,
    refresh_token_hash text        NOT NULL,
    created_at         timestamptz NOT NULL,
    expires_at         timestamptz NOT NULL,
    revoked_at         timestamptz,
    CONSTRAINT auth_sessions_refresh_token_hash_key UNIQUE (refresh_token_hash),
    CONSTRAINT auth_sessions_expiry_check CHECK (expires_at > created_at)
);

CREATE INDEX auth_sessions_user_id_idx ON auth_sessions (user_id);
CREATE INDEX auth_sessions_family_id_idx ON auth_sessions (family_id);

CREATE TABLE consent_documents (
    kind                text        NOT NULL CHECK (kind IN ('AI_FEEDBACK', 'TRAINING')),
    text_version        text        NOT NULL CHECK (char_length(text_version) > 0),
    effective_at        timestamptz NOT NULL,
    required_for_signup boolean     NOT NULL,
    body                text        NOT NULL CHECK (char_length(body) > 0),
    PRIMARY KEY (kind, text_version)
);

CREATE TABLE consent_records (
    id                     uuid        PRIMARY KEY,
    user_id                uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    kind                   text        NOT NULL,
    text_version           text        NOT NULL,
    agreed_at              timestamptz NOT NULL,
    withdrawn_at           timestamptz,
    withdrawal_observed_at timestamptz,
    server_received_at     timestamptz NOT NULL,
    CONSTRAINT consent_records_document_fkey
        FOREIGN KEY (kind, text_version) REFERENCES consent_documents (kind, text_version),
    CONSTRAINT consent_records_withdrawn_after_agreed_check
        CHECK (withdrawn_at IS NULL OR withdrawn_at >= agreed_at),
    CONSTRAINT consent_records_observed_needs_withdrawn_check
        CHECK (withdrawal_observed_at IS NULL OR withdrawn_at IS NOT NULL)
);

CREATE INDEX consent_records_user_id_idx ON consent_records (user_id, kind, agreed_at);
-- 같은 종류·버전의 활성 행은 최대 하나(data-model 14절).
CREATE UNIQUE INDEX consent_records_active_key
    ON consent_records (user_id, kind, text_version)
    WHERE withdrawn_at IS NULL;

-- 같은 mutationId 재전송은 저장한 응답을 그대로 돌려준다. 같은 id의 다른 body는 409다.
CREATE TABLE sync_mutations (
    user_id         uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    mutation_id     uuid        NOT NULL,
    scope           text        NOT NULL,
    payload_hash    text        NOT NULL CHECK (payload_hash ~ '^[0-9a-f]{64}$'),
    response_status integer     NOT NULL CHECK (response_status BETWEEN 200 AND 299),
    response_body   jsonb       NOT NULL,
    created_at      timestamptz NOT NULL,
    PRIMARY KEY (user_id, mutation_id)
);

-- changeSeq는 계정별 1부터 빈틈없이 증가한다. 발급은 users 행 잠금 안에서 커밋과 함께 한다.
CREATE TABLE change_log (
    user_id     uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    change_seq  bigint      NOT NULL CHECK (change_seq >= 1),
    entity_type text        NOT NULL CHECK (entity_type IN ('PROFILE', 'CONSENT', 'RUN', 'FOUNDATION')),
    entity_id   uuid        NOT NULL,
    revision    bigint      NOT NULL CHECK (revision >= 0),
    created_at  timestamptz NOT NULL,
    PRIMARY KEY (user_id, change_seq)
);

CREATE INDEX change_log_entity_idx ON change_log (user_id, entity_type, entity_id, revision);
