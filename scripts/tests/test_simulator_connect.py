"""simulator_connect.py 테스트(015 T085, FR-027, SC-011).

가짜 adb로 기기 수, 서버 꺼짐(토큰 파일 없음), 패키지 자동 선택과 --package, 여는 주소, 출력에 토큰이 없는지 본다.
실행: python -m unittest discover -s scripts/tests
"""
import io
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import simulator_connect  # noqa: E402

TOKEN = "Zk3_q-9AbCdEfGhIjKlMnOpQrStUvWxYz012345678"


class FakeAdb:
    """adb 명령을 흉내 낸다. tokens는 패키지별 토큰 파일 내용(None은 파일 없음)이고, 빠진 패키지는 설치되지 않은 앱이다.

    실제 adb 1.0.41의 exec-out처럼 run-as·cat이 실패해도 종료 코드는 0이고 오류 문구가 표준 출력으로 온다.
    """

    def __init__(self, devices=("emulator-5554\tdevice",), tokens=None, forward_code=0):
        self.devices = list(devices)
        self.tokens = tokens or {}
        self.forward_code = forward_code
        self.calls = []

    def __call__(self, args):
        self.calls.append(list(args))
        if args == ["devices"]:
            lines = ["List of devices attached", *self.devices, ""]
            return simulator_connect.AdbResult(0, "\n".join(lines), "")
        if args[:1] == ["forward"]:
            return simulator_connect.AdbResult(self.forward_code, "", "error: cannot bind" if self.forward_code else "")
        if args[:2] == ["exec-out", "run-as"]:
            package = args[2]
            if package not in self.tokens:
                return simulator_connect.AdbResult(0, f"run-as: unknown package: {package}\n", "")
            token = self.tokens[package]
            if token is None:
                return simulator_connect.AdbResult(0, "cat: files/simulator/session-token: No such file or directory\n", "")
            return simulator_connect.AdbResult(0, token, "")
        return simulator_connect.AdbResult(1, "", "unknown command")


class SimulatorConnectTest(unittest.TestCase):
    def run_main(self, adb, argv=()):
        self.opened = []
        out, err = io.StringIO(), io.StringIO()
        code = simulator_connect.main(list(argv), adb=adb, open_url=self.open_url, out=out, err=err)
        self.output = out.getvalue() + err.getvalue()
        return code

    def open_url(self, url):
        self.opened.append(url)
        return True

    def assert_no_token_in_output(self):
        self.assertNotIn(TOKEN, self.output)

    def test_opens_dashboard_with_token_fragment(self):
        adb = FakeAdb(tokens={"com.learnrun.fake": TOKEN})
        code = self.run_main(adb)
        self.assertEqual(0, code)
        self.assertEqual([f"http://127.0.0.1:18765/#token={TOKEN}"], self.opened)
        self.assertIn(["forward", "tcp:18765", "tcp:18765"], adb.calls)
        self.assert_no_token_in_output()

    def test_no_device(self):
        code = self.run_main(FakeAdb(devices=()))
        self.assertNotEqual(0, code)
        self.assertIn("기기", self.output)
        self.assertEqual([], self.opened)

    def test_two_devices(self):
        adb = FakeAdb(devices=("emulator-5554\tdevice", "R3CN\tdevice"), tokens={"com.learnrun.fake": TOKEN})
        code = self.run_main(adb)
        self.assertNotEqual(0, code)
        self.assertIn("2대", self.output)
        self.assertEqual([], self.opened)
        self.assertFalse(any(call[:1] == ["forward"] for call in adb.calls))

    def test_unauthorized_device_is_not_counted(self):
        code = self.run_main(FakeAdb(devices=("R3CN\tunauthorized",), tokens={"com.learnrun.fake": TOKEN}))
        self.assertNotEqual(0, code)
        self.assertIn("unauthorized", self.output)
        self.assertEqual([], self.opened)

    def test_server_off_when_no_token_file(self):
        adb = FakeAdb(tokens={"com.learnrun.fake": None, "com.learnrun": None})
        code = self.run_main(adb)
        self.assertNotEqual(0, code)
        self.assertIn("서버", self.output)
        self.assertEqual([], self.opened)

    def test_auto_picks_package_with_token_file(self):
        adb = FakeAdb(tokens={"com.learnrun.fake": None, "com.learnrun": TOKEN})
        code = self.run_main(adb)
        self.assertEqual(0, code)
        self.assertEqual([f"http://127.0.0.1:18765/#token={TOKEN}"], self.opened)
        self.assertIn("com.learnrun", self.output)
        self.assert_no_token_in_output()

    def test_two_packages_with_token_need_package_option(self):
        adb = FakeAdb(tokens={"com.learnrun.fake": TOKEN, "com.learnrun": TOKEN})
        code = self.run_main(adb)
        self.assertNotEqual(0, code)
        self.assertIn("--package", self.output)
        self.assertEqual([], self.opened)
        self.assert_no_token_in_output()

    def test_package_option_reads_only_that_package(self):
        adb = FakeAdb(tokens={"com.learnrun.fake": TOKEN, "com.learnrun": TOKEN})
        code = self.run_main(adb, ["--package", "com.learnrun"])
        self.assertEqual(0, code)
        run_as = [call[2] for call in adb.calls if call[:2] == ["exec-out", "run-as"]]
        self.assertEqual(["com.learnrun"], run_as)
        self.assert_no_token_in_output()

    def test_package_option_without_token_file(self):
        code = self.run_main(FakeAdb(tokens={"com.learnrun.fake": TOKEN, "com.learnrun": None}), ["--package", "com.learnrun"])
        self.assertNotEqual(0, code)
        self.assertIn("토큰 파일이 없다", self.output)
        self.assertEqual([], self.opened)

    def test_package_option_not_installed(self):
        code = self.run_main(FakeAdb(tokens={"com.learnrun.fake": TOKEN}), ["--package", "com.learnrun"])
        self.assertNotEqual(0, code)
        self.assertIn("설치되지 않았다", self.output)
        self.assertEqual([], self.opened)

    def test_server_off_when_only_one_app_installed(self):
        code = self.run_main(FakeAdb(tokens={"com.learnrun.fake": None}))
        self.assertNotEqual(0, code)
        self.assertIn("서버", self.output)
        self.assertEqual([], self.opened)

    def test_forward_failure(self):
        code = self.run_main(FakeAdb(tokens={"com.learnrun.fake": TOKEN}, forward_code=1))
        self.assertNotEqual(0, code)
        self.assertIn("forward", self.output)
        self.assertEqual([], self.opened)

    def test_unexpected_output_is_not_used_or_printed(self):
        bad = "not a token <html>"
        code = self.run_main(FakeAdb(tokens={"com.learnrun.fake": bad}))
        self.assertNotEqual(0, code)
        self.assertNotIn(bad, self.output)
        self.assertEqual([], self.opened)

    def test_browser_failure_does_not_print_url(self):
        out, err = io.StringIO(), io.StringIO()
        code = simulator_connect.main(
            [], adb=FakeAdb(tokens={"com.learnrun.fake": TOKEN}), open_url=lambda url: False, out=out, err=err
        )
        self.assertNotEqual(0, code)
        self.assertNotIn(TOKEN, out.getvalue() + err.getvalue())

    def test_missing_adb(self):
        out, err = io.StringIO(), io.StringIO()
        code = simulator_connect.main(["--adb", "Z:/no/such/adb.exe"], open_url=self.open_url, out=out, err=err)
        self.assertNotEqual(0, code)
        self.assertIn("adb", out.getvalue() + err.getvalue())


if __name__ == "__main__":
    unittest.main()
