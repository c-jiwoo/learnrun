"""015 시뮬레이터 대시보드를 명령 하나로 연다(T097, FR-027, research 11절).

순서: 연결된 기기가 하나인지 확인 → adb forward tcp:18765 tcp:18765 → 앱이 서버를 켠 동안 쓴
files/simulator/session-token을 run-as로 읽기 → 기본 브라우저로 http://127.0.0.1:18765/#token=… 열기.
대시보드는 주소의 #token으로 로그인한 뒤 주소에서 토큰을 지운다.

사용:
  python scripts/simulator_connect.py                              # 패키지 자동(com.learnrun.fake, com.learnrun 중 서버를 켠 쪽)
  python scripts/simulator_connect.py --package com.learnrun.fake
  python scripts/simulator_connect.py --adb C:/Android/Sdk/platform-tools/adb.exe

adb는 --adb, PATH, ANDROID_HOME·ANDROID_SDK_ROOT, 기본 SDK 위치 순서로 찾는다.
토큰은 출력하지 않는다. 실패하면 이유를 보이고 0이 아닌 코드로 끝난다.
"""
import argparse
import os
import re
import shutil
import subprocess
import sys
import webbrowser
from pathlib import Path
from typing import NamedTuple

PORT = 18765
PACKAGES = ["com.learnrun.fake", "com.learnrun"]
TOKEN_PATH = "files/simulator/session-token"
TOKEN_PATTERN = re.compile(r"[A-Za-z0-9_-]{16,}")  # 대시보드 #token 형식(Base64 URL, 패딩 없음)


class AdbResult(NamedTuple):
    code: int
    stdout: str
    stderr: str


class ConnectError(Exception):
    pass


def find_adb(explicit=None):
    if explicit:
        return explicit if Path(explicit).is_file() else None
    found = shutil.which("adb")
    if found:
        return found
    name = "adb.exe" if os.name == "nt" else "adb"
    roots = [os.environ.get("ANDROID_HOME"), os.environ.get("ANDROID_SDK_ROOT")]
    if os.environ.get("LOCALAPPDATA"):
        roots.append(str(Path(os.environ["LOCALAPPDATA"]) / "Android" / "Sdk"))
    roots += [str(Path.home() / "Library" / "Android" / "sdk"), str(Path.home() / "Android" / "Sdk")]
    for root in filter(None, roots):
        candidate = Path(root) / "platform-tools" / name
        if candidate.is_file():
            return str(candidate)
    return None


def subprocess_adb(path):
    def run(args):
        done = subprocess.run([path, *args], capture_output=True, timeout=20)
        decode = lambda raw: raw.decode("utf-8", errors="replace")  # noqa: E731
        return AdbResult(done.returncode, decode(done.stdout), decode(done.stderr))

    return run


def one_device(adb):
    result = adb(["devices"])
    if result.code != 0:
        raise ConnectError(f"adb devices 실패: {result.stderr.strip() or result.stdout.strip()}")
    rows = [line.split("\t") for line in result.stdout.splitlines()[1:] if "\t" in line]
    ready = [serial for serial, state in rows if state.strip() == "device"]
    others = [f"{serial}({state.strip()})" for serial, state in rows if state.strip() != "device"]
    note = f" 연결은 됐지만 쓸 수 없는 기기: {', '.join(others)}. USB 디버깅 승인을 확인한다." if others else ""
    if not ready:
        raise ConnectError("연결된 기기가 없다. 에뮬레이터를 켜거나 USB로 기기를 연결한다." + note)
    if len(ready) > 1:
        raise ConnectError(f"기기가 {len(ready)}대 연결돼 있다({', '.join(ready)}). 하나만 남기고 다시 실행한다.")
    return ready[0]


def read_token(adb, package):
    """(토큰, 없을 때 이유). exec-out은 run-as·cat이 실패해도 0으로 끝나고 오류 문구를 표준 출력으로 주므로
    종료 코드 대신 내용이 토큰 형식인지로 판단한다. 형식이 아닌 내용은 출력하지 않고 이유만 고른다."""
    result = adb(["exec-out", "run-as", package, "cat", TOKEN_PATH])
    text = result.stdout.strip()
    if result.code == 0 and TOKEN_PATTERN.fullmatch(text):
        return text, None
    if "unknown package" in text:
        return None, "앱이 설치되지 않았다"
    if "not debuggable" in text:
        return None, "debug 빌드가 아니라 토큰 파일을 읽을 수 없다"
    if "No such file" in text:
        return None, "토큰 파일이 없다. 앱의 시뮬레이터 화면에서 서버를 켠 뒤 다시 실행한다"
    return None, "토큰 파일을 읽지 못했다. 앱에서 서버를 껐다 켠 뒤 다시 실행한다"


def pick_token(adb, package):
    if package:
        token, reason = read_token(adb, package)
        if token is None:
            raise ConnectError(f"{package}: {reason}.")
        return package, token
    found = [(name, token) for name in PACKAGES if (token := read_token(adb, name)[0]) is not None]
    if not found:
        raise ConnectError(f"서버가 켜진 앱이 없다({', '.join(PACKAGES)}). 앱의 시뮬레이터 화면에서 서버를 켠 뒤 다시 실행한다.")
    if len(found) > 1:
        raise ConnectError(f"두 앱 모두 토큰 파일이 있다. --package로 고른다: {', '.join(name for name, _ in found)}")
    return found[0]


def connect(adb, package, open_url, out):
    serial = one_device(adb)
    print(f"기기: {serial}", file=out)
    forward = adb(["forward", f"tcp:{PORT}", f"tcp:{PORT}"])
    if forward.code != 0:
        raise ConnectError(f"adb forward 실패: {forward.stderr.strip() or forward.stdout.strip()}")
    print(f"포워딩: PC 127.0.0.1:{PORT} → 기기 {PORT}", file=out)
    package, token = pick_token(adb, package)
    print(f"앱: {package}, 토큰 확인", file=out)
    if not open_url(f"http://127.0.0.1:{PORT}/#token={token}"):
        raise ConnectError("브라우저를 열지 못했다. 토큰을 직접 옮기려면 앱 화면의 토큰 복사를 쓴다.")
    print("대시보드를 열었다. 주소의 토큰은 로그인 뒤 지워진다.", file=out)


def main(argv=None, *, adb=None, open_url=webbrowser.open, out=sys.stdout, err=sys.stderr):
    parser = argparse.ArgumentParser(description="015 시뮬레이터 대시보드를 연다(adb forward, 토큰 전달, 브라우저 열기).")
    parser.add_argument("--package", choices=PACKAGES, help="토큰을 읽을 앱. 없으면 서버를 켠 쪽을 고른다")
    parser.add_argument("--adb", help="adb 실행 파일 경로")
    args = parser.parse_args(argv)
    if adb is None:
        path = find_adb(args.adb)
        if path is None:
            print("adb를 찾지 못했다. --adb로 경로를 주거나 ANDROID_HOME을 설정한다.", file=err)
            return 2
        adb = subprocess_adb(path)
    try:
        connect(adb, args.package, open_url, out)
    except ConnectError as error:
        print(str(error), file=err)
        return 1
    except (OSError, subprocess.TimeoutExpired) as error:
        print(f"adb 실행 실패: {error}", file=err)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
