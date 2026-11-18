"""spec-kit의 spec.md·tasks.md를 읽어 Jira Epic·Story·Task를 만들고 상태를 맞춘다.

규칙: docs/conventions/jira.md
사용:
  python scripts/speckit_jira.py specs/001-xxx            # 계획만 출력(dry-run)
  python scripts/speckit_jira.py specs/001-xxx --apply    # Jira에 반영
  python scripts/speckit_jira.py specs/001-xxx --apply --sprint   # 새 이슈를 활성 스프린트에 추가
  python scripts/speckit_jira.py specs/001-xxx --apply --points S001-U1=8,S001-P2=13   # 새 이슈의 스토리 포인트

설정: 레포 루트 .env.local에 KEY=VALUE로 둔다. 셸 환경 변수보다 .env.local이 우선한다.
  JIRA_EMAIL, JIRA_API_TOKEN (필수), JIRA_BASE_URL, JIRA_PROJECT_KEY, JIRA_BOARD_ID,
  JIRA_STORY_POINTS_FIELD (스토리 포인트 필드 ID. 없으면 필드 이름으로 찾는다)
"""
import argparse
import base64
import json
import os
import re
import subprocess
import sys
import urllib.error
import urllib.request
from pathlib import Path


def load_env_local():
    """레포 루트의 .env.local 값을 셸 환경 변수보다 우선해 쓴다."""
    path = Path(__file__).resolve().parent.parent / ".env.local"
    if not path.exists():
        return
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, _, value = line.removeprefix("export ").partition("=")
        os.environ[key.strip()] = value.strip().strip("\"'")


load_env_local()

BASE_URL = os.environ.get("JIRA_BASE_URL", "https://ssafy.atlassian.net").rstrip("/")
PROJECT = os.environ.get("JIRA_PROJECT_KEY", "S15P31E104")
BOARD = os.environ.get("JIRA_BOARD_ID", "16677")

# S15P31E104에서 확인한 값. 이슈 유형 이름이 한국어라 ID로 지정한다.
TYPE_EPIC, TYPE_STORY, TYPE_TASK = "10000", "10001", "10002"
PRIORITY = {"P1": "2", "P2": "3", "P3": "4"}  # High, Medium, Low
LINK_BLOCKS = "Blocks"
LINK_RELATES = "Relates"
POINTS_FIELD = None  # main에서 Jira 필드 목록으로 정한다.
STORY_POINTS_NAMES = ("Story Points", "Story point estimate", "스토리 포인트", "스토리 포인트 추정")

KEY = r"[A-Z][A-Z0-9]+-\d+"
RE_EPIC = re.compile(rf"^Epic:\s*({KEY})\s*$")
RE_STORY_PHASE = re.compile(rf"^## Phase (\d+): User Story (\d+) - (.+?) \(Priority: (P\d)\)[^()]*?(?: \(({KEY})\))?\s*$")  # 끝의 "🎯 MVP" 같은 꼬리 텍스트는 무시한다.
RE_PHASE = re.compile(rf"^## Phase (\d+): (.+?)(?: \(({KEY})\))?\s*$")
RE_CHECK = re.compile(rf"^\s*- \[( |x|X)\] (T\d+)\s*(.*?)(?: \(({KEY})\))?\s*$")
RE_SPEC_TITLE = re.compile(r"^# (?:Feature Specification:\s*)?(.+?)\s*$")
RE_SPEC_STORY = re.compile(r"^### User Story (\d+) - (.+?)(?: \(Priority: P\d\))?\s*$")


# ---------- 파싱 ----------

def section(lines, start_pattern):
    """start_pattern에 맞는 '## ' 제목 아래 줄들을 다음 '## ' 제목 전까지 돌려준다."""
    out, inside = [], False
    for line in lines:
        if line.startswith("## "):
            inside = bool(re.match(start_pattern, line))
            continue
        if inside:
            out.append(line)
    return out


