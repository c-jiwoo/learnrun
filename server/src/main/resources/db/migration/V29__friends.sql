-- 014 친구(specs/014-friends data-model). 친구 코드·요청·친구 관계·차단, 친구 러닝 알림 묶음·판정 기록, 001 UserProfile 1.2.0 두 열.
-- 사용자 소유 표는 users FK cascade로 001 계정 삭제(AccountPurgeJob)와 함께 지워진다. 삭제 요청 즉시 정리는 FriendAccountDeletionHandler가 한다(research R11).
-- 파일 번호: tasks 작성 시점의 V26은 013이, V27은 012(engagement)가, V28은 001(run 만료)이 먼저 써서 dev 마지막 정수 다음(V29)을 쓴다(tasks.md 다른 spec 연동).

-- 친구 코드(data-model 2절). 무효가 된 코드도 행을 남겨 다른 사용자에게 다시 발급하지 않는다(research R4).
CREATE TABLE friend_codes (
    code       text        PRIMARY KEY CHECK (code ~ '^[2-9A-HJKMNP-Z]{8}$'),
    user_id    uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    issued_at  timestamptz NOT NULL,
    revoked_at timestamptz,
    CHECK (revoked_at IS NULL OR revoked_at >= issued_at)
);

-- 사용자당 유효한 코드는 하나다.
CREATE UNIQUE INDEX friend_codes_active_user_idx ON friend_codes (user_id) WHERE revoked_at IS NULL;

-- 친구 요청(data-model 3절). 거절돼도 expires_at은 바꾸지 않는다(보낸 사람에게는 그때까지 PENDING으로 보인다).
CREATE TABLE friend_requests (
    id            uuid        PRIMARY KEY,
    requester_id  uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    addressee_id  uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    status        text        NOT NULL CHECK (status IN ('PENDING', 'ACCEPTED', 'REJECTED', 'EXPIRED', 'CANCELLED')),
    source        text        NOT NULL DEFAULT 'MANUAL' CHECK (source IN ('MANUAL', 'LINK')),
    created_at    timestamptz NOT NULL,
    expires_at    timestamptz NOT NULL,
    responded_at  timestamptz,
    CHECK (requester_id <> addressee_id),
    CHECK (expires_at > created_at),
    -- 응답 상태에는 응답 시각이 있다. 만료는 응답이 아니므로 비워 둘 수 있다.
    CHECK (status IN ('PENDING', 'EXPIRED') OR responded_at IS NOT NULL)
);

-- 같은 방향의 살아 있는 요청은 하나다. 만료된 행은 새 요청 전에 EXPIRED로 바꾼다(research R7 잠금 안에서).
CREATE UNIQUE INDEX friend_requests_live_pair_idx ON friend_requests (requester_id, addressee_id)
    WHERE status IN ('PENDING', 'REJECTED');
CREATE INDEX friend_requests_addressee_idx ON friend_requests (addressee_id, status, expires_at);
-- 24시간 요청 건수(research R12)와 보낸 요청 목록.
CREATE INDEX friend_requests_requester_created_idx ON friend_requests (requester_id, created_at);
-- 정리 job(FriendRequestExpiryJob).
CREATE INDEX friend_requests_expires_idx ON friend_requests (expires_at)
    WHERE status IN ('PENDING', 'REJECTED', 'EXPIRED', 'CANCELLED');

-- 친구 관계(data-model 4절). 쌍당 한 행, user_a < user_b.
CREATE TABLE friendships (
    user_a            uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    user_b            uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at        timestamptz NOT NULL,
    source_request_id uuid        REFERENCES friend_requests (id) ON DELETE SET NULL,
    PRIMARY KEY (user_a, user_b),
    CHECK (user_a < user_b)
);

CREATE INDEX friendships_user_b_idx ON friendships (user_b);

-- 한 방향 차단(data-model 5절). 친구였던 적이 없는 상대와도 생긴다.
CREATE TABLE friend_blocks (
    blocker_id uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    blocked_id uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL,
    PRIMARY KEY (blocker_id, blocked_id),
    CHECK (blocker_id <> blocked_id)
);

CREATE INDEX friend_blocks_blocked_idx ON friend_blocks (blocked_id);

-- 친구 러닝 알림 묶음(data-model 6절). 달린 사람·시작 날짜당 한 번(SC-003).
CREATE TABLE friend_run_daily (
    user_id         uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    local_date      date        NOT NULL,
    run_id          uuid        NOT NULL,
    sent_at         timestamptz NOT NULL,
    recipient_count integer     NOT NULL CHECK (recipient_count >= 0),
    today           boolean     NOT NULL,
    PRIMARY KEY (user_id, local_date),
    FOREIGN KEY (run_id, user_id) REFERENCES runs (id, user_id) ON DELETE CASCADE
);

-- run 하나를 한 번만 판정했다는 기록(research R2). 결과 코드는 SC-002~SC-005 확인에도 쓴다.
CREATE TABLE friend_run_checks (
    run_id     uuid        PRIMARY KEY,
    user_id    uuid        NOT NULL,
    local_date date        NOT NULL,
    outcome    text        NOT NULL CHECK (outcome IN (
                   'SENT', 'SKIPPED_LATE', 'SKIPPED_SHORT', 'SKIPPED_PRIVATE', 'SKIPPED_DAY_USED')),
    checked_at timestamptz NOT NULL,
    ended_at   timestamptz NOT NULL,
    moving_ms  bigint      NOT NULL CHECK (moving_ms >= 0),
    FOREIGN KEY (run_id, user_id) REFERENCES runs (id, user_id) ON DELETE CASCADE
);

CREATE INDEX friend_run_checks_user_date_idx ON friend_run_checks (user_id, local_date);

-- 001 UserProfile 1.2.0(data-model 7절). "친구 달리기 알림 받기"와 첫 친구 질문에 답한 시각.
ALTER TABLE user_profiles
    ADD COLUMN friend_notification_receive boolean NOT NULL DEFAULT true,
    ADD COLUMN friend_share_prompted_at timestamptz;
