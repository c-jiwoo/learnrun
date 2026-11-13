-- 친구 기능(014)을 지운다(S15P31E104-550). V29가 만든 친구 표와 user_profiles 친구 열, V1의 friend_notification_public을 없앤다.
-- push_devices(V34)는 018 주간 리포트 알림이 계속 쓰므로 남긴다.
-- 참조하는 표부터 지운다(friendships.source_request_id → friend_requests).
DROP TABLE IF EXISTS friend_run_checks;
DROP TABLE IF EXISTS friend_run_daily;
DROP TABLE IF EXISTS friend_blocks;
DROP TABLE IF EXISTS friendships;
DROP TABLE IF EXISTS friend_requests;
DROP TABLE IF EXISTS friend_codes;

ALTER TABLE user_profiles
    DROP COLUMN IF EXISTS friend_notification_public,
    DROP COLUMN IF EXISTS friend_notification_receive,
    DROP COLUMN IF EXISTS friend_share_prompted_at;
