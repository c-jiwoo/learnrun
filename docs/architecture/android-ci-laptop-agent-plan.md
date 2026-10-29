# Android CI 노트북 agent (2026-10-29, 적용됨)

낮(9~18시)에는 노트북에서 Android 빌드를 빠르게 돌려 머지를 앞당기고, 노트북이 꺼져 있으면 EC2에서 메모리를 줄인 구성으로 돌린다(001 T191). 처음에는 WSL systemd 서비스로 계획했지만 Docker Desktop 컨테이너로 바꿔 적용했다. 띄우는 법은 `infra/jenkins/agent/README.md`.

## 왜

- EC2(15GB, vCPU 4)는 API 서버·DB·관측 스택과 같이 써서 Android 검사를 `--max-workers=2`·단계 분리로 돌린다(`docs/troubleshooting/2026-10-28-jenkins-android-oom.md`). OOM은 없어졌지만 전체 검사 MR은 19~37분 걸린다.
- MR의 94%가 9~18시에 생긴다(10/21~10/29, 205개 중 193개). 이 시간에 빌드가 빨라지면 대기열이 바로 줄어든다.
- 노트북: Galaxy Book(Core Ultra 9 185H 22스레드, RAM 64GB), Docker Desktop(WSL2). tailnet으로 EC2 Jenkins에 닿는다.

## 구성

```
GitLab MR ─▶ EC2 Jenkins(controller) ─┬─ 노트북 agent 있음 ─▶ 노트북 컨테이너에서 Android 검사(제한 없이)
                                       └─ 없음(20초 안에 못 잡음) ─▶ EC2에서 단계 분리·workers 2
           Server·Web·배포는 항상 EC2
```

- **노드**: casc(`infra/jenkins/casc/casc.yaml`)에 `android-laptop`(라벨 `android`, EXCLUSIVE, executor 1, WebSocket inbound, `ANDROID_HOME=/opt/android-sdk`). 노트북이 tailnet으로 `http://100.117.255.125:8081/jenkins/`에 붙으므로 EC2 포트를 새로 열지 않는다.
- **Jenkinsfile Android 단계**:
  - `node('android')`를 20초 timeout으로 먼저 잡아 본다(`androidAgentReady`). 잡히면 거기서, 못 잡으면 EC2에서 돈다.
  - 노트북에서는 같은 커밋을 checkout하고 MR이면 컨트롤러가 합친 것과 같은 대상 커밋(`TARGET_SHA`)을 합친다(`checkoutForAndroid`).
  - 테스트 결과는 agent에서 `junit`으로 모은다. push 빌드의 serverDebug APK도 agent에서 `archiveArtifacts`로 남긴다.
  - `build-android.log`(실패 댓글용)와 `android/**/build/reports/lint-results-*.xml`(경고 집계 `recordIssues`용)은 agent에서 stash하고 컨트롤러에서 unstash한다. agent가 stash 전에 끝났으면 unstash를 건너뛰고 원래 오류를 남긴다.
  - 지난 lint 결과가 섞이지 않게 컨트롤러는 '체크아웃' 단계에서, agent는 checkout 전에 `lint-results-*.xml`을 지운다.
  - 노트북에서는 메모리 제한 옵션 없이 돈다(workers 기본, Kotlin daemon 사용). 단계 분리와 바뀐 모듈만 검사는 그대로다.
- **노트북 컨테이너**(`infra/jenkins/agent/`):
  - 이미지: `jenkins/inbound-agent:latest-jdk21` + EC2 Jenkins 이미지와 같은 Android SDK 패키지(`platforms/android-37.0`, `build-tools/37.0.0`·`36.0.0`, `platform-tools`). compileSdk를 올리면 두 Dockerfile을 같이 맞춘다.
  - `compose.yaml`: `restart: unless-stopped`, 메모리 한도 16GB(`mem_limit`·`memswap_limit`), 작업 폴더·Gradle 캐시는 볼륨(`agent-work`, `gradle-cache`)이라 컨테이너를 다시 만들어도 남는다. 노트북 개발용 `~/.gradle`과 섞이지 않는다.
  - secret은 `agent.env`(`JENKINS_SECRET`)에만 둔다. git에 올리지 않는다.
- **시간대**: 따로 스케줄을 두지 않는다. Docker Desktop이 떠 있고 agent가 붙어 있으면 쓰고, 빌드에 쓰지 않을 때는 `docker compose stop`.

## 노트북 쪽 준비

