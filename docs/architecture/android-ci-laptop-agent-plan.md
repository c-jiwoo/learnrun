# Android CI 노트북 agent 계획 (2026-10-29, 미적용)

2026-11-06 확인: Jenkinsfile·JCasC・`infra/jenkins/agent/`의 Docker 구성이 이미 dev에 들어 있다. 이후 튜닝(`7e9a94e2e`)으로 노트북은 workers 8·test forks 4, EC2는 workers 2·Kotlin in-process를 쓴다. 이 문서 아래의 WSL systemd 방식 대신 현재 `infra/jenkins/agent/README.md`의 Docker 절차를 따른다. T191 구성 검증은 `specs/001-foundation/verification.md`에 기록했다. 실제 online/offline 빌드와 시간 측정은 아직 확인하지 않았다.

낮(9~18시)에는 노트북에서 Android 빌드를 빠르게 돌려 머지를 앞당기고, 노트북이 꺼져 있으면 지금처럼 EC2에서 메모리를 줄인 구성으로 돌린다. 계획만 적었다(001 T191).

## 왜

- EC2(15GB, vCPU 4)는 API 서버·DB·관측 스택과 같이 써서 Android 검사를 `--max-workers=2`·단계 분리로 돌린다(`docs/troubleshooting/2026-10-28-jenkins-android-oom.md`). OOM은 없어졌지만 전체 검사 MR은 19~37분 걸린다.
- MR의 94%가 9~18시에 생긴다(10/21~10/29, 205개 중 193개). 이 시간에 빌드가 빨라지면 대기열이 바로 줄어든다.
- 노트북: Galaxy Book(Core Ultra 9 185H 22스레드, RAM 64GB), WSL `Ubuntu-24.04`(31GB), JDK 21, Android SDK가 이미 있다. tailnet으로 EC2 Jenkins에 닿는다.

## 구성

```
GitLab MR ─▶ EC2 Jenkins(controller) ─┬─ 노트북 agent 있음 ─▶ 노트북에서 Android 검사(제한 없이)
                                       └─ 없음(20초 안에 못 잡음) ─▶ EC2에서 지금 구성(단계 분리·workers 2)
           Server·Web·배포는 항상 EC2
```

- **노드**: casc에 `android-laptop`(라벨 `android`, EXCLUSIVE, executor 1, WebSocket inbound). 노트북이 tailnet으로 `http://100.117.255.125:8081/jenkins/`에 붙으므로 EC2 포트를 새로 열지 않는다.
- **Jenkinsfile Android 단계**:
  - `node('android')`를 20초 timeout으로 먼저 잡아 본다. 잡히면 거기서, 못 잡으면 EC2에서 돈다.
  - 노트북에서는 같은 커밋을 checkout하고 MR이면 컨트롤러가 합친 것과 같은 대상 커밋(`TARGET_SHA`)을 합친다.
  - 테스트 결과·APK는 agent에서 `junit`·`archiveArtifacts`로 모으고, `build-android.log`는 stash로 가져와 실패 댓글에 쓴다.
  - 노트북에서는 메모리 제한 옵션 없이 돌린다(workers 기본, Kotlin daemon 사용). 단계 분리와 바뀐 모듈만 검사는 그대로 둔다.
- **노트북**: WSL systemd user 서비스로 agent 실행. 작업 폴더 `~/jenkins-agent`, Gradle 홈 `~/jenkins-agent/gradle-home`(개발용 `~/.gradle`과 분리).
- **시간대**: 별도 스케줄 없이 "노트북이 켜져 있고 agent가 붙어 있으면 쓴다". 9~18시로 못 박고 싶으면 systemd timer로 08:50 start·18:10 stop을 건다.

10-28에 이 구성을 한 번 구현해 문법 검사까지 했다가 접었다(커밋 `2558cde27`). 다시 할 때 그 diff를 출발점으로 쓴다.

## 노트북 쪽 준비

- `.wslconfig`에 `[wsl2] vmIdleTimeout=-1`. WSL은 열린 터미널이 없으면 VM을 내린다.
- Windows 로그온 때 `wsl.exe -d Ubuntu-24.04 --exec /bin/sleep infinity`를 작업 스케줄러로 띄워 systemd가 agent를 올리게 한다.
- 전원 연결 시 절전 안 함, 덮개 닫아도 동작 유지.
- agent secret은 Jenkins 화면에서 파일로만 받아 `~/jenkins-agent/secret`(600)에 둔다.

## 위험과 대응

| 위험 | 대응 |
| --- | --- |
| 빌드 중 노트북 절전·네트워크 끊김 | 그 빌드는 실패. watchdog의 "15분 로그 없음" 규칙이 끊고, `/jenkins`로 다시 돌리면 EC2로 간다 |
| 노트북 RAM을 개발과 같이 씀 | WSL 31GB 중 빌드 피크 10~12GB. 개발 빌드와 겹치면 느려질 수 있어 agent executor는 1 |
| 노트북 환경이 EC2와 달라 결과가 다름 | JDK·SDK 버전을 Jenkins Dockerfile과 맞춘다. lockfile로 의존성은 같다 |
| 개인 노트북에 GitLab clone 자격 증명이 내려감 | Jenkins credential은 빌드 중에만 쓰이고 노트북에 저장되지 않는다. 노트북 분실 시 agent secret 재발급 |
| 노트북 주인이 자리를 비움 | agent가 없으면 EC2로 자동 전환되므로 빌드가 멈추지는 않는다 |

## 기대 효과

- 노트북에서 Android 전체 검사는 제한 없이 10분 안팎으로 예상(측정 필요). EC2 대기열에서 Android 빌드가 빠져 Server·Web만 도는 MR도 빨라진다.

## 적용 순서

1. `2558cde27` diff를 지금 Jenkinsfile(단계 분리·바뀐 모듈)에 합쳐 다시 만든다. `pipeline-model-converter/validate`로 확인.
2. casc 노드 추가 MR → 머지 → EC2에서 casc 다시 읽기.
3. 노트북에 agent 설치(`infra/jenkins/agent/`), WSL·전원 설정.
4. 노트북 켠 상태·끈 상태로 MR 하나씩 돌려 양쪽 경로를 확인하고 시간을 잰다.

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
