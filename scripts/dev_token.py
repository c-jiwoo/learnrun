"""로컬 개발 서버용 access JWT를 발급한다(001 T194, quickstart 2절).

다른 spec quickstart의 curl 예시에 쓰는 `$TOKEN`·`$DEV_TOKEN`을 Google 로그인 없이 만든다.
서버 `JwtAuthenticationFilter`는 서명만 보지 않고 매 요청 `auth_sessions`·`users` 행을 다시 읽으므로,
로컬 DB(`server/compose.yaml`)에 테스트 사용자·세션 행을 넣은 뒤 그 세션으로 토큰을 서명한다.

서명은 서버 `JwtService.issue`와 같다: HS256, iss=learnrun, sub=userId, sid=auth_sessions.id,
token_use=access, jti, iat, exp. 키는 서버에 준 `LEARNRUN_JWT_SIGNING_KEY`(UTF-8 32바이트 이상)를
환경 변수로만 받는다. 로컬 서버에 준 키로만 쓰고, 개발·운영 서버 키는 넣지 않는다.

사용:
  export LEARNRUN_JWT_SIGNING_KEY=...      # bootRun에 준 값과 같게
  export TOKEN=$(python3 scripts/dev_token.py)                      # 새 테스트 사용자(동의 완료)
  export TOKEN=$(python3 scripts/dev_token.py --user-id <UUID>)     # 앱으로 가입한 기존 사용자
  python3 scripts/dev_token.py --no-consent --ttl-minutes 15

토큰만 stdout으로 내고, 사용자·세션 id는 stderr로 낸다. 실패하면 이유를 보이고 0이 아닌 코드로 끝난다.
"""
import argparse
import base64
import hashlib
import hmac
import json
import os
import re
import secrets
import subprocess
import sys
import time
import uuid
from pathlib import Path

ISSUER = "learnrun"  # JwtService.ISSUER
MIN_KEY_BYTES = 32  # JwtService.MIN_KEY_BYTES
REPO_ROOT = Path(__file__).resolve().parent.parent
NICKNAME = re.compile(r"^[0-9A-Za-z가-힣]{2,12}$")


