-- 014 친구 push 기기(specs/014-friends data-model 10절, research R3). 012가 FCM을 빼면서 014가 소유한다.
-- 파일 번호: dev 머지 직전 V31(011 weight_records)·V32(011 training_schemas)·V33(016 admin_console)이 먼저 들어와 V34를 쓴다.
CREATE TABLE push_devices (
    user_id       uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    -- 001 PermissionState.deviceId(앱 설치 단위).
    device_id     uuid        NOT NULL,
    platform      text        NOT NULL CHECK (platform IN ('ANDROID')),
    -- 로그·응답에 원문을 남기지 않는다. 같은 token이 다른 계정에 있으면 등록 때 그 행을 지운다.
    fcm_token     text        NOT NULL UNIQUE CHECK (char_length(fcm_token) BETWEEN 1 AND 4096),
    app_version   text        NOT NULL CHECK (char_length(app_version) <= 64),
    registered_at timestamptz NOT NULL,
    last_seen_at  timestamptz NOT NULL,
    PRIMARY KEY (user_id, device_id),
    CHECK (last_seen_at >= registered_at)
);