def parse_spec(path):
    lines = path.read_text(encoding="utf-8").splitlines()
    title = next((m.group(1) for l in lines if (m := RE_SPEC_TITLE.match(l))), path.parent.name)
    criteria = [l.strip()[2:].strip() for l in section(lines, r"## Success Criteria") if l.strip().startswith("- ")]
    scenarios, current, in_acceptance = {}, None, False
    for line in lines:
        m = RE_SPEC_STORY.match(line)
        if m:
            current, in_acceptance = int(m.group(1)), False
            scenarios[current] = []
            continue
        if line.startswith("## ") or line.startswith("### "):
            current = None
            continue
        if current is None:
            continue
        if "Acceptance Scenarios" in line:
            in_acceptance = True
        elif in_acceptance and re.match(r"^\s*\d+\.\s", line):
            scenarios[current].append(re.sub(r"^\s*\d+\.\s*", "", line).replace("**", "").strip())
    return {"title": title, "criteria": criteria, "scenarios": scenarios}


def parse_tasks(path):
    """phase마다 체크박스 목록을 돌려준다. 체크박스 줄 끝 키는 변경 Task의 키다."""
    lines = path.read_text(encoding="utf-8").splitlines()
    epic = next((m.group(1) for l in lines[:5] if (m := RE_EPIC.match(l))), None)
    phases = []
    for line in lines:
        m = RE_STORY_PHASE.match(line)
        if m:
            phases.append({"num": int(m.group(1)), "story": int(m.group(2)), "name": m.group(3),
                           "priority": m.group(4), "key": m.group(5), "boxes": []})
            continue
        m = RE_PHASE.match(line)
        if m:
            phases.append({"num": int(m.group(1)), "story": None, "name": m.group(2),
                           "priority": None, "key": m.group(3), "boxes": []})
            continue
        m = RE_CHECK.match(line)
        if m and phases:
            phases[-1]["boxes"].append({"id": m.group(2), "done": m.group(1) in "xX",
                                        "text": re.sub(r"\[(P|US\d+)\]\s*", "", m.group(3)).strip(), "key": m.group(4),
                                        "labels": re.findall(r"\[(US\d+)\]", m.group(3))})
    for p in phases:
        # 라벨은 `[US3]`처럼 대괄호로 적은 것만 본다. 설명 문장 속 "US3"는 다른 Story를 가리키는 참고일 뿐이다.
        labels = {l for b in p["boxes"] for l in b["labels"]}
        if p["story"] and labels - {f"US{p['story']}"}:
            sys.exit(f"Phase {p['num']}: User Story {p['story']}인데 다른 Story 라벨 {sorted(labels)}이 섞여 있다.")
    return epic, phases


def status_of(boxes):
    if boxes and all(b["done"] for b in boxes):
        return "done"
    return "indeterminate" if any(b["done"] for b in boxes) else "new"


def change_groups(p):
    """이미 만든 변경 Task: 키별 체크박스 묶음."""
    groups = {}
    for b in p["boxes"]:
        if b["key"]:
            groups.setdefault(b["key"], []).append(b)
    return groups


# ---------- tasks.md 키 기록 ----------

def write_epic_key(path, key):
    text = path.read_text(encoding="utf-8")
    path.write_text(f"Epic: {key}\n\n{text}", encoding="utf-8")


def write_phase_key(path, num, key):
    lines = path.read_text(encoding="utf-8").split("\n")
    idx = next(i for i, l in enumerate(lines) if (m := RE_PHASE.match(l)) and int(m.group(1)) == num)
    lines[idx] = f"{lines[idx].rstrip()} ({key})"
    path.write_text("\n".join(lines), encoding="utf-8")


def write_box_key(path, ids, key):
    lines = path.read_text(encoding="utf-8").split("\n")
    for i, l in enumerate(lines):
        m = RE_CHECK.match(l)
        if m and m.group(2) in ids and not m.group(4):
            lines[i] = f"{l.rstrip()} ({key})"
    path.write_text("\n".join(lines), encoding="utf-8")


