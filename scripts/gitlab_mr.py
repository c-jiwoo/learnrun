"""현재 브랜치의 GitLab MR을 만들거나, 이미 있으면 제목·설명을 바꾼다.

규칙: docs/conventions/jira.md "이름 규칙", .gitlab/merge_request_templates/Default.md
사용:
  python scripts/gitlab_mr.py --title "S001-U1 feat: 이메일 가입 - S15P31E104-104" --body-file mr.md            # 확인만
  python scripts/gitlab_mr.py --title "..." --body-file mr.md --target dev --apply --draft                        # Draft로 만든다
  python scripts/gitlab_mr.py --title "..." --body-file mr.md --target dev --apply --ready                        # ready로 바꾸고 빌드를 건다

Draft MR은 Jenkins가 빌드하지 않는다. --ready는 Draft를 풀고 MR에 /jenkins 댓글을 남겨 빌드를 건다.

인증: 이미 저장된 git 자격 증명(git credential fill)을 쓴다.
  비밀번호 자리에 PAT가 저장돼 있으면 그대로 쓰고, 계정 비밀번호면 GitLab OAuth 토큰으로 바꿔 쓴다.
  토큰과 비밀번호는 출력하지 않는다.
"""
import argparse
import json
import os
import re
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

REQUIRED = ["개요", "관련 작업", "변경사항", "검증", "체크리스트"]  # 비면 "없음"과 이유를 쓴다
OPTIONAL = ["상세설명", "화면", "리뷰 포인트"]  # 비면 헤딩째 지운다


def git(*args, stdin=None):
    env = {**os.environ, "GIT_TERMINAL_PROMPT": "0"}  # 자격 증명이 없을 때 입력을 기다리며 멈추지 않게 한다.
    res = subprocess.run(["git", *args], input=stdin, capture_output=True, text=True, env=env)
    return res.stdout.strip() if res.returncode == 0 else ""


def remote():
    """origin URL에서 GitLab 주소와 프로젝트 경로를 얻는다. https와 ssh(git@host:path) 둘 다 받는다."""
    url = git("remote", "get-url", "origin")
    m = re.match(r"^https?://(?:[^@/]+@)?([^/]+)/(.+?)(?:\.git)?/?$", url) or \
        re.match(r"^(?:ssh://)?git@([^:/]+)[:/](?:\d+/)?(.+?)(?:\.git)?/?$", url)
    if not m:
        sys.exit(f"origin 주소에서 GitLab 프로젝트를 알 수 없다: {url or '(origin 없음)'}")
    return m.group(1), m.group(2)


def git_ok(*args):
    return subprocess.run(["git", *args], capture_output=True).returncode == 0


def check_sync(branch, target):
    """대상 브랜치 최신이 내 브랜치에 들어 있고, 로컬 커밋이 모두 push됐는지 본다."""
    git("fetch", "-q", "origin", target, branch)
    if not git_ok("rev-parse", "-q", "--verify", f"refs/remotes/origin/{target}"):
        sys.exit(f"원격에 대상 브랜치 {target}가 없다.")
    if not git_ok("merge-base", "--is-ancestor", f"origin/{target}", "HEAD"):
        sys.exit(f"origin/{target}의 최신 이력이 이 브랜치에 없다. 먼저 합친다: git merge origin/{target}")
    remote_head = git("rev-parse", "-q", "--verify", f"refs/remotes/origin/{branch}")
    if not remote_head:
        sys.exit(f"원격에 {branch} 브랜치가 없다. 먼저 push한다.")
    if remote_head != git("rev-parse", "HEAD"):
        sys.exit(f"로컬과 원격 {branch}가 다르다. push하지 않은 커밋이 있으면 먼저 push한다.")


def check_body(body):
    """필수 칸은 있어야 하고, 있는 칸은 비어 있으면 안 된다(선택 칸은 내용이 없으면 헤딩째 지운다)."""
    problems = []
    for name in REQUIRED + OPTIONAL:
        m = re.search(rf"^## {re.escape(name)}\s*$(.*?)(?=^## |\Z)", body, re.M | re.S)
        if not m:
            if name in REQUIRED:
                problems.append(f"필수 칸 '{name}'이 없다")
            continue
        text = re.sub(r"<!--.*?-->", "", m.group(1), flags=re.S)
        text = re.sub(r"^\s*-\s*$", "", text, flags=re.M).strip()
        if not text:
            fix = "'없음'과 이유를 쓴다" if name in REQUIRED else "헤딩째 지운다"
            problems.append(f"'{name}' 칸이 비어 있다. 내용이 없으면 {fix}")
    return problems


