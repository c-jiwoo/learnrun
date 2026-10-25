#!/usr/bin/env python3
# Jenkins 빌드 감시: 쓸모없거나 멈춘 빌드를 중단하고, 끝난 빌드 결과와 서버 이상을 한 줄씩 남긴다.
# - 머지·닫힌 MR의 빌드, 옛 커밋을 빌드 중인 MR 빌드(최신 커밋으로 /jenkins 다시 요청), 15분 넘게 로그가 없는 빌드를 중단한다.
# - 대기열의 머지·닫힌 MR과 같은 MR 중복 항목을 취소한다.
# - 메모리 여유 1GB 미만, 디스크 85% 이상, Jenkins·GitLab 응답 오류는 상태가 바뀔 때만 남긴다.
# infra/watchdog/compose.yaml로 띄운다. 비밀값은 infra/jenkins/jenkins.env(env_file)에서 받고 출력하지 않는다.
import base64, http.cookiejar, json, os, re, shutil, sys, time, urllib.parse, urllib.request

J = os.environ.get("JENKINS_URL_INTERNAL", "http://100.117.255.125:8081/jenkins")
GL = "https://lab.ssafy.com/api/v4/projects/1457745"
STALL_SEC = 15 * 60
POLL = 30

env = os.environ
LOG_FILE = os.environ.get("WATCHDOG_LOG_FILE", "")
auth = "Basic " + base64.b64encode(f"admin:{env['JENKINS_ADMIN_PASSWORD']}".encode()).decode()
jar = http.cookiejar.CookieJar()
opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))


def say(msg):
    line = f"{time.strftime('%H:%M:%S', time.gmtime(time.time() + 9 * 3600))} {msg}"
    print(line, flush=True)
    if LOG_FILE:
        with open(LOG_FILE, "a") as f:
            f.write(line + "\n")


def jget(path, raw=False):
    req = urllib.request.Request(J + path, headers={"Authorization": auth})
    with opener.open(req, timeout=30) as r:
        body = r.read().decode(errors="replace")
    return body if raw else json.loads(body)


def jpost(path):
    crumb = jget("/crumbIssuer/api/json")
    req = urllib.request.Request(J + path, data=b"", method="POST",
                                 headers={"Authorization": auth, crumb["crumbRequestField"]: crumb["crumb"]})
    try:
        opener.open(req, timeout=30).read()
    except urllib.error.HTTPError as e:
        if e.code not in (302, 404):
            raise


def gl(path, method="GET", data=None):
    req = urllib.request.Request(GL + path, method=method, headers={"PRIVATE-TOKEN": env["GITLAB_API_TOKEN"]},
                                 data=urllib.parse.urlencode(data).encode() if data else None)
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.loads(r.read().decode())


def abort(n, why):
    say(f"중단 #{n}: {why}")
    for step in ("stop", "term", "kill"):
        jpost(f"/job/learnrun/{n}/{step}")
        time.sleep(15)
        if not jget(f"/job/learnrun/{n}/api/json?tree=building")["building"]:
            return


def mem_available_mb():
    for line in open("/proc/meminfo"):
        if line.startswith("MemAvailable:"):
            return int(line.split()[1]) // 1024
    return -1


alerts = {}  # 같은 경고를 반복하지 않게 상태가 바뀔 때만 출력한다.


def alert(key, on, msg_on, msg_off):
    if on and not alerts.get(key):
        say(msg_on)
    elif not on and alerts.get(key):
        say(msg_off)
    alerts[key] = on