def b64url(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def sign_access_token(key: bytes, user_id: uuid.UUID, session_id: uuid.UUID, issued_at: int, ttl_seconds: int) -> str:
    """JwtService.issue(claims, TOKEN_USE_ACCESS, ...)와 같은 HS256 JWT."""
    header = {"alg": "HS256"}
    claims = {
        "iss": ISSUER,
        "sub": str(user_id),
        "jti": str(uuid.uuid4()),
        "iat": issued_at,
        "exp": issued_at + ttl_seconds,
        "sid": str(session_id),
        "token_use": "access",
    }
    signing_input = b64url(json.dumps(header, separators=(",", ":")).encode()) + "." + \
        b64url(json.dumps(claims, separators=(",", ":")).encode())
    signature = hmac.new(key, signing_input.encode("ascii"), hashlib.sha256).digest()
    return signing_input + "." + b64url(signature)


def build_sql(user_id: uuid.UUID, session_id: uuid.UUID, create_user: bool, nickname: str,
              consent: bool, ttl_seconds: int) -> str:
    """값은 모두 스크립트가 만든 UUID·hex이거나 검증한 닉네임이라 SQL에 그대로 넣는다."""
    # refresh 토큰은 내주지 않는다. UNIQUE 제약만 맞추는 임의 해시다(SessionService는 sha256 hex를 넣는다).
    refresh_hash = hashlib.sha256(secrets.token_bytes(32)).hexdigest()
    statements = ["BEGIN;"]
    if create_user:
        account_hint = hashlib.sha256(secrets.token_bytes(32)).hexdigest()[:16]
        statements += [
            # SignupService.createAccount와 같은 열. provider_subject는 Google subject와 겹치지 않게 접두어를 붙인다.
            f"""INSERT INTO users (id, provider, provider_subject, nickname, created_at, status,
                age_verified_at, age_verified_on, account_hint)
                VALUES ('{user_id}', 'GOOGLE', 'dev-token:{user_id}', '{nickname}', now(), 'ACTIVE',
                now(), current_date, '{account_hint}');""",
            f"INSERT INTO user_profiles (user_id, updated_at) VALUES ('{user_id}', now());",
        ]
        if consent:
            # ConsentDocumentService.current()와 같은 기준으로 종류별 현재 문구에 동의한다.
            statements.append(
                f"""INSERT INTO consent_records (id, user_id, kind, text_version, agreed_at, server_received_at)
                SELECT gen_random_uuid(), '{user_id}', kind, text_version, now(), now()
                FROM (SELECT DISTINCT ON (kind) kind, text_version FROM consent_documents
                      WHERE effective_at <= now() ORDER BY kind, effective_at DESC, text_version DESC) docs;""")
    # 세션은 ACTIVE 사용자에게만 만든다. 행이 없으면 RETURNING이 비어 실패로 본다.
    statements += [
        f"""INSERT INTO auth_sessions (id, user_id, family_id, refresh_token_hash, created_at, expires_at)
            SELECT '{session_id}', id, '{uuid.uuid4()}', '{refresh_hash}', now(),
                   now() + interval '{ttl_seconds} seconds'
            FROM users WHERE id = '{user_id}' AND status = 'ACTIVE'
            RETURNING id;""",
        "COMMIT;",
    ]
    return "\n".join(statements) + "\n"


def psql_command(args) -> list:
    if args.database_url:
        return ["psql", args.database_url, "-v", "ON_ERROR_STOP=1", "-qtA"]
    return ["docker", "compose", "-f", str(args.compose_file), "exec", "-T", "postgres",
            "psql", "-U", os.environ.get("POSTGRES_USER", "learnrun"),
            "-d", os.environ.get("POSTGRES_DB", "learnrun"), "-v", "ON_ERROR_STOP=1", "-qtA"]


def run_sql(command: list, sql: str) -> str:
    try:
        result = subprocess.run(command, input=sql, capture_output=True, text=True, check=False)
    except FileNotFoundError:
        sys.exit(f"{command[0]}을 찾지 못했다. Docker(또는 --database-url이면 psql)를 설치한다.")
    if result.returncode != 0:
        sys.exit("DB에 사용자·세션을 넣지 못했다:\n" + result.stderr.strip())
    return result.stdout


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="로컬 개발 서버용 access JWT 발급")
    parser.add_argument("--user-id", type=uuid.UUID, help="이 사용자(ACTIVE)로 세션을 만든다. 없으면 테스트 사용자를 새로 만든다")
    parser.add_argument("--nickname", help="새 테스트 사용자 닉네임(한글·영문·숫자 2~12자). 기본 dev+임의 4자")
    parser.add_argument("--no-consent", action="store_true", help="새 테스트 사용자에게 동의 기록을 넣지 않는다")
    parser.add_argument("--ttl-minutes", type=int, default=60, help="토큰·세션 유효 시간(분, 1~1440). 기본 60")
    parser.add_argument("--compose-file", type=Path, default=REPO_ROOT / "server" / "compose.yaml",
                        help="로컬 PostgreSQL compose 파일. 기본 server/compose.yaml")
    parser.add_argument("--database-url", help="compose 대신 이 주소로 psql을 실행한다(예: postgresql://learnrun:learnrun@127.0.0.1:5432/learnrun)")
    args = parser.parse_args(argv)

    key = os.environ.get("LEARNRUN_JWT_SIGNING_KEY", "").encode("utf-8")
    if len(key) < MIN_KEY_BYTES:
        sys.exit(f"LEARNRUN_JWT_SIGNING_KEY를 로컬 서버(bootRun)에 준 값으로 설정한다(UTF-8 {MIN_KEY_BYTES}바이트 이상).")
    if not 1 <= args.ttl_minutes <= 1440:
        sys.exit("--ttl-minutes는 1~1440이다.")
    nickname = args.nickname or "dev" + secrets.token_hex(2)
    if args.user_id is None and not NICKNAME.match(nickname):
        sys.exit("--nickname은 한글·영문·숫자 2~12자다.")

    create_user = args.user_id is None
    user_id = args.user_id or uuid.uuid4()
    session_id = uuid.uuid4()
    ttl_seconds = args.ttl_minutes * 60
    output = run_sql(psql_command(args),
                     build_sql(user_id, session_id, create_user, nickname, not args.no_consent, ttl_seconds))
    if str(session_id) not in output:
        sys.exit(f"사용자 {user_id}가 없거나 ACTIVE가 아니라 세션을 만들지 못했다.")

    token = sign_access_token(key, user_id, session_id, int(time.time()), ttl_seconds)
    kind = "새 테스트 사용자" if create_user else "기존 사용자"
    print(f"{kind} {user_id}, 세션 {session_id}, {args.ttl_minutes}분 유효", file=sys.stderr)
    print(token)
    return 0


if __name__ == "__main__":
    sys.exit(main())