- Docker Desktop "Start Docker Desktop when you sign in"을 켠다. 컨테이너는 Docker가 뜨면 같이 뜬다.
- Tailscale 로그인 상태 유지.
- 전원 연결 시 절전 안 함, 덮개 닫아도 동작 유지.
- agent secret은 Jenkins 화면 Nodes > `android-laptop`에서 받아 `agent.env`에 넣는다. 대화·커밋에 남기지 않는다.

## 위험과 대응

| 위험 | 대응 |
| --- | --- |
| 빌드 중 노트북 절전·네트워크 끊김 | 그 빌드는 실패. watchdog의 "15분 로그 없음" 규칙이 끊고, `/jenkins`로 다시 돌리면 agent가 없으니 EC2로 간다 |
| 노트북 RAM을 개발과 같이 씀 | 컨테이너 메모리 한도 16GB, agent executor 1 |
| 노트북 환경이 EC2와 달라 결과가 다름 | JDK 21·SDK 패키지를 Jenkins Dockerfile과 맞춘다. lockfile로 의존성은 같다 |
| 개인 노트북에 GitLab clone 자격 증명이 내려감 | Jenkins credential은 빌드 중에만 쓰이고 컨테이너에 남지 않는다. 노트북 분실 시 agent secret 재발급 |
| 노트북 주인이 자리를 비움 | agent가 없으면 EC2로 자동 전환되므로 빌드가 멈추지는 않는다 |

## 기대 효과

- 노트북에서 Android 전체 검사는 제한 없이 10분 안팎으로 예상한다. 아래 실측으로 확인한다. EC2 대기열에서 Android 빌드가 빠져 Server·Web만 도는 MR도 빨라진다.

## 적용 순서

1. Jenkinsfile Android 단계 분기·casc 노드 추가 → 머지(완료).
2. EC2에서 `git pull` 뒤 casc 다시 읽기(`infra/README.md`의 Jenkins 설정 바꾸기).
3. 노트북에 agent 컨테이너 띄우기(`infra/jenkins/agent/README.md`), 전원 설정.
4. 노트북 켠 상태·끈 상태로 MR 하나씩 돌려 양쪽 경로를 확인하고 시간을 잰다(아래 표).

## 실측 기록

빌드 로그 첫머리의 `Android는 android-laptop에서 빌드한다.` / `노트북 agent가 없어 EC2에서 Android를 빌드한다.`로 경로를 확인한다. 소요 시간은 Android 단계 시간이다. lint 경고가 빌드 화면 Warnings에 잡히는지도 같이 본다.

| 날짜 | Jenkins 빌드 | MR | 경로(노트북·EC2) | 검사 범위(전체·일부) | Android 단계 소요 | lint 경고 집계 |
| --- | --- | --- | --- | --- | --- | --- |
|  |  |  | 노트북 |  |  |  |
|  |  |  | EC2 |  |  |  |

## 같이 할 것: 전체 검사로 잡히는 MR 줄이기

10-28 적용 뒤 Android가 있는 MR 8개 중 7개가 전체 검사였다. 원인은 모두 core 모듈 변경이다.

| MR | 전체 검사가 된 이유 |
| --- | --- |
| !274 | core/data, core/domain |
| !280 | core/data, core/fixtures |
| !236 | core/data, core/domain |
| !255 | core/domain |
| !278 | core/designsystem |
| !271 | core/data |
| !266 | core/data, core/domain, core/fixtures |
| !268 | (전체 아님: `:wear`만, 5분) |

규칙이 틀린 건 아니다. core를 바꾸면 그 core를 쓰는 모듈을 검사해야 한다. 다만 지금은 core 아무 데나 바뀌면 전체를 검사한다. 실제 의존 관계는 이렇다.

| 바뀐 모듈 | 쓰는 모듈 |
| --- | --- |
| `:core:data` | `:app`, `:wear`만 |
| `:core:simulator` | `:app`, `:core:data`, `:feature:tracking` |
| `:core:designsystem` | `:app`, `:prototype`, feature 13개(wear 제외) |
| `:core:domain`, `:core:fixtures` | 거의 전부 |

가장 흔한 원인인 `:core:data`는 `:app`·`:wear`만 쓴다. "바뀐 core 모듈 + 그 모듈을 쓰는 모듈"만 검사하면 `!271` 같은 core/data만 바꾼 MR은 `:core:data`·`:app`·`:wear`만 검사한다. 의존 관계는 `build.gradle.kts`의 `project(":...")`에서 뽑아 Jenkinsfile에 표로 두거나, Gradle task로 계산한다(001 T192).