# ---------- Jira ----------

class Jira:
    def __init__(self):
        email, token = os.environ.get("JIRA_EMAIL"), os.environ.get("JIRA_API_TOKEN")
        if not email or not token:
            sys.exit("JIRA_EMAIL, JIRA_API_TOKEN 환경 변수를 설정해야 한다.")
        # base64 명령은 76자마다 줄을 바꿔 긴 토큰의 헤더가 깨지므로 여기서 인코딩한다.
        self.auth = "Basic " + base64.b64encode(f"{email}:{token}".encode()).decode()

    def call(self, method, path, body=None):
        req = urllib.request.Request(
            BASE_URL + path, method=method,
            data=json.dumps(body).encode() if body is not None else None,
            headers={"Authorization": self.auth, "Content-Type": "application/json", "Accept": "application/json"})
        try:
            with urllib.request.urlopen(req) as res:
                text = res.read().decode()
                return json.loads(text) if text else {}
        except urllib.error.HTTPError as e:
            hint = {401: " (이메일·토큰 확인)", 403: " (프로젝트·보드 권한 확인)"}.get(e.code, "")
            sys.exit(f"{method} {path} -> {e.code}{hint}\n{e.read().decode()}")

    def account_id(self):
        return self.call("GET", "/rest/api/3/myself")["accountId"]

    def story_points_field(self):
        if os.environ.get("JIRA_STORY_POINTS_FIELD"):
            return os.environ["JIRA_STORY_POINTS_FIELD"]
        fields = {f["name"]: f["id"] for f in self.call("GET", "/rest/api/3/field")}
        found = next((fields[n] for n in STORY_POINTS_NAMES if n in fields), None)
        if not found:
            sys.exit(f"스토리 포인트 필드를 찾지 못했다({', '.join(STORY_POINTS_NAMES)}). "
                     ".env.local에 JIRA_STORY_POINTS_FIELD=customfield_xxxxx를 적는다.")
        return found

    def create(self, fields):
        return self.call("POST", "/rest/api/3/issue", {"fields": fields})["key"]

    def status_category(self, key):
        return self.call("GET", f"/rest/api/3/issue/{key}?fields=status")["fields"]["status"]["statusCategory"]["key"]

    def sync_status(self, key, current, want):
        """완료된 이슈는 다른 상태로 되돌리지 않는다."""
        if current in ("done", want):
            return
        for t in self.call("GET", f"/rest/api/3/issue/{key}/transitions")["transitions"]:
            if t["to"]["statusCategory"]["key"] == want:
                self.call("POST", f"/rest/api/3/issue/{key}/transitions", {"transition": {"id": t["id"]}})
                print(f"{key} 상태 → {want}")
                return
        sys.exit(f"{key}: '{want}' 상태로 가는 전환이 없다.")

    def link(self, kind, inward, outward):
        self.call("POST", "/rest/api/3/issueLink",
                  {"type": {"name": kind}, "inwardIssue": {"key": inward}, "outwardIssue": {"key": outward}})

    def blocks(self, key):
        links = self.call("GET", f"/rest/api/3/issue/{key}?fields=issuelinks")["fields"]["issuelinks"]
        return {l["outwardIssue"]["key"] for l in links if l["type"]["name"] == LINK_BLOCKS and "outwardIssue" in l}


def adf(*blocks):
    content = []
    for b in blocks:
        if isinstance(b, list):
            if b:
                content.append({"type": "bulletList", "content": [
                    {"type": "listItem", "content": [{"type": "paragraph", "content": [{"type": "text", "text": t}]}]}
                    for t in b]})
        elif b:
            content.append({"type": "paragraph", "content": [{"type": "text", "text": b}]})
    return {"type": "doc", "version": 1, "content": content}