long_warned = set()
# executor를 처음 잡은 시각. 빌드 시작 시각은 대기열에 들어온 때라 오래 걸림 판단에 쓰지 않는다.
held_since = {}
seen_done = set()
last_len = {}
first = True
while True:
    try:
        mem = mem_available_mb()
        alert("mem", 0 <= mem < 1024, f"경고: 서버 메모리 여유 {mem}MB", f"회복: 서버 메모리 여유 {mem}MB")
        du = shutil.disk_usage("/")
        pct = du.used * 100 // du.total
        alert("disk", pct >= 85, f"경고: 디스크 사용률 {pct}%", f"회복: 디스크 사용률 {pct}%")
        builds = jget("/job/learnrun/api/json?tree=builds[number,building,result,description,duration,timestamp]{0,25}")["builds"]
        execs = jget("/computer/api/json?depth=2&tree=computer[executors[currentExecutable[url]]]")
        holding = {int(m) for c in execs["computer"] for e in c["executors"]
                   for m in re.findall(r"learnrun/(\d+)/", (e.get("currentExecutable") or {}).get("url") or "")}
        for b in builds:
            n, desc = b["number"], b.get("description") or ""
            mr = re.search(r"Merge Request #(\d+)", desc)
            label = f"MR !{mr.group(1)}" if mr else ("dev push" if "push" in desc else desc[:30])
            if not b["building"]:
                if n not in seen_done:
                    seen_done.add(n)
                    if not first:
                        say(f"끝남 #{n} {label}: {b['result']} ({b['duration'] // 1000}s)")
                continue
            if n in holding:
                held_since.setdefault(n, time.time())
            if n in holding and n not in long_warned and time.time() - held_since[n] > 30 * 60:
                long_warned.add(n)
                say(f"경고: #{n} {label} 30분 넘게 빌드 중")
            log = jget(f"/job/learnrun/{n}/consoleText", raw=True)
            # 1·2. MR이 이미 닫혔거나, 더 새 커밋이 올라왔는데 옛 커밋을 빌드 중
            if mr:
                m = gl(f"/merge_requests/{mr.group(1)}")
                if m["state"] != "opened":
                    abort(n, f"{label}이 이미 {m['state']}")
                    continue
                # Jenkinsfile을 읽을 때 받은 dev 커밋은 빼고, 소스 브랜치를 checkout한 줄만 본다(executor를 받기 전에는 없다).
                rev = re.findall(r"Checking out Revision ([0-9a-f]{40}) \(refs/remotes/origin/" + re.escape(m["source_branch"]) + r"\)", log)
                if rev and rev[-1] != m["sha"]:
                    abort(n, f"{label} 옛 커밋 {rev[-1][:8]} 빌드 중 (최신 {m['sha'][:8]})")
                    # 최신 커밋 빌드가 대기열 정리로 빠졌을 수 있어 항상 다시 건다(같은 조합이 이미 성공했으면 T171이 건너뛴다).
                    gl(f"/merge_requests/{mr.group(1)}/notes", "POST", {"body": "/jenkins"})
                    say(f"{label} 최신 커밋으로 /jenkins 다시 걸었다")
                    continue
            # (예전 규칙 3 "한쪽 단계 실패 시 중단"은 뺐다. Jenkinsfile failFast가 처리하고, 여기서 중단하면 실패가 ABORTED로 바뀌어 MR 실패 댓글(T174)이 달리지 않는다.)
            # 4. executor를 잡고 15분 넘게 로그가 늘지 않음
            if n in holding:
                prev = last_len.get(n)
                if prev is None or prev[0] != len(log):
                    last_len[n] = (len(log), time.time())
                elif time.time() - prev[1] > STALL_SEC:
                    abort(n, f"{label} {STALL_SEC // 60}분 넘게 로그 없음(멈춤)")
        # 대기열: 머지·닫힌 MR은 취소하고, 같은 MR이 여럿이면 먼저 들어온 하나만 남긴다.
        kept = set()
        for item in jget("/queue/api/json")["items"]:
            causes = [a for a in item.get("actions", []) if a.get("causes")]
            text = causes[0]["causes"][0].get("shortDescription", "") if causes else ""
            q = re.search(r"Merge Request #(\d+)", text)
            if not q:
                continue
            iid = q.group(1)
            why = None
            if gl(f"/merge_requests/{iid}")["state"] != "opened":
                why = f"MR !{iid}이 이미 닫히거나 머지됨"
            elif iid in kept or any(re.search(rf"Merge Request #{iid}\b", b.get("description") or "") and b["building"] for b in builds):
                why = f"MR !{iid} 빌드가 이미 있음"
            if why:
                jpost(f"/queue/cancelItem?id={item['id']}")
                say(f"대기열 취소: {why}")
            else:
                kept.add(iid)
        first = False
        alert("api", False, "", "회복: Jenkins·GitLab 응답")
    except Exception as e:  # 한 번 실패해도 감시는 계속한다
        alert("api", True, f"경고: Jenkins 또는 GitLab 응답 오류 {type(e).__name__}: {e}", "")
    time.sleep(POLL)
