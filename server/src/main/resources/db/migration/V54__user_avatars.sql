-- 019 FR-019·FR-021(research R12): 프로필 사진. 사용자당 하나이고 앱이 정사각형 512px JPEG로 줄여 올린다.
-- 본인 계정에서만 쓴다(친구 기능 제거, 팀 결정 2026-11-13). 계정을 실제로 지우면 cascade로 같이 지워지고, 기록 초기화는 닉네임처럼 남긴다.
CREATE TABLE user_avatars (
    user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    content_type text NOT NULL CHECK (content_type = 'image/jpeg'),
    bytes bytea NOT NULL CHECK (octet_length(bytes) BETWEEN 1 AND 524288),
    -- bytes SHA-256 앞 16자(hex). 사진 주소의 ?v= 값이자 ETag다.
    etag text NOT NULL CHECK (etag ~ '^[0-9a-f]{16}$'),
    updated_at timestamptz NOT NULL
);