def issue_fields(kind, summary, description, assignee, epic=None, priority=None, points=None):
    """담당자는 실행한 사람이다. Epic이 아닌 이슈는 항상 Epic 아래에 두고 스토리 포인트를 넣는다."""
    fields = {"project": {"key": PROJECT}, "issuetype": {"id": kind}, "summary": summary, "description": description,
              "assignee": {"accountId": assignee}}
    if kind != TYPE_EPIC:
        if not epic or points is None:
            sys.exit(f"{summary}: Epic이 아닌 이슈는 Epic과 스토리 포인트가 있어야 한다.")
        fields["parent"] = {"key": epic}
        fields[POINTS_FIELD] = points
    if priority:
        fields["priority"] = {"id": PRIORITY[priority]}
    return fields


def parse_points(values):
    """--points S001-U1=8,S001-P2=13 → {"S001-U1": 8, "S001-P2": 13}. 1시간 = 1점."""
    points = {}
    for item in ",".join(values).split(","):
        if not item.strip():
            continue
        code, _, n = item.partition("=")
        if not n.strip().isdigit() or int(n) < 1:
            sys.exit(f"--points 형식은 코드=1 이상의 정수다: {item}")
        points[code.strip()] = int(n)
    return points


# ---------- 이름 ----------

def summary(p):
    return p["name"] if p["story"] else f"Phase {p['num']}: {p['name']}"


def change_summary(p, boxes):
    more = f" 외 {len(boxes) - 1}건" if len(boxes) > 1 else ""
    return f"{p['code']} 변경: {boxes[0]['text']}{more}"


def print_naming(spec_dir, phases):
    """phase별 브랜치 이름과 MR 제목. label과 설명은 MR을 올릴 때 채운다."""
    print("\n| 코드 | 브랜치 | MR 제목 |")
    print("| --- | --- | --- |")
    print(f"| - | {spec_dir.name}/spec | (spec 문서 MR) |")
    for p in phases:
        branch = f"{spec_dir.name}/{p['code'].split('-')[1].lower()}"
        print(f"| {p['code']} | {branch} | {p['code']} <label>: {p['name']} - {p['key'] or '<Jira 키>'} |")
        for key, boxes in change_groups(p).items():
            ids = ", ".join(b["id"] for b in boxes)
            print(f"| {p['code']} ({ids}) | {branch} | {p['code']} <label>: <설명> - {key} |")
    sample = next((p for p in phases if p["boxes"]), None)
    if sample:
        print(f"커밋: <코드>-<태스크 ID> <label>: <설명>  예) {sample['code']}-{sample['boxes'][0]['id']} <label>: ...")
    try:
        branch = subprocess.run(["git", "branch", "--show-current"], capture_output=True, text=True).stdout.strip()
    except OSError:
        branch = ""
    if branch == spec_dir.name:
        print(f"주의: 지금 브랜치가 '{branch}'라서 '{branch}/u1' 같은 phase 브랜치를 만들 수 없다. "
              f"원격에 올리기 전에 git branch -m {branch} {branch}/spec 으로 바꾼다.")


# ---------- 실행 ----------

