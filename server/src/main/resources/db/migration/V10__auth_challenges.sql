-- 가입 전에는 계정을 만들지 않고 짧은 challenge만 둔다(research 4절). nonce·확인 token은 SHA-256 hex만 보관한다.

CREATE TABLE auth_challenges (
    id          uuid        PRIMARY KEY,
    nonce_hash  text        NOT NULL CHECK (nonce_hash ~ '^[0-9a-f]{64}$'),
    created_at  timestamptz NOT NULL,
    expires_at  timestamptz NOT NULL,
    consumed_at timestamptz,
    CONSTRAINT auth_challenges_expiry_check CHECK (expires_at > created_at)
);

CREATE INDEX auth_challenges_expires_at_idx ON auth_challenges (expires_at);

-- 계정 삭제 첫 확인에서 발급하는 일회성 token(openapi createDeletionChallenge).
CREATE TABLE deletion_challenges (
    id          uuid        PRIMARY KEY,
    user_id     uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    token_hash  text        NOT NULL CHECK (token_hash ~ '^[0-9a-f]{64}$'),
    created_at  timestamptz NOT NULL,
    expires_at  timestamptz NOT NULL,
    consumed_at timestamptz,
    CONSTRAINT deletion_challenges_token_hash_key UNIQUE (token_hash),
    CONSTRAINT deletion_challenges_expiry_check CHECK (expires_at > created_at)
);

CREATE INDEX deletion_challenges_user_id_idx ON deletion_challenges (user_id);
