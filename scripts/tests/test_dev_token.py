"""dev_token.py 테스트(001 T194).

서버 JwtService와 같은 HS256·claim으로 서명하는지, 기존 사용자면 사용자 행을 만들지 않는지, 키가 없으면 멈추는지 본다.
DB는 가짜 psql로 대신한다.
실행: python -m unittest discover -s scripts/tests
"""
import base64
import hashlib
import hmac
import io
import json
import os
import sys
import unittest
import uuid
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import dev_token  # noqa: E402

KEY = "test-only-local-signing-key-0123456789"


def decode(part):
    return json.loads(base64.urlsafe_b64decode(part + "=" * (-len(part) % 4)))


class SignTest(unittest.TestCase):
    def test_signs_like_jwt_service(self):
        user_id, session_id = uuid.uuid4(), uuid.uuid4()
        token = dev_token.sign_access_token(KEY.encode(), user_id, session_id, 1_000, 600)
        header, claims, signature = token.split(".")
        self.assertEqual({"alg": "HS256"}, decode(header))
        body = decode(claims)
        self.assertEqual("learnrun", body["iss"])
        self.assertEqual(str(user_id), body["sub"])
        self.assertEqual(str(session_id), body["sid"])
        self.assertEqual("access", body["token_use"])
        self.assertEqual(1_600, body["exp"])
        expected = hmac.new(KEY.encode(), f"{header}.{claims}".encode(), hashlib.sha256).digest()
        self.assertEqual(base64.urlsafe_b64encode(expected).rstrip(b"=").decode(), signature)


class MainTest(unittest.TestCase):
    def run_main(self, argv, psql_output=None):
        calls = []

        def fake_run(command, sql):
            calls.append(sql)
            session = sql.split("SELECT '")[-1].split("'")[0]
            return session + "\n" if psql_output is None else psql_output

        out, err = io.StringIO(), io.StringIO()
        with mock.patch.dict(os.environ, {"LEARNRUN_JWT_SIGNING_KEY": KEY}), \
                mock.patch.object(dev_token, "run_sql", fake_run), redirect_stdout(out), redirect_stderr(err):
            code = dev_token.main(argv)
        return code, out.getvalue(), calls

    def test_new_user_gets_profile_consent_and_session(self):
        code, out, calls = self.run_main([])
        self.assertEqual(0, code)
        self.assertEqual(3, len(out.strip().split(".")))
        self.assertIn("INSERT INTO users", calls[0])
        self.assertIn("INSERT INTO user_profiles", calls[0])
        self.assertIn("INSERT INTO consent_records", calls[0])
        self.assertIn("INSERT INTO auth_sessions", calls[0])

    def test_existing_user_only_gets_session(self):
        user_id = uuid.uuid4()
        code, out, calls = self.run_main(["--user-id", str(user_id)])
        self.assertEqual(0, code)
        self.assertNotIn("INSERT INTO users", calls[0])
        self.assertEqual(str(user_id), decode(out.strip().split(".")[1])["sub"])

    def test_missing_user_fails(self):
        with self.assertRaises(SystemExit):
            self.run_main(["--user-id", str(uuid.uuid4())], psql_output="")

    def test_short_key_fails(self):
        with mock.patch.dict(os.environ, {"LEARNRUN_JWT_SIGNING_KEY": "short"}), self.assertRaises(SystemExit):
            dev_token.main([])


if __name__ == "__main__":
    unittest.main()
