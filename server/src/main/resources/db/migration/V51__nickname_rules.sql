-- 019 FR-002: 닉네임은 한글(완성형)·영문·숫자 2~12자이고, 영문 대소문자를 구분하지 않고 다른 사용자와 겹치지 않는다(research R3).
-- 기존 행은 data-model "V51 닉네임 규칙" 순서로 정리한 뒤 제약을 건다. 바뀐 닉네임은 nickname_migration_v51_backup에 남긴다.

-- 0. 정리 전 닉네임. 끝에서 바뀐 행만 백업 표에 옮긴다.
CREATE TEMPORARY TABLE nickname_v51_before ON COMMIT DROP AS
SELECT id, nickname FROM users;

CREATE TABLE nickname_migration_v51_backup (
    user_id      uuid        PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    old_nickname text        NOT NULL,
    new_nickname text        NOT NULL,
    changed_at   timestamptz NOT NULL
);

-- 1. 허용하지 않는 글자(공백·특수문자·이모지·홑자모 등)를 지운다. 지우고 나서 2자 미만이면 기본 닉네임 `러너`로 바꾼다.
--    한 번에 바꿔야 기존 2~12자 CHECK에 걸리지 않는다. 겹치면 2에서 숫자가 붙는다.
UPDATE users
SET nickname = CASE
                   WHEN char_length(cleaned.nickname) < 2 THEN '러너'
                   ELSE cleaned.nickname
               END
FROM (SELECT id, regexp_replace(normalize(nickname, NFC), '[^가-힣A-Za-z0-9]', '', 'g') AS nickname
      FROM users) cleaned
WHERE users.id = cleaned.id
  AND users.nickname IS DISTINCT FROM CASE
                                          WHEN char_length(cleaned.nickname) < 2 THEN '러너'
                                          ELSE cleaned.nickname
                                      END;

-- 2. 겹침 확인을 행마다 전수 스캔하지 않도록 임시 인덱스를 둔다. 끝나면 지운다.
CREATE INDEX users_nickname_lower_v51_tmp ON users (lower(nickname));

--    겹치는 닉네임은 먼저 가입한 계정(created_at, id 순)이 그대로 쓰고, 두 번째부터 뒤에 2, 3…을 붙인다.
--    붙인 값이 다른 계정과 또 겹치면 다음 숫자로 넘어가고, 12자를 넘으면 앞부분을 자른다.
DO $$
DECLARE
    dup       record;
    suffix    integer;
    candidate text;
BEGIN
    FOR dup IN
        SELECT id, nickname
        FROM (SELECT id,
                     nickname,
                     created_at,
                     row_number() OVER (PARTITION BY lower(nickname) ORDER BY created_at, id) AS rn
              FROM users) ranked
        WHERE rn > 1
        ORDER BY created_at, id
    LOOP
        suffix := 2;
        LOOP
            candidate := left(dup.nickname, 12 - char_length(suffix::text)) || suffix;
            EXIT WHEN NOT EXISTS (SELECT 1 FROM users WHERE lower(nickname) = lower(candidate));
            suffix := suffix + 1;
        END LOOP;
        UPDATE users SET nickname = candidate WHERE id = dup.id;
    END LOOP;
END
$$;

DROP INDEX users_nickname_lower_v51_tmp;

--    1·2에서 바뀐 닉네임을 이전 값과 함께 남긴다. 계정이 지워지면 함께 지워진다.
INSERT INTO nickname_migration_v51_backup (user_id, old_nickname, new_nickname, changed_at)
SELECT b.id, b.nickname, u.nickname, now()
FROM nickname_v51_before b
JOIN users u ON u.id = b.id
WHERE u.nickname IS DISTINCT FROM b.nickname;

-- 3. 글자 규칙. 완성형 범위(가-힣)만 받으므로 저장된 값은 항상 NFC다.
ALTER TABLE users
    ADD CONSTRAINT users_nickname_charset_check CHECK (nickname ~ '^[가-힣A-Za-z0-9]{2,12}$');

-- 4. 겹침 판단 키. 3으로 NFC가 보장되므로 lower(normalize(nickname, NFC))와 같다.
--    탈퇴 대기 행도 실제 삭제(AccountPurgeJob) 전까지 닉네임을 잡고 있다(spec Edge Case).
ALTER TABLE users
    ADD COLUMN nickname_key text GENERATED ALWAYS AS (lower(nickname)) STORED NOT NULL;

ALTER TABLE users
    ADD CONSTRAINT users_nickname_key_key UNIQUE (nickname_key);