class GitLab:
    def __init__(self, host):
        self.base = f"https://{host}"
        cred = git("credential", "fill", stdin=f"protocol=https\nhost={host}\n\n")
        fields = dict(l.split("=", 1) for l in cred.splitlines() if "=" in l)
        user, secret = fields.get("username"), fields.get("password")
        if not secret:
            sys.exit(f"{host}에 저장된 git 자격 증명이 없다. 이 저장소를 https로 한 번 push하거나 pull해서 자격 증명을 저장한다.")
        self.headers = {"PRIVATE-TOKEN": secret}
        if self.request("GET", "/api/v4/user", fail=False) is None:
            # 저장된 값이 PAT가 아니라 계정 비밀번호면 OAuth 토큰으로 바꾼다.
            self.headers = {}
            res = self.request("POST", "/oauth/token", form={"grant_type": "password", "username": user,
                                                              "password": secret}, fail=False)
            if not res or "access_token" not in res:
                sys.exit("저장된 자격 증명으로 GitLab API에 로그인하지 못했다. PAT가 저장돼 있는지, "
                         "GitLab에서 비밀번호 OAuth 로그인이 허용돼 있는지 확인한다.")
            self.headers = {"Authorization": f"Bearer {res['access_token']}"}

    def request(self, method, path, body=None, form=None, fail=True):
        data, headers = None, {**self.headers, "Accept": "application/json"}
        if body is not None:
            data, headers["Content-Type"] = json.dumps(body).encode(), "application/json"
        elif form is not None:
            data, headers["Content-Type"] = urllib.parse.urlencode(form).encode(), "application/x-www-form-urlencoded"
        req = urllib.request.Request(self.base + path, data=data, method=method, headers=headers)
        try:
            with urllib.request.urlopen(req) as res:
                text = res.read().decode()
                return json.loads(text) if text else {}
        except urllib.error.HTTPError as e:
            if not fail:
                return None
            sys.exit(f"{method} {path.split('?')[0]} -> {e.code}\n{e.read().decode()[:500]}")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--title", required=True)
    ap.add_argument("--body-file", required=True, help="MR 설명 마크다운 파일")
    ap.add_argument("--target", help="대상 브랜치. 없으면 GitLab 프로젝트의 기본 브랜치")
    ap.add_argument("--apply", action="store_true", help="GitLab에 반영한다. 없으면 확인만 한다.")
    state = ap.add_mutually_exclusive_group()
    state.add_argument("--draft", action="store_true", help="Draft로 만들거나 Draft로 되돌린다.")
    state.add_argument("--ready", action="store_true", help="Draft를 풀고 /jenkins 댓글로 빌드를 건다.")
    args = ap.parse_args()

    body = Path(args.body_file).read_text(encoding="utf-8")
    problems = check_body(body)
    if problems:
        sys.exit("MR 설명을 고쳐야 한다:\n- " + "\n- ".join(problems))
    branch = git("branch", "--show-current")
    if not branch:
        sys.exit("브랜치를 알 수 없다(detached HEAD).")
    if not re.search(r"- [A-Z][A-Z0-9]+-\d+\s*$", args.title):
        sys.exit("MR 제목이 Jira 키로 끝나지 않는다. 예: S001-U1 feat: 이메일 가입 - S15P31E104-104")
    host, path = remote()
    print(f"GitLab: {host}/{path}\n브랜치: {branch} → {args.target or '(기본 브랜치)'}\n제목: {args.title}\n설명: {len(body)}자, 필수 칸 {len(REQUIRED)}개 확인")
    if not args.apply:
        if args.target:
            check_sync(branch, args.target)
            print(f"origin/{args.target} 최신 포함, push 완료 확인")
        print("\n확인만 했다. 반영하려면 --apply를 붙인다.")
        return

    gl = GitLab(host)
    pid = urllib.parse.quote(path, safe="")
    target = args.target or gl.request("GET", f"/api/v4/projects/{pid}")["default_branch"]
    check_sync(branch, target)
    found = gl.request("GET", f"/api/v4/projects/{pid}/merge_requests?state=opened&source_branch="
                              f"{urllib.parse.quote(branch, safe='')}")
    # GitLab은 제목 앞 "Draft:"로 Draft 여부를 정한다. 옵션이 없으면 지금 상태를 유지한다.
    draft = args.draft or (not args.ready and bool(found) and found[0].get("draft"))
    title = f"Draft: {args.title}" if draft else args.title
    fields = {"title": title, "description": body, "squash": False}  # 체크박스별 커밋을 남기려고 squash를 끈다.
    if found:
        mr = gl.request("PUT", f"/api/v4/projects/{pid}/merge_requests/{found[0]['iid']}", fields)
        print(f"기존 MR !{mr['iid']}의 제목과 설명을 바꿨다: {mr['web_url']}")
    else:
        if args.ready:
            sys.exit("--ready는 열린 MR이 있어야 한다. 먼저 --draft로 만든다.")
        mr = gl.request("POST", f"/api/v4/projects/{pid}/merge_requests",
                        {**fields, "source_branch": branch, "target_branch": target})
        print(f"MR !{mr['iid']}를 만들었다: {mr['web_url']}")
    print("상태: Draft (Jenkins 빌드·자동 리뷰 안 함)" if draft else "상태: ready")
    if args.ready:
        # ready로 바꾸기만 하면 새 커밋이 없어 Jenkins trigger가 걸리지 않는다.
        gl.request("POST", f"/api/v4/projects/{pid}/merge_requests/{mr['iid']}/notes", {"body": "/jenkins"})
        print("MR에 /jenkins 댓글을 남겨 빌드를 걸었다.")


if __name__ == "__main__":
    main()