def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("spec_dir")
    ap.add_argument("--apply", action="store_true", help="Jira에 반영한다. 없으면 계획만 출력한다.")
    ap.add_argument("--sprint", action="store_true", help="새로 만든 이슈를 활성 스프린트에 넣는다.")
    ap.add_argument("--points", action="append", default=[],
                    help="새로 만들 이슈의 스토리 포인트. 코드=점수를 쉼표로 잇는다(1시간 = 1점).")
    args = ap.parse_args()
    points = parse_points(args.points)

    spec_dir = Path(args.spec_dir)
    spec_path, tasks_path = spec_dir / "spec.md", spec_dir / "tasks.md"
    if not tasks_path.exists():
        sys.exit(f"{tasks_path}가 없다. /speckit-tasks를 먼저 실행한다.")
    spec = parse_spec(spec_path) if spec_path.exists() else {"title": spec_dir.name, "criteria": [], "scenarios": {}}
    epic, phases = parse_tasks(tasks_path)
    foundational = next((p for p in phases if p["name"].startswith("Foundational")), None)
    stories = [p for p in phases if p["story"]]

    spec_num = re.match(r"^(\d{3})-", spec_dir.name)
    if not spec_num:
        sys.exit(f"spec 폴더 이름이 '001-기능명' 형식이 아니다: {spec_dir.name}")

    # 키가 있는 이슈는 Jira 상태를 본다. 완료된 phase에 키 없는 미완료 체크박스가 있으면 변경 Task로 만든다.
    jira = Jira() if args.apply or os.environ.get("JIRA_API_TOKEN") else None
    state = {}
    for p in phases:
        p["code"] = f"S{spec_num.group(1)}-" + (f"U{p['story']}" if p["story"] else f"P{p['num']}")
        for key in ([p["key"]] if p["key"] else []) + list(change_groups(p)):
            state[key] = jira.status_category(key) if jira else None
        base = [b for b in p["boxes"] if not b["key"]]
        p["pending"] = [b for b in base if not b["done"]] if state.get(p["key"]) == "done" else []
        p["base"] = [b for b in base if b not in p["pending"]]

    # 계획 출력
    print(f"spec: {spec_dir.as_posix()}  Epic: {epic or '(새로 만듦) ' + spec['title']}")
    # 새로 만들 이슈의 코드. 완료된 phase의 변경 Task는 phase 이슈가 이미 있으므로 phase 코드를 그대로 쓴다.
    new_codes = [p["code"] for p in phases if not p["key"] or p["pending"]]
    print("| 코드 | 상태 | 유형 | 제목 | 우선순위 | 포인트 | 체크 | 목표 상태 |")
    print("| --- | --- | --- | --- | --- | --- | --- | --- |")
    for p in phases:
        done = sum(b["done"] for b in p["base"])
        sp = "-" if p["key"] else points.get(p["code"], "?")
        print(f"| {p['code']} | {p['key'] or '새로 만듦'} | {'Story' if p['story'] else 'Task'} | {summary(p)} | "
              f"{p['priority'] or '-'} | {sp} | {done}/{len(p['base'])} | {status_of(p['base'])} |")
        for key, boxes in change_groups(p).items():
            print(f"| {p['code']} | {key} | 변경 Task | {change_summary(p, boxes)} | - | - | "
                  f"{sum(b['done'] for b in boxes)}/{len(boxes)} | {status_of(boxes)} |")
        if p["pending"]:
            print(f"| {p['code']} | 새로 만듦 (원래: {p['key']}) | 변경 Task | {change_summary(p, p['pending'])} | - | "
                  f"{points.get(p['code'], '?')} | 0/{len(p['pending'])} | new |")
    unknown = [c for c in points if c not in new_codes]
    if unknown:
        sys.exit(f"--points에 새로 만들 이슈가 아닌 코드가 있다: {', '.join(unknown)}")
    missing = [c for c in new_codes if c not in points]
    if new_codes:
        print(f"새 이슈 포인트 합계: {sum(points.get(c, 0) for c in new_codes)}점 (1시간 = 1점)")
    if missing:
        print(f"포인트 없음: {', '.join(missing)}. --points로 넣어야 --apply할 수 있다.")
    if foundational and stories:
        print(f"링크: {foundational['code']} blocks " + ", ".join(p["code"] for p in stories))
    if not jira and state:
        print("주의: 토큰이 없어 Jira 상태를 보지 않았다. 완료된 phase의 변경 Task는 토큰을 설정해야 보인다.")
    if not args.apply:
        print_naming(spec_dir, phases)
        print("\n계획만 출력했다. 반영하려면 --apply를 붙인다.")
        return
    if missing:
        sys.exit("스토리 포인트가 없는 새 이슈가 있어 반영하지 않았다.")

    global POINTS_FIELD
    me = jira.account_id()
    if new_codes:
        POINTS_FIELD = jira.story_points_field()

    # Epic
    if not epic:
        desc = adf(f"spec: {spec_path.as_posix()}", "Success Criteria" if spec["criteria"] else None, spec["criteria"])
        epic = jira.create(issue_fields(TYPE_EPIC, spec["title"], desc, me))
        write_epic_key(tasks_path, epic)
        print(f"Epic {epic} 생성")

    # phase 이슈: Setup·Foundational → Story → 나머지 Task 순서
    first_story = min((p["num"] for p in stories), default=float("inf"))
    created = []
    for p in sorted(phases, key=lambda p: (1 if p["story"] else 0 if p["num"] < first_story else 2, p["num"])):
        if p["key"]:
            continue
        tasks_ref = f"tasks: {tasks_path.as_posix()}"
        if p["story"]:
            fields = issue_fields(TYPE_STORY, p["name"], adf(tasks_ref, "인수 조건",
                                  spec["scenarios"].get(p["story"], [])), me, epic, p["priority"], points[p["code"]])
        else:
            fields = issue_fields(TYPE_TASK, summary(p), adf(tasks_ref), me, epic, points=points[p["code"]])
        p["key"] = jira.create(fields)
        state[p["key"]] = "new"
        write_phase_key(tasks_path, p["num"], p["key"])
        created.append(p["key"])
        print(f"{'Story' if p['story'] else 'Task'} {p['key']} 생성: {fields['summary']}")

    # 완료된 phase에 생긴 변경: 변경 Task 하나로 묶고 원래 이슈와 연결한다.
    for p in phases:
        if not p["pending"]:
            continue
        desc = adf(f"tasks: {tasks_path.as_posix()}", f"원래 이슈: {p['key']} (완료된 phase의 변경)",
                   [f"{b['id']} {b['text']}" for b in p["pending"]])
        key = jira.create(issue_fields(TYPE_TASK, change_summary(p, p["pending"]), desc, me, epic,
                                       points=points[p["code"]]))
        jira.link(LINK_RELATES, p["key"], key)
        write_box_key(tasks_path, {b["id"] for b in p["pending"]}, key)
        for b in p["pending"]:
            b["key"] = key
        state[key] = "new"
        created.append(key)
        print(f"변경 Task {key} 생성 (원래 {p['key']}와 연결): {change_summary(p, p['pending'])}")

    # Foundational blocks Story
    if foundational and stories:
        existing = jira.blocks(foundational["key"])
        for i, s in enumerate(p for p in stories if p["key"] not in existing):
            jira.link(LINK_BLOCKS, foundational["key"], s["key"])
            if i == 0 and s["key"] not in jira.blocks(foundational["key"]):
                sys.exit(f"{foundational['key']} → {s['key']} 링크 방향이 반대로 걸렸다. 링크를 확인하고 LINK 방향을 고친다.")
            print(f"링크 {foundational['key']} blocks {s['key']}")

    # 상태
    for p in phases:
        jira.sync_status(p["key"], state[p["key"]], status_of(p["base"]))
        for key, boxes in change_groups(p).items():
            jira.sync_status(key, state[key], status_of(boxes))

    # 스프린트
    if args.sprint and created:
        active = jira.call("GET", f"/rest/agile/1.0/board/{BOARD}/sprint?state=active")["values"]
        if not active:
            sys.exit("활성 스프린트가 없다.")
        jira.call("POST", f"/rest/agile/1.0/sprint/{active[0]['id']}/issue", {"issues": created})
        print(f"{len(created)}개를 스프린트 '{active[0]['name']}'에 추가")

    print_naming(spec_dir, phases)
    print("\n완료. tasks.md에 Jira 키를 기록했다.")


if __name__ == "__main__":
    main()
