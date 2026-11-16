> 2026-11-13(S15P31E104-550): 014 친구 기능을 제거했다. 아래 친구 관련 결정·완료 작업은 당시 기록이다. 친구 탭·설정·MVP2 플래그·집계는 없어졌고, FCM 기기 등록·발송은 018 주간 리포트용 공용 push 패키지에 남긴다.

Epic: S15P31E104-82

# Tasks: 기반 — 계정·권한·동의·공통 도메인 모델

**Input**: `specs/001-foundation/`의 spec.md, plan.md, research.md, data-model.md, contracts/(openapi.yaml, android-interfaces.md), quickstart.md

**Prerequisites**: 없음. 001은 저장소 전체 초기화(Setup)와 002~014가 함께 쓰는 공통 계약 1.1.0(Foundational)을 맡는다.

**Tests**: quickstart.md의 자동 테스트(JUnit5, Room in-memory, Robolectric, Compose UI test, Testcontainers, OpenAPI 계약 검사, `checkCoachPhrases`)를 task로 넣었다. SC-006(유실 0), SC-007·SC-009(0건), SC-008(위반 0건)은 자동 검증 task가 있다. 테스트 task는 같은 phase의 구현 task보다 앞에 두고, 먼저 실패하는 것을 확인한다.

**Organization**: Setup → Foundational → User Story(P1: US1·US2·US4·US5 → P2: US3 → P3: US6) → Polish 순서다.

## 표기

- **[P]**: 다른 파일을 건드리고 앞선 미완료 task에 의존하지 않아 병렬로 할 수 있다.
- **[USk]**: spec.md의 User Story k에 속한 task. Setup·Foundational·Polish에는 붙이지 않는다.
- Android 패키지는 `com.learnrun.*`, 서버 패키지는 `com.learnrun.<domain>`이다. 경로는 plan.md Project Structure를 따른다.
- **1.1.0**: 공통 계약 1.1.0(spec.md Key Entities `공통 계약 개정: 2026-10-19 (1.1.0)`, research 11절)에서 더한 항목을 다루는 task다.

---

## Phase 1: Setup (S15P31E104-83)

**목적**: 모노레포 전체(android·server·shared)를 만들고 로컬과 CI에서 lint·test를 돌릴 수 있게 한다. 002~012의 Setup은 자기 feature 모듈만 추가하고 이 phase를 전제로 한다.

- [x] T001 Android Gradle 프로젝트 뼈대를 만든다: Gradle wrapper, `settings.gradle.kts`(`:app`, `:wear`, `:core:domain`, `:core:data`, `:core:designsystem`, `:core:fixtures`, `:feature:foundation` include), 루트 `build.gradle.kts` (android/settings.gradle.kts, android/build.gradle.kts, android/gradlew, android/gradlew.bat, android/gradle/wrapper/)
- [x] T002 version catalog에 Kotlin 2.2.20, AGP, Compose BOM, Compose for Wear OS, Hilt, Coroutines, Room, WorkManager, Retrofit, OkHttp, kotlinx.serialization, Credential Manager, JUnit5, Turbine, Robolectric 버전을 고정하고 dependency locking을 켠다 (android/gradle/libs.versions.toml, android/gradle.properties)
- [x] T003 [P] `core/domain` 순수 Kotlin JVM 모듈을 만든다. Android·Room·Retrofit 의존성 없이 JUnit5·coroutines-test·Turbine만 둔다 (android/core/domain/build.gradle.kts)
- [x] T004 [P] `core/data` Android library 모듈을 만든다. minSdk 28, compileSdk 37, JVM 17, core library desugaring, Room schema export, `fake`/`server` product flavor를 설정한다 (android/core/data/build.gradle.kts)
- [x] T005 [P] `core/designsystem`(Compose), `core/fixtures`(debug/test 전용 소비) 모듈을 만든다 (android/core/designsystem/build.gradle.kts, android/core/fixtures/build.gradle.kts)
- [x] T006 [P] phone 앱 모듈을 만든다. `fake`/`server` flavor로 `fakeDebug`·`serverDebug` variant를 구성하고 Hilt Application·MainActivity를 둔다 (android/app/build.gradle.kts, android/app/src/main/AndroidManifest.xml, android/app/src/main/kotlin/com/learnrun/app/LearnRunApplication.kt, android/app/src/main/kotlin/com/learnrun/app/MainActivity.kt)
- [x] T007 [P] Wear OS 앱 모듈을 만든다(minSdk 30, Compose for Wear OS, `core:domain`·`core:data` 의존) (android/wear/build.gradle.kts, android/wear/src/main/AndroidManifest.xml, android/wear/src/main/kotlin/com/learnrun/wear/WearApplication.kt)
- [x] T008 [P] `feature/foundation` 모듈을 만들고 `core:domain`·`core:designsystem`만 의존하게 한다. feature에서 Retrofit·DAO와 다른 feature 모듈을 직접 참조하지 못하게 의존성을 막는다 (android/feature/foundation/build.gradle.kts)
- [x] T009 [P] Android ktlint·Android lint 설정을 넣고 `./gradlew lint ktlintCheck`가 전 모듈에서 돌게 한다 (android/.editorconfig, android/lint.xml, android/build.gradle.kts)
- [x] T010 서버 Spring Boot 3.5.16 프로젝트를 만든다: Gradle wrapper, Kotlin 2.2.20 plugin, JDK 21 toolchain, Spring MVC·Security·Data JPA·Flyway·Jackson Kotlin, JUnit5·Testcontainers, `local` profile 환경 변수 바인딩 (server/settings.gradle.kts, server/build.gradle.kts, server/gradlew, server/src/main/kotlin/com/learnrun/LearnRunServerApplication.kt, server/src/main/resources/application.yml, server/src/main/resources/application-local.yml)
- [x] T011 [P] PostgreSQL 16 개발 환경을 healthcheck와 함께 정의한다 (server/compose.yaml)
- [x] T012 [P] 서버 ktlint 설정을 넣고 `./gradlew ktlintCheck test`가 돌게 한다 (server/.editorconfig, server/build.gradle.kts)
- [x] T013 [P] `shared/` 폴더를 만들고 코치 규칙 원본 초기본을 둔다: `version`, `displayName=코치`, `speechLevel=HAEYO`, `maxSentencesPerUtterance=1`, `maxSpeechDurationMs=3000`, `textWarningLength=20`, `forbiddenExpressions`, `safeStopPhrase=멈추고 쉬어요` (shared/coach/coach-rules.json)
- [x] T014 GitLab CI에서 Android `lint`·`ktlintCheck`·`:core:domain:test`·`:core:data:testFakeDebugUnitTest`·`:core:fixtures:test`, 서버 `ktlintCheck`·`test`(Docker 서비스로 Testcontainers)를 돌린다 (.gitlab-ci.yml)
- [x] T136 GitLab CI를 쓰지 않으므로 `.gitlab-ci.yml`을 지운다(research 12절). runner가 없어 GitLab CI는 실패 표시만 남기므로 T137보다 먼저 지우고, 그동안은 MR 템플릿의 로컬 검증 항목으로 대신한다 (T014 변경) (.gitlab-ci.yml) (S15P31E104-93)
- [x] T137 Jenkinsfile을 만들어 `dev` 대상 GitLab MR 생성·갱신 때 소스 브랜치에 최신 `dev`를 workspace 안에서 합친 결과로 바뀐 모듈만 돌린다: `android/` 변경이면 Android `lint`·`ktlintCheck`·단위 테스트·`:app`·`:wear` assemble, `server/` 변경이면 서버 `spotlessCheck`·`test`(Docker로 Testcontainers), `shared/`·`Jenkinsfile` 변경이거나 비교 기준을 못 찾으면 둘 다. workspace·Gradle 홈을 유지하고 build cache를 켠다(research 12절) (T014 변경) (Jenkinsfile) (S15P31E104-93)
- [x] T138 Jenkins 결과를 GitLab commit status(이름 `jenkins/build` 고정)로 MR에 남기고 webhook을 받는 즉시 `pending`부터 올려 결과 전 머지를 막으며, 성공·실패를 Mattermost 채널로 알리며, GitLab 프로젝트를 "파이프라인 성공 시에만 머지"로 바꾼다(FR-029) (Jenkinsfile) (S15P31E104-93)
  - 2026-10-26: GitLab 프로젝트 설정 "Pipelines must succeed"는 켜지 않기로 했다. 머지 차단은 팀 규칙으로 지킨다(FR-029 개정). 나머지(`jenkins/build` 상태·즉시 `pending`·Mattermost 알림)는 dev에 들어가 있다.
- [x] T139 `dev` 머지 때 바뀐 모듈을 빌드해 서버는 EC2 개발 서버에 배포하고 앱은 APK를 Jenkins artifact로 보관한다. 빌드·배포 결과도 Mattermost로 알리고, 배포가 실패하면 이전 버전을 그대로 둔다(FR-028·FR-029) (Jenkinsfile, server 배포 설정) (S15P31E104-93)
- [x] T144 서버 빌드를 Java로 바꾼다: `java`(release 21)·Lombok·Spotless를 넣고(Kotlin plugin은 이식이 끝나는 T151에서 뺀다), 앱 진입점과 단위 테스트를 Java로 옮긴다. ktlint 대신 `spotlessCheck` (T010·T012 변경) (server/build.gradle.kts, server/src/) (S15P31E104-103)
- [x] T158 EC2 호스트를 구성한다: nginx·Tailscale·Docker를 호스트에 설치하고, Docker 기본 publish 주소를 `127.0.0.1`(`/etc/docker/daemon.json`)로 둔다. ufw는 공개 인터페이스에 22·80·443, `tailscale0`은 전부 허용한다(어드민 콘솔은 Tailscale 전용, SSH는 SSAFY 주소). nginx는 80(certbot webroot·HTTPS 리다이렉트)과 443(`/api/`→127.0.0.1:8080, GitLab webhook 경로 `/jenkins/project/`→127.0.0.1:8081, 나머지 `/jenkins/`는 404)으로 나누고 certbot 갱신 뒤 reload한다. 서버는 `/srv/S15P31E104` clone에서 pull만 하고 처음 한 번 할 일을 문서로 남긴다(research 12절) (FR-028) (infra/nginx/learnrun-http.conf, infra/nginx/learnrun.conf, infra/README.md) (S15P31E104-216)
- [x] T159 Jenkins를 Docker로 띄운다: `jenkins/jenkins:lts-jdk21`에 Docker CLI·Android SDK(platform 37)·플러그인을 넣은 이미지, host network·8081(ufw로 tailnet에서만 접근)·`/jenkins` prefix·Docker socket, JCasC로 admin·GitLab connection(`lab-ssafy`)·credential(GitLab 토큰, Mattermost webhook)·`learnrun` pipeline job(`dev` 대상 MR과 `dev` push trigger, `pendingBuildName=jenkins/build`)을 둔다. 비밀값은 서버의 `jenkins.env`(커밋하지 않음)로만 받는다 (T158 다음) (FR-028·FR-029) (infra/jenkins/Dockerfile, infra/jenkins/plugins.txt, infra/jenkins/casc.yaml, infra/jenkins/compose.yaml, infra/jenkins/jenkins.env.example, .gitignore) (S15P31E104-216)
- [x] T160 개발 서버를 Docker로 띄운다: `bootJar`를 담는 서버 이미지, PostgreSQL 16 + `learnrun-server:current` compose(API는 `127.0.0.1:8080`, PostgreSQL은 Tailscale IP:5432에만 publish), `learnrun-server:<commit>`을 `current`로 올리고 health(`GET /api/v1/consent-documents`)가 2분 안에 안 뜨면 `previous`로 되돌리는 배포 스크립트. 비밀값은 서버의 `server.env`(커밋하지 않음)로만 받는다 (T158 다음, T139가 사용) (FR-028) (server/Dockerfile, infra/dev-server/compose.yaml, infra/dev-server/deploy.sh, infra/dev-server/server.env.example) (S15P31E104-216)
- [x] T161 서버 clone 위치를 `/srv/S15P31E104`에서 `/home/ubuntu/workspace/S15P31E104`로 옮긴다. 폴더를 그대로 옮기고(서버 env 파일 포함) nginx·Docker drop-in 심볼릭 링크와 두 compose를 새 위치에서 다시 올린 뒤 quickstart E-1·E-2·E-2b와 Jenkins 로그인을 확인한다 (T158 변경) (infra/README.md, infra/jenkins/compose.yaml, specs/001-foundation/research.md) (S15P31E104-216)
- [x] T162 Jenkins 플러그인을 더한다: 단계별 막대 현황(`pipeline-stage-view`)·단계 그래프(`pipeline-graph-view`), 콘솔 색상(`ansicolor`), Android lint·컴파일 경고 수집(`warnings-ng`, Jenkinsfile `recordIssues`, 빌드 성패는 바꾸지 않음), 상태 배지(`embeddable-build-status`), Grafana 연동용 지표(`prometheus`, tailnet 전용), OS를 따르는 테마(`dark-theme`) (T159 변경) (infra/jenkins/plugins.txt, infra/jenkins/casc.yaml, Jenkinsfile) (S15P31E104-216)
- [x] T163 Mattermost 빌드 알림에 결과별 GIF를 붙인다: MR 빌드는 MR 링크, push 빌드는 커밋 링크를 메시지에 달고, 성공은 `success.gif`, 실패는 `failure.gif`를 저장소 `infra/nginx/static/ci/`에 두고 공개 nginx `/static/ci/`로 제공하며, 알림은 색 막대(성공 초록·실패 빨강)와 GIF를 attachment로 보낸다. nginx(`www-data`)는 `ubuntu` 그룹으로 clone을 읽는다 (T138 변경) (Jenkinsfile, infra/nginx/learnrun.conf, infra/nginx/static/ci/, infra/README.md) (S15P31E104-93)
- [x] T165 Jenkins 빌드를 동시에 돌린다. `disableConcurrentBuilds`를 빼고 배포만 lock(`flock`)으로 하나씩, 더 새 커밋이 이미 배포됐으면 건너뛴다 (T137 변경) (Jenkinsfile) (S15P31E104-93)
- [x] T166 Draft MR은 빌드하지 않는다(gitlab trigger `skipWorkInProgressMergeRequest`). ready로 바꾸면 그때 빌드한다. MR 댓글 `/jenkins`로 다시 빌드할 수 있게 note trigger를 켠다 (T137 변경) (infra/jenkins/casc.yaml) (S15P31E104-93)
- [x] T167 Jenkinsfile은 항상 dev에서 읽고, 빌드할 코드는 Jenkinsfile에서 MR 소스 브랜치(push는 dev)를 직접 받는다. 모든 빌드가 같은 파이프라인으로 돌고 MR이 파이프라인을 바꿀 수 없다 (T137 변경) (Jenkinsfile, infra/jenkins/casc.yaml) (S15P31E104-93)
- [x] T168 JCasC 파일을 폴더째 mount해 `git pull`과 reload만으로 반영되게 한다. 파일 하나를 mount하면 pull이 새로 쓴 파일이 컨테이너에 보이지 않는다 (T159 변경) (infra/jenkins/casc/casc.yaml, infra/jenkins/compose.yaml, infra/README.md) (S15P31E104-93)
- [x] T169 Jenkins의 Gradle daemon은 10분 쉬면 내리고, Android 빌드는 lock(`flock`)으로 한 번에 하나만 돈다. Android 빌드 둘이 겹치면 서버 메모리(15GB)가 바닥났다 (T165 변경) (Jenkinsfile) (S15P31E104-93)
- [x] T170 동시 빌드를 되돌린다. `disableConcurrentBuilds`와 executor 1개로 작업 폴더 하나에서 증분 빌드를 유지하고, Android lock은 뺀다. 배포 lock과 옛 커밋 배포 건너뛰기, daemon 정리는 둔다 (T165 변경) (Jenkinsfile, infra/jenkins/casc/casc.yaml) (S15P31E104-93)
- [x] T171 한쪽 단계가 실패하면 나머지를 바로 멈추고(failFast), 이미 성공한 조합(MR은 소스+dev 커밋, dev는 dev 커밋)은 건너뛴다. dev push는 마지막으로 성공한 dev 커밋부터 바뀐 것을 본다 (T137 변경) (Jenkinsfile) (S15P31E104-93)
- [x] T172 Android lint에서 테스트 소스(UnitTest·AndroidTest)를 뺀다(`ignoreTestSources`). lint 분석 task 46개 중 30개가 테스트 소스였다 (T137 변경) (android/build.gradle.kts) (S15P31E104-93)
- [x] T173 Jenkins 결과(`jenkins/build`)를 webhook 이벤트 커밋이 아니라 실제로 빌드한 커밋(`GIT_COMMIT`)에 붙인다. 이벤트와 체크아웃 사이에 push가 있으면 MR 최신 커밋에 결과가 안 붙었다 (T138 변경) (Jenkinsfile) (S15P31E104-93)
- [x] T174 MR 빌드가 실패하면 실패한 단계·테스트·오류 요약과 빌드 로그 링크를 MR 댓글로 남긴다 (T138 변경) (Jenkinsfile) (S15P31E104-93)
- [x] T175 빌드 시작도 Mattermost로 알리고, 알림·실패 댓글·GitLab 상태 링크를 Pipeline Overview(`<빌드>/stages/`)로 보낸다. 빌드·job 화면에 그래프를 기본으로 띄운다 (T138 변경) (Jenkinsfile, infra/jenkins/casc/casc.yaml) (S15P31E104-93)
- [x] T176 Jenkins job 화면을 정리한다. Pipeline Overview와 겹치는 Stage View 플러그인을 빼고, 경고 수집은 파이프라인 끝에서 한 번에 합쳐 차트를 하나만 그린다 (T162 변경) (Jenkinsfile, infra/jenkins/plugins.txt) (S15P31E104-93)
- [x] T177 Mattermost 빌드 알림에 빌드 번호, 대기열 뒤 건수, MR 작성자(GitLab에서 조회), 소스→대상 브랜치를 넣는다 (T175 변경) (Jenkinsfile, infra/jenkins/casc/casc.yaml) (S15P31E104-93)
- [x] T178 Jenkins 감시 스크립트를 저장소에 넣고 Docker로 띄운다(재부팅 뒤 자동 기동). 머지된 MR·옛 커밋·멈춘 빌드 정리, 대기열 중복 취소, 메모리·디스크·응답 이상 기록 (T159 변경) (infra/watchdog/, infra/README.md) (S15P31E104-93)
- [x] T181 Jenkins가 열린 MR에 새 커밋이 올라오면 빌드하게 `triggerOpenMergeRequestOnPush`를 `source`로 바꾼다. `never`면 gitlab-plugin이 MR `update` 이벤트를 `triggerOnlyIfNewCommitsPushed`보다 먼저 거절해 커밋을 더 올린 MR이 다시 빌드되지 않았다 (T137 변경) (infra/jenkins/casc/casc.yaml) (S15P31E104-265)
- [x] T182 서비스 도메인 `learn-run.run`을 붙인다. 앱 API는 `https://learn-run.run/api/v1/`, 친구 공유 링크는 `/f/`이고 SSAFY 주소는 SSH·webhook용으로 둔다 (T158 변경) (infra/nginx/learnrun-domain.conf, android/core/data/build.gradle.kts) (S15P31E104-269)
- [x] T185 Jenkins 컨테이너 메모리를 9g로 제한한다. 빌드가 서버 메모리를 다 써 커널 OOM이 API 서버·DB까지 멈췄다(2026-10-28) (T159 변경) (infra/jenkins/compose.yaml) (S15P31E104-312)
- [x] T186 Jenkins 빌드 단계(Android·Server·Web)를 병렬 대신 순서대로 돌리고, Android 단계가 끝나면 Gradle daemon을 바로 내린다. 병렬 빌드가 메모리를 넘겨 OOM이 세 번 났다(2026-10-28) (T137 변경) (Jenkinsfile) (S15P31E104-317)
- [x] T187 Jenkins 재시작 절차에 quietDown 중 기다리던 빌드는 재시작 뒤 옛 Jenkinsfile로 이어 도니 미리 중단하고 `/jenkins`를 다시 단다고 적는다 (T137 변경) (infra/README.md) (S15P31E104-319)
- [x] T189 Jenkins Android 빌드 메모리를 줄인다: 검사를 코드 스타일·단위 테스트·lint·APK 단계별 Gradle 실행으로 나누고, lint는 변형 하나(fakeDebug·debug)만, MR이 feature·app·wear·prototype src만 바꿨으면 그 모듈(+:app)만 검사하고, `--max-workers=2`와 Kotlin in-process 컴파일로 돌린다. 순차 빌드 뒤에도 Android 단계만으로 Jenkins 9g를 넘겨 OOM이 났다(2026-10-28) (T137 변경) (Jenkinsfile) (S15P31E104-329)
- [ ] T190 배포를 `main` 머지(릴리스 MR) 때만 하도록 바꾼다. 지금은 dev 머지마다 공개 서버(`learn-run.run`)에 자동 배포된다. 계획은 `docs/architecture/release-deploy-plan.md` (T137 변경) (Jenkinsfile, infra/jenkins/casc/casc.yaml) (S15P31E104-331)
- [x] T191 노트북이 켜져 있으면(9~18시) Android 단계를 노트북 Jenkins agent(`android-laptop`)에서 제한 없이 돌리고, 없으면 EC2 단계 분리 구성으로 돌린다. 계획은 `docs/architecture/android-ci-laptop-agent-plan.md` (T189 변경) (Jenkinsfile, infra/jenkins/casc/casc.yaml, infra/jenkins/agent/) (S15P31E104-333)
- [x] T192 core 모듈이 바뀐 MR은 전체 대신 그 모듈과 그 모듈을 쓰는 모듈만 Android 검사한다(`:core:data`는 `:app`·`:wear`만 씀). 10-28 적용 뒤 Android MR 8개 중 7개가 core 변경으로 전체 검사였다 (T189 변경) (Jenkinsfile) (S15P31E104-334)

**Checkpoint**: `android/`·`server/`가 빈 테스트로 빌드되고 Jenkins 빌드가 성공한다(EC2·Jenkins 준비 전에는 같은 명령의 로컬 실행으로 대신한다). `docker compose -f server/compose.yaml up -d` 후 서버가 뜬다.

---

## Phase 2: Foundational (S15P31E104-84)

**목적**: 002~014가 기다리는 공통 계약 1.1.0을 코드로 만든다. 도메인 모델·port, 코치 문구 검사기, Room·outbox·SyncCoordinator, 인증 클라이언트, fake API, 샘플 fixture, 앱 내비게이션 뼈대·시각 표시, 서버 공통 계층·도메인 이벤트·동의 문구·기반 상태 동기화다.

**⚠️ 중요**: 이 phase가 끝나기 전에는 001의 User Story와 002~014 작업을 시작하지 않는다.

### 도메인 모델과 port (core/domain)

- [x] T015 [P] 공통 타입 검증 테스트를 쓴다: NaN·Infinity 거절, `PaceRange` 0 < fast ≤ slow, `Goal` 축별 규칙(1.1.0: RECORD는 distanceMeters 필수·targetTimeMs 선택, WEIGHT는 targetWeightKg·periodWeeks 각각 선택, 축에 맞지 않는 값 거절), null과 0 구분 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/model/CommonTypesTest.kt)
- [x] T016 [P] 공통 타입과 결과 표현을 만든다: `Id`, `Axis`, `Goal`(1.1.0 선택 하위 값), `PaceRange`, `RunMode`, `PhonePosition`, `DomainResult`·`DomainError`(Unauthenticated/Offline/Validation/Conflict/ConsentRequired/Unavailable), `Clock`·`IdGenerator` port (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/CommonTypes.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/common/DomainResult.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/common/Clock.kt)
- [x] T017 [P] 달력 소속·상태 전이 테스트를 쓴다: `zoneId`로 `localDate`·Monday `belongingWeek` 계산, 시간대 변경 후 불변, 목표 변경 예약 `effectiveOn`(월요일에 바꿔도 다음 월요일), `judgementStatus` 전이와 `promotionApplied` 한 번 전이 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/model/CalendarAndTransitionTest.kt)
- [x] T018 [P] `User`(1.1.0 `accountHint`), `UserProfile`(1.1.0 `defaultPhonePosition` nullable), `GoalChangeReservation` 모델과 `effectiveOn` 계산을 만든다(data-model 1~3절) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/User.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/UserProfile.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/GoalChangeReservation.kt)
- [x] T019 [P] `StageState`(1.1.0 `challengeGoal` nullable), `MeasurementResult`(1.1.0 `estimatedTargetTimeMs`), `LadderReservation`, `LadderReplacementHistory` 모델과 상태 enum을 만든다(data-model 4·9~11절) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/stage/)
- [x] T020 [P] 1.1.0 RunRecord 검증 테스트를 쓴다: 측정의 `GoalSnapshot.goal=null` 허용, `segments` seq 중복·시각 역전·같은 kind 겹침 거절, `endedAt=null` 구간은 진행 중 run만 허용, `splitPaceCv` 0~1, `painAreas` 중복 거절과 1.0.0 `painArea`를 한 항목 목록으로 읽기, `trackingEndReason`·`excludedReason` 코드 목록 밖 값 거절 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/model/run/RunRecordValidationTest.kt)
- [x] T021 [P] `RunRecord` aggregate 본체를 만든다: `RunRecord`, `GoalSnapshot`(1.1.0 goal nullable), `RunStartSnapshot`(1.1.0 `autoPause`)·`Judgement`, `CheckIn`(1.1.0 `painAreas`, `painArea` deprecated), `syncState`(data-model 5·6·12절) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/run/RunRecord.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/run/RunStartSnapshot.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/run/CheckIn.kt)
- [x] T022 [P] 추적 표본 타입을 만든다: `RoutePoint`, `Split`, `CadenceSample`, `HeartRateSample`, `Pause`, `WeatherHour`, 1.1.0 `TrackSegment`(`SIGNAL_LOST`/`STOPPED_EXCLUDED`/`HEADWIND`/`APP_GAP`), `TrackingEndReason` 코드, `completed`·`goalCompletedAt`·`cadenceValid`·`trackingRuleVersion`을 담는 tracking 값 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/run/TrackingSamples.kt)
- [x] T023 [P] 신호·인터벌 타입을 만든다: `FatigueSignal`, `VoiceLog`, `Recommendation`, `Interval`(1.1.0 `excludedReason` 코드), 1.1.0 `IntervalSummary`·`IntervalAdjustment`, 1.1.0 `FatigueEvaluation`(data-model 5·17절) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/run/RunSignals.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/run/IntervalSummary.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/run/FatigueEvaluation.kt)
- [x] T024 [P] report 보충 타입을 만든다: `Report`(1.1.0 `splitPaceCv`, `splitPaceVariationSecPerKm` deprecated), 1.1.0 `Improvement`·`GapSource`(DEM/DEVICE/NONE)·`ElevationProfile`, `CalorieEstimate`, `TargetDistanceMeasurement`(data-model 5·7·8·17절) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/run/Report.kt)
- [x] T025 [P] `PermissionState`, `ConsentRecord`, `ConsentState`(효력 계산, `RECONSENT_REQUIRED` 포함), `ConsentSnapshot`, `CoachCharacterRules` 모델을 만든다(data-model 13~15절) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/PermissionState.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/consent/, android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/CoachCharacterRules.kt)
- [x] T026 android-interfaces.md 1.1.0의 공개 port를 선언한다: `AuthRepository`, `ProfileRepository`, `StageRepository`(`selectLadder`), `RunRepository`(`finish(..., origin)`, `supplementTracking(id, TrackingSupplement)`, `completedEvents: Flow<RunCompleted>`, `CompletionOrigin` = LOCAL_FINISH/SYNC_RESTORE/WATCH_TRANSFER), `ConsentRepository`, `SyncCoordinator`, `PermissionStateProvider`, `StageRuleEngine`(`createInitialLadder`), `JudgementEngine`, `CalorieEstimator`, `FeedbackRepository`, `CoachPhraseRuleChecker`, `PhraseRegistry` (android/core/domain/src/main/kotlin/com/learnrun/core/domain/port/)

### 코치 문구 규칙 (core/domain·build)

- [x] T027 [P] `CoachPhraseRuleChecker` 단위 테스트를 쓴다: 이름 불일치, 해요체 불일치, 한 발화 여러 문장, 금지 표현, 20자 초과 경고, `checkSpeech` 3초 초과 실패, `PhraseRegistry`에 같은 phrase key 중복 등록 거절 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/coach/CoachPhraseRuleCheckerTest.kt)
- [x] T028 코치 규칙 parser와 `CoachPhraseRuleChecker` 구현, 각 spec이 phrase key를 등록하는 `PhraseRegistry`를 만든다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/coach/)
- [x] T029 `checkCoachPhrases` Gradle task를 만든다: `shared/coach/coach-rules.json`을 phone·watch resource로 복사하고 version·hash 일치 확인, 등록된 phrase key 전부 검사(실패는 빌드 실패, 20자 초과는 경고) (android/build.gradle.kts, android/app/build.gradle.kts, android/wear/build.gradle.kts)
- [x] T030 CI에 `checkCoachPhrases`를 추가한다 (.gitlab-ci.yml)
- [x] T140 Jenkinsfile의 Android 단계에서 `checkCoachPhrases`를 돌린다 (T030 변경) (Jenkinsfile) (S15P31E104-94)

### Room·outbox (core/data)

- [x] T031 [P] Room in-memory DAO 테스트를 쓴다: run aggregate 저장·조회 왕복(빈 목록과 null 구분, 하위 표 순서), 1.1.0 하위 표 왕복(`run_segments`, 인터벌 요약·조정 내역, 피로 판정 요약, 고도 프로필, `painAreas`, report 1.1.0 열), run 저장과 outbox 추가 원자성, 계정별 DB 격리 (android/core/data/src/test/kotlin/com/learnrun/core/data/db/RunAggregateDaoTest.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/db/OutboxDaoTest.kt)
- [x] T032 계정·프로필·스테이지 쪽 Room entity·DAO를 만든다: `users`(1.1.0 `account_hint`), `user_profiles`(1.1.0 `default_phone_position` nullable), `goal_change_reservations`, `stage_states`(1.1.0 `challenge_goal` nullable), `measurement_results`(1.1.0 `estimated_target_time_ms`), `ladder_reservations`, `ladder_replacement_history`, `consent_records`, `permission_states` (android/core/data/src/main/kotlin/com/learnrun/core/data/db/entity/, android/core/data/src/main/kotlin/com/learnrun/core/data/db/dao/)
- [x] T033 run 본체 Room entity와 `RunDao` 기본 조회를 만든다: `runs`(start snapshot·judgement typed 열, 1.1.0 `auto_pause`·`completed`·`goal_completed_at`·`cadence_valid`·`tracking_rule_version`·`tracking_end_reason`, report 열의 `split_pace_cv`·`gap_source`·`improvement`), `check_ins`(1.1.0 `pain_areas`) (android/core/data/src/main/kotlin/com/learnrun/core/data/db/entity/run/RunEntity.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/db/entity/run/CheckInEntity.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/db/dao/RunDao.kt)
- [x] T034 run 시계열 Room entity를 만들고 `RunDao`에 붙인다: `run_route_points`, `run_splits`, `run_cadence_samples`, `run_heart_rate_samples`, `run_pauses`, `run_weather`, 1.1.0 `run_segments` (android/core/data/src/main/kotlin/com/learnrun/core/data/db/entity/run/RunSampleEntities.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/db/dao/RunDao.kt)
- [x] T035 run 신호·보충 Room entity를 만들고 `RunDao`에 붙인다: `run_signals`, `run_voice_logs`, `run_intervals`, `run_calorie_estimates`, `run_target_distance_measurements`, 1.1.0 `run_interval_summaries`·`run_interval_adjustments`·`run_fatigue_evaluations`·`run_elevation_profiles` (android/core/data/src/main/kotlin/com/learnrun/core/data/db/entity/run/RunSupplementEntities.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/db/dao/RunDao.kt)
- [x] T036 `outbox`, `sync_cursors` entity·DAO와 TypeConverter, `LearnRunDatabase`(1.1.0을 포함한 schema 1 export)를 만들고 계정별 DB 파일을 열고 잠그는 `UserDatabaseProvider`를 둔다 (android/core/data/src/main/kotlin/com/learnrun/core/data/db/LearnRunDatabase.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/db/UserDatabaseProvider.kt, android/core/data/schemas/)

### 네트워크·인증 클라이언트 (core/data)

- [x] T037 [P] openapi.yaml 1.1.0 예제로 DTO 직렬화 테스트를 쓴다: camelCase·RFC3339 UTC·UUID, 알 수 없는 선택 필드 무시, 알 수 없는 enum 원문 보존, `contractVersion` 1.0.0 payload(1.1.0 필드 없음)를 null·빈 목록으로 읽기, deprecated `painArea`·`splitPaceVariationSecPerKm` 읽기 (android/core/data/src/test/kotlin/com/learnrun/core/data/network/DtoSerializationTest.kt)
- [x] T038 계정·프로필·동의·기반 상태 DTO와 도메인 매퍼, Retrofit `FoundationApi`를 openapi.yaml 1.1.0대로 만든다(`TokenPair.accountHint`, nullable `defaultPhonePosition`·`challengeGoal`, `estimatedTargetTimeMs` 포함) (android/core/data/src/main/kotlin/com/learnrun/core/data/network/dto/AccountDtos.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/network/dto/FoundationDtos.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/network/FoundationApi.kt)
- [x] T039 run DTO와 도메인 매퍼를 openapi.yaml 1.1.0대로 만든다: `RunStart`(`autoPause`), `Tracking`(`segments`, `completed`, `goalCompletedAt`, `cadenceValid`, `trackingRuleVersion`, `intervalSummary`, `fatigueEvaluation`), `Report`(`splitPaceCv`, `improvement`, `gapSource`, `elevationProfile`), `CheckIn.painAreas`, 보내는 `contractVersion=1.1.0` (android/core/data/src/main/kotlin/com/learnrun/core/data/network/dto/RunDtos.kt)
- [x] T040 인증 클라이언트를 만든다: Android Keystore로 감싼 `TokenStore`(access·refresh·`accountHint` 보관), access token을 붙이는 OkHttp interceptor, 401이면 refresh를 한 번만 하는 `Authenticator`. 토큰은 로그에 남기지 않는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/auth/TokenStore.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/network/AuthInterceptor.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/network/TokenRefreshAuthenticator.kt)
- [x] T041 `FakeFoundationApi`를 만든다. 같은 DTO로 revision 충돌(409)·401·429·timeout·부분 성공·동의 문구 버전 변경, `GET /consent-documents`, 로그인 응답 `accountHint`를 재현한다 (android/core/data/src/fake/kotlin/com/learnrun/core/data/network/FakeFoundationApi.kt)

### Repository·동기화 (core/data)

- [x] T042 [P] SyncCoordinator 테스트를 쓴다(FakeFoundationApi): 동의→profile/기반 상태→run 전송 순서, ack와 outbox 삭제·cursor 갱신이 한 트랜잭션, 프로세스 재시작 시 SYNCING→PENDING 복구, 401 refresh 1회·409 CONFLICT·422 수정 필요, ack보다 로컬 revision이 앞서면 SYNCED 아님, 1.1.0 `endedAt == null`인 run의 tracking mutation 보류(start는 전송) (android/core/data/src/test/kotlin/com/learnrun/core/data/sync/SyncCoordinatorTest.kt)
- [x] T043 [P] Run·Profile repository 테스트를 쓴다: `RunRepository.start`가 UUID·시작 조건·outbox를 한 트랜잭션으로 저장, watch가 넘긴 runId는 새로 만들지 않음, 시작 snapshot 재저장 거절, `finish` 커밋 뒤 `RunCompleted(origin=LOCAL_FINISH)` 한 번·`WATCH_TRANSFER` origin 전달·커밋 실패 시 미발행, `ProfileRepository.reserveChange`의 동일 항목 재변경 시 이전 예약 취소 (android/core/data/src/test/kotlin/com/learnrun/core/data/repository/RunRepositoryImplTest.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/repository/ProfileRepositoryImplTest.kt)
- [x] T044 [P] `StageRepository.selectLadder` 테스트를 쓴다: 첫 측정 선택은 예약 `APPLIED`·첫 `StageState` 생성·outbox가 한 트랜잭션이고 실패하면 셋 다 없음, 최고 스테이지면 `challengeGoal=null`, 재측정 선택은 `RESERVED`(KEEP은 `KEPT`)만 바꾸고 `StageState`는 그대로, 같은 예약 재선택 거절 (android/core/data/src/test/kotlin/com/learnrun/core/data/repository/StageRepositoryImplTest.kt)
- [x] T045 [P] `RunRepository.supplementTracking` 테스트를 쓴다: `endedAt` 뒤 `TrackingSupplement.Gap`(`gapSplits`+`gapSource`)과 `TrackingSupplement.Fatigue`(`fatigueSignals`+`fatigueEvaluation`)는 묶음별로 한 번만 저장되고 outbox가 같은 트랜잭션에 생김, 같은 묶음 두 번째 호출은 거절하고 저장값 유지, 진행 중 run 호출 거절, 묶음 밖 tracking 필드는 바뀌지 않음 (android/core/data/src/test/kotlin/com/learnrun/core/data/repository/RunTrackingSupplementTest.kt)
- [x] T046 [P] `ProfileRepositoryImpl`(즉시 적용 필드 patch, 목표 변경 예약·취소, 월요일 적용)을 만든다 (android/core/data/src/main/kotlin/com/learnrun/core/data/repository/ProfileRepositoryImpl.kt)
- [x] T047 [P] `RunRepositoryImpl`(start·appendTracking·finish·supplementReport, 영역별 localRevision, 1.1.0 필드 저장)을 만든다 (android/core/data/src/main/kotlin/com/learnrun/core/data/repository/RunRepositoryImpl.kt)
- [x] T048 `RunRepositoryImpl.completedEvents`를 만든다: 완료 저장 트랜잭션 커밋 뒤 `RunCompleted(runId, origin)`을 한 번 내는 hot Flow, `finish`의 `LOCAL_FINISH`·`WATCH_TRANSFER`, 001 sync가 완료된 run을 처음 저장할 때 부르는 내부 `notifyRestoredCompleted(runId)`(`SYNC_RESTORE`) (android/core/data/src/main/kotlin/com/learnrun/core/data/repository/RunRepositoryImpl.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/repository/RunCompletionNotifier.kt)
- [x] T049 `RunRepositoryImpl.supplementTracking(id, TrackingSupplement)`을 만든다: 종료된 run에만 받고, `Gap`은 tracking `gapSplits`와 `Report.gapSource`를, `Fatigue`는 `fatigueSignals`·`fatigueEvaluation`을 바꾼다. 묶음별 적용 여부(`supplementedGroups`)를 run에 남겨 같은 묶음 재호출은 `Validation(SUPPLEMENT_ALREADY_APPLIED)`로 거절하고, 저장·outbox를 한 Room 트랜잭션으로 묶는다. 009 DEM GAP 확정과 008 종료 계산이 쓴다 (android/core/data/src/main/kotlin/com/learnrun/core/data/repository/RunRepositoryImpl.kt)
- [x] T050 [P] `StageRepositoryImpl`의 저장·관찰 부분(observe, observeReservations, saveAssessment, finalizeJudgement의 runId 기준 1회 저장)을 만든다. `prepareStart`의 규칙은 `StageRuleEngine`(004)에 위임한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/repository/StageRepositoryImpl.kt)
- [x] T051 `StageRepositoryImpl.selectLadder`를 만든다: 첫 측정은 `StageRuleEngine.createInitialLadder`로 사다리·도전 목표·첫 주 guide를 받아 예약 `APPLIED`·`StageState` 생성·guide(004 표가 있으면)·outbox를 한 Room 트랜잭션으로 저장, 재측정은 예약 상태만 바꾼다. 004 규칙 구현 전에는 `core/fixtures`의 fake rule로 테스트한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/repository/StageRepositoryImpl.kt, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/fake/FakeStageRuleEngine.kt)
- [x] T052 [P] `ConsentRepositoryImpl`의 로컬 저장·관찰·`snapshotAtStart`를 만든다(철회·재동의·버전 처리는 US5) (android/core/data/src/main/kotlin/com/learnrun/core/data/repository/ConsentRepositoryImpl.kt)
- [x] T053 `SyncCoordinatorImpl`과 `SyncWorker`를 만든다: 네트워크 조건 one-time unique work, 앱 복귀·종료 저장·연결 복구 때 즉시 호출, 지수 backoff·jitter, 계정별 격리, `observeStatus()`, 1.1.0 진행 중 run의 tracking mutation 보류 (android/core/data/src/main/kotlin/com/learnrun/core/data/sync/SyncCoordinatorImpl.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/sync/SyncWorker.kt)
- [x] T054 Hilt 모듈로 `fakeDebug`는 Room + FakeFoundationApi, `serverDebug`는 Room + Retrofit adapter를 주입한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/di/DataModule.kt, android/core/data/src/fake/kotlin/com/learnrun/core/data/di/ApiModule.kt, android/core/data/src/server/kotlin/com/learnrun/core/data/di/ApiModule.kt)

### 샘플 fixture (core/fixtures)

- [x] T055 [P] fixture 결정성 테스트를 쓴다: 같은 seed·clock·owner는 같은 id·수치·시각, 시나리오끼리 id 겹치지 않음, 모든 bundle이 data-model 1.1.0 검증 규칙을 통과 (android/core/fixtures/src/test/kotlin/com/learnrun/core/fixtures/SampleRunGeneratorTest.kt)
- [x] T056 `SampleRunGenerator`·`SampleScenario`·`SampleBundle.seedInto` 뼈대와 측정 시나리오 `FIRST_VALID`, `INVALID_ASSESSMENT`를 만든다(측정은 `GoalSnapshot.goal=null`, RECORD 축이면 `estimatedTargetTimeMs`) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/SampleRunGenerator.kt, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/SampleScenario.kt)
- [x] T057 스테이지 러닝 시나리오 `MAINTENANCE`, `CHALLENGE_PASS`, `CHALLENGE_FAIL`을 더한다(1.1.0 `completed`·`goalCompletedAt`·`segments`·`splitPaceCv`·`improvement` 채움) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/scenario/StageRunScenarios.kt)
- [x] T058 시나리오 `INTERVAL`, `FATIGUE`, `HIGH_HEART_RATE`를 더한다(1.1.0 `intervalSummary`·`adjustments`·`fatigueEvaluation`·`STOPPED_EXCLUDED` 구간 채움) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/scenario/IntervalFatigueScenarios.kt)
- [x] T059 시나리오 `WATCH_ONLY`, `NO_CADENCE`, `PERMISSION_REVOKED`를 더한다(`cadenceValid=false`, `trackingEndReason` 코드, `SIGNAL_LOST`·`APP_GAP` 구간) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/scenario/DeviceScenarios.kt)
- [x] T060 시나리오 `NO_WEIGHT`, `TARGET_DISTANCE_REACHED`, `TARGET_DISTANCE_INCOMPLETE`, `WEEK_BOUNDARY`, `TIMEZONE_CHANGED`, `LADDER_REPLACED`를 더한다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/scenario/CalendarScenarios.kt)
- [x] T061 동기화·동의 시나리오를 더한다: `OFFLINE_PENDING`, `DUPLICATE_MUTATION`, `SAME_TIME_DIFFERENT_IDS`, `CONSENT_WITHDRAWN`, `CONSENT_VERSION_CHANGED`, `RECONSENTED` (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/SyncConsentScenarios.kt)
- [x] T062 [P] 순수 단위 테스트용 InMemory repository를 만든다(`completedEvents` 포함) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/fake/)
- [x] T063 debug 빌드 전용 샘플 주입 메뉴를 만든다. 운영 빌드에는 generator가 들어가지 않는다 (android/app/src/debug/kotlin/com/learnrun/app/debug/SampleInjectorScreen.kt)

### 앱 뼈대 (designsystem·app)

- [x] T064 [P] Compose 테마·색·타이포·공통 버튼/다이얼로그를 만든다 (android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/)
- [x] T065 [P] 시각 표시 포맷터 테스트를 쓴다: UTC `Instant`를 사용자 시간대 날짜·시각으로 표시, 기기 시간대를 바꾸면 표시만 바뀌고 저장된 `localDate`·`belongingWeek`는 그대로, 경과 시간·페이스 표기 (android/core/designsystem/src/test/kotlin/com/learnrun/core/designsystem/format/TimeFormatterTest.kt)
- [x] T066 시각 표시 포맷터(FR-022)를 만든다: 사용자 시간대로 날짜·시각·요일을 보여 주는 `TimeFormatter`와 경과 시간·페이스 표기. 모든 feature 화면이 이것을 쓴다 (android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/format/TimeFormatter.kt)
- [x] T067 [P] 내비게이션·설정 뼈대 UI 테스트를 쓴다: 하단 탭 스테이지·나의 기록·설정 3개, 첫 유효 측정 전 잠긴 스테이지 홈, 설정 그룹 순서(계정→목표·러닝→알림→연결→권한·기록 안정성→개인정보·동의) (android/app/src/test/kotlin/com/learnrun/app/navigation/NavigationShellTest.kt)
- [x] T068 NavHost·하단 탭(FR-026)과 설정 화면 그룹 뼈대(FR-027)를 만든다. 각 항목은 담당 feature destination 자리만 두고 친구 탭·그룹은 MVP2 플래그로 숨긴다. feature 모듈끼리 직접 참조하지 않고 화면 이동은 app 모듈 route로 한다 (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt, android/app/src/main/kotlin/com/learnrun/app/settings/SettingsScreen.kt)

### 서버 공통 (server)

- [x] T069 [P] 서버 테스트 기반을 만든다: Testcontainers PostgreSQL 16 base class, `specs/001-foundation/contracts/openapi.yaml`로 요청·응답을 검사하는 `OpenApiContractValidator` (server/src/test/kotlin/com/learnrun/support/PostgresIntegrationTest.kt, server/src/test/kotlin/com/learnrun/support/OpenApiContractValidator.kt)
- [x] T070 [P] 공통 오류 응답 `{error:{code,message,traceId,details}}`, 전역 예외 처리, `Clock` bean, 계약 버전 상수(1.0.0·1.1.0 수용), 로그 redaction 필터(토큰·생년월일·좌표)를 만든다 (server/src/main/kotlin/com/learnrun/shared/)
- [x] T071 [P] 서버 도메인 이벤트를 정의한다: `RunAreaApplied(userId, runId, section, revision)`, `ConsentWithdrawn(userId, consentId, kind, withdrawnAt)`, `AccountDeletionRequested(userId, requestedAt)` Spring `ApplicationEvent`와 커밋 뒤 처리 규칙(android-interfaces 1.1.0 서버 도메인 이벤트) (server/src/main/kotlin/com/learnrun/shared/event/FoundationEvents.kt)
- [x] T072 [P] 서버 `FeedbackProvider` port를 010 시그니처 `suspend fun generate(request: ProviderRequest): ProviderOutcome`로 선언하고 `ProviderRequest`·`RenderedPrompt`·`ProviderOutcome`·`ProviderOutput` 타입을 010 contracts/feedback-provider.md 그대로 둔다. 구현·fake·동의 gate·설정 키는 010이 만든다 (server/src/main/kotlin/com/learnrun/feedback/port/FeedbackProvider.kt)
- [x] T073 계정·동의·세션 표 Flyway migration을 만든다: `users`, `user_profiles`, `auth_sessions`, `consent_documents`, `consent_records`, `sync_mutations`, `change_log` (server/src/main/resources/db/migration/V1__foundation_accounts.sql)
- [x] T074 기록 표 Flyway migration을 만든다: `runs`(조회 키·상태 열 + `start_snapshot`·`tracking`·`report`·`judgement` JSONB, 영역별 revision), `run_calorie_estimates`, `run_target_distance_measurements`, `check_ins` (server/src/main/resources/db/migration/V2__foundation_runs.sql)
- [x] T075 스테이지 표 Flyway migration을 만든다: `goal_change_reservations`, `stage_states`, `measurement_results`, `ladder_reservations`, `ladder_replacement_history` (server/src/main/resources/db/migration/V3__foundation_stage.sql)
- [x] T076 공통 계약 1.1.0 Flyway migration을 만든다: `users.account_hint`, `user_profiles.default_phone_position` nullable, `stage_states.challenge_goal` nullable, `measurement_results.estimated_target_time_ms`, `check_ins.pain_areas`, `runs.completed`·`runs.ended_at` 조회 열과 index, `runs.contract_version` 허용값 1.1.0 (server/src/main/resources/db/migration/V4__contract_1_1_0.sql)
- [x] T077 자체 access JWT 검증 필터와 SecurityConfig를 만든다. 매 요청 계정 status·session 폐기를 확인한다(발급·refresh는 US1) (server/src/main/kotlin/com/learnrun/auth/JwtService.kt, server/src/main/kotlin/com/learnrun/auth/SecurityConfig.kt)

### 서버 동의 문구·기반 상태 동기화 (server)

- [x] T078 [P] 기반 endpoint 계약 테스트를 쓴다: `GET /consent-documents`, `GET /me/foundation`, `POST /me/foundation:sync`, Key Entities에 없는 필드는 400(`additionalProperties`), 1.1.0 nullable `challengeGoal`·`estimatedTargetTimeMs` 왕복 (server/src/test/kotlin/com/learnrun/stage/FoundationContractTest.kt)
- [x] T079 [P] 기반 상태 동기화 통합 테스트를 쓴다: 목표 변경 예약 PENDING→APPLIED/CANCELLED, 사다리 예약 전이(`selectLadder` 결과인 APPLIED + 첫 stage 동시 반영), 교체 이력 append-only, `changeSeq` 계정별 직렬 증가와 cursor 누락 없음, 같은 mutationId 재전송은 원래 응답 (server/src/test/kotlin/com/learnrun/stage/FoundationSyncIntegrationTest.kt)
- [x] T080 동의 문구 문서 seed migration과 `GET /consent-documents`를 만든다(종류·버전·발효 시각·고지 본문, 민감정보 처리 목적·항목·보관 기간·거부권 고지 포함). 가입 동의 단계가 이 문구 버전을 쓴다 (server/src/main/resources/db/migration/V5__consent_documents_seed.sql, server/src/main/kotlin/com/learnrun/consent/ConsentDocumentController.kt)
- [x] T081 `sync_mutations` 멱등 처리(`(userId, mutationId)` unique, payload hash, 원래 ack 재사용)와 `change_log`·`changeSeq` 발급을 커밋과 묶는 공통 서비스를 만든다 (server/src/main/kotlin/com/learnrun/shared/sync/MutationLedger.kt, server/src/main/kotlin/com/learnrun/shared/sync/ChangeLogService.kt)
- [x] T082 `GET /me/foundation`, `POST /me/foundation:sync`를 만든다: 목표 변경 예약, 스테이지 상태, 측정 결과, 사다리 예약·교체 이력의 전이 검증과 다른 spec이 붙일 저장 전 검증 hook 자리 (server/src/main/kotlin/com/learnrun/stage/FoundationSyncService.kt, server/src/main/kotlin/com/learnrun/stage/FoundationController.kt)
- [x] T145 서버 공통 계층(오류 응답·Clock·redaction·도메인 이벤트·`FeedbackProvider` port·JWT 필터·SecurityConfig)을 Java로 옮긴다. 동작·응답 형식 그대로 (T070~T072·T077 변경) (server/src/main/java/com/learnrun/) (S15P31E104-104)
- [x] T146 기반 상태 동기화(`MutationLedger`·`ChangeLogService`·동의 문구·`foundation:sync`)와 테스트 기반·계약 검증기·관련 테스트를 Java로 옮긴다. migration SQL 그대로 (T069·T078~T082 변경) (server/src/) (S15P31E104-104)
- [x] T152 다른 spec이 mutation 종류를 001 동기화 순서에 등록하는 지점을 만든다. 첫 사용처는 profile 바로 뒤에 보낼 002 온보딩 진행 상태다(002 T092) (T053 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/sync/SyncCoordinatorImpl.kt) (S15P31E104-133)
- [x] T153 프로필 직접 변경(`PATCH /me/profile`) 잠금을 002 FR-018 개정(2026-10-21, 축·목표 값은 사다리 유무와 관계없이 바로 적용)에 맞춘다. 축·목표·목표 거리는 잠그지 않고, 주간 빈도만 해당 사용자 `stage_states`가 있을 때 422 RESERVATION_REQUIRED로 막는다(지금은 `weeklyFrequency` 저장 여부로 네 필드를 모두 막아, 온보딩에서 주간 빈도를 저장한 뒤 목표를 다시 저장하거나 설정에서 목표를 바꾸면 422가 난다). 서버 `ProfileService`와 앱 `ProfileRepositoryImpl`의 잠금 판단을 함께 바꾸고, 001 spec·data-model §3의 "축·목표는 예약으로만 바꾼다" 문장도 맞춘다. 스테이지 뒤 목표 변경의 유일한 경로가 PATCH가 되므로 T156(목표 범위 검사)과 함께 머지한다 (T046·T092 변경) (server/src/main/java/com/learnrun/profile/ProfileService.java, android/core/data/src/main/kotlin/com/learnrun/core/data/repository/ProfileRepositoryImpl.kt) (S15P31E104-133)
- [x] T154 `LearnRunNavHost.kt`의 `onboarding` 자리 표시를 002 `onboardingGraph(navController, reminderContent, onCompleted)`로 바꾼다. `reminderContent`에는 012 구현 전까지 건너뛰기만 있는 자리 표시를 넘기고, `onCompleted`는 권한 설명 → 배터리 안내 → 측정 시작 순서(FR-006)로 보낸다. `app`이 `:feature:onboarding`에 이미 의존한다 (002 T022·T052·T055) (T068 변경) (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt) (S15P31E104-133)
- [x] T157 `app` 내비게이션에 온보딩 진입 차단을 붙인다. 002 `OnboardingRepository.observeCompleted()`가 false면 stage 홈·측정 시작·러닝 시작 진입을 `onboarding`(`onboarding/resume`)으로 돌리고 "온보딩을 마쳐요"를 보여 준다(002 FR-024, 002 T056) (T068 변경) (android/app/src/main/kotlin/com/learnrun/app/navigation/OnboardingGate.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt) (S15P31E104-133)
- [x] T155 WEIGHT를 스테이지 축에서 제외하고 프로필 목표는 보존한다. 스테이지 상태·예약·교체 이력의 Android·서버·OpenAPI 검증을 맞춘다 (T019·T082 변경) (S15P31E104-162)
- [x] T164 재측정 KEEP 예약은 `selectedFirstGoal` 축 비교에서 뺀다(data-model 10절). Android·서버 검증과 회귀 테스트 (T155 변경) (LadderReservation.kt, FoundationPayloadValidator.java) (S15P31E104-230)
- [x] T184 `TrackingEndReason`에 1.2.0 `PAUSE_TIMEOUT`(006 FR-032 일시정지 방치 자동 종료)을 더한다. openapi·data-model, Android enum과 006 `FinishReason` 매핑, 003 측정 종료 사유(USER로 봄), 서버 enum을 맞춘다 (T022·T076 변경) (TrackingSamples.kt, RunSessionState.kt, MeasurementCalculator.kt, TrackingEndReason.java) (S15P31E104-300)
- [x] T188 outbox에 쓰는 로컬 변경(온보딩 단계·프로필·체중·stage 등)이 바로 동기화를 요청하게 한다. 지금은 `requestSync`를 부르지 않아 다음 cold start·로그인·연결 복구까지 서버로 가지 않고, 그사이 앱을 지우면 변경이 사라진다(2026-10-28 실기기 확인) (T143 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/sync/) (S15P31E104-95)
- [x] T213 [P] 계약 1.6.0 스테이지 모델 검증 테스트를 쓴다: `Goal`이 DURATION에 `distanceMeters`, DISTANCE에 `targetTimeMs`를 선택으로 받음, `Journey`의 kind·axis 조합(EXTEND=DURATION, REDUCE=DISTANCE, HOLD는 둘 다)·`stageCount` 1~30·`endedAt`과 `endReason`은 함께 채움, `StageState.journeyId`·`journeyKind`와 여정 안 번호 1~30, 새로 만드는 `LadderReservation`은 choice `DEFAULT`·`AWAITING_SELECTION → APPLIED/CANCELLED`만 쓰고 `EASIER`·`KEEP`·`RESERVED`·`KEPT`·`NEXT_STAGE_RUN`은 읽기만 됨, `LadderReplacementHistory`의 reason `NEXT_JOURNEY`와 새 여정 필드, `MeasurementResult.estimatedTargetTimeMs`를 DISTANCE 축에서도 허용(data-model 1.6.0, FR-018) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/model/CommonTypesTest.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/model/stage/JourneyModelTest.kt) (S15P31E104-463)
- [x] T214 [P] 계약 1.6.0 스테이지 모델을 만든다: `JourneyKind`(EXTEND·REDUCE·HOLD)와 `Journey`(data-model 4-1절), `StageState.journeyId`·`journeyKind`, `LadderReservation.appliedJourneyId`·`journeyKind`, `LadderReplacementHistory`의 reason `NEXT_JOURNEY`·`previousJourneyId`·`newJourneyId`·`newJourneyKind`·`referenceMeasurementId`, `Goal` 축별 선택 값, `MeasurementResult.estimatedTargetTimeMs` 축 조건을 바꾼다. 스테이지 축 `RECORD`와 `EASIER`·`KEEP`·`RESERVED`·`KEPT`·`NEXT_STAGE_RUN`은 지우지 않고 이전 행 읽기용으로 둔다(FR-018) (T016·T019 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/CommonTypes.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/stage/) (S15P31E104-463)
- [x] T215 [P] 계약 1.6.0 `RunRecord` 검증 테스트를 쓴다: 새로 시작하는 스테이지 run은 `journeyId`·`journeyKind` 필수이고 측정은 null, `journeyId`가 있으면 axis는 DURATION·DISTANCE만이고 DISTANCE면 목표 거리 필수, journey가 없는 1.6.0 전 `RECORD` run은 그대로 읽힘, `maxContinuousDistanceMeters`는 0 이상·거리 이하, `FixedTimeDistanceMeasurement.fixedDurationMs`는 목표 `durationMs`와 같음, `Recommendation.levelGuidance`의 stageNumber는 1~30이고 `TRY_AGAIN`이면 null(FR-025) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/model/run/RunRecordValidationTest.kt) (S15P31E104-463)
- [x] T216 [P] `RunRecord`에 계약 1.6.0 필드를 더한다: `RunStartSnapshot.journeyId`·`journeyKind`, `Tracking.maxContinuousDistanceMeters`, `FixedTimeDistanceMeasurement`와 `Report.fixedTimeDistanceMeasurement`(data-model 8-1절), `Recommendation.levelGuidance`(`CAN_CLEAR_HIGHER`·`TRY_AGAIN`, stageNumber)(FR-025) (T021·T022·T024 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/run/RunStartSnapshot.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/run/TrackingSamples.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/run/Report.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/run/RunSignals.kt) (S15P31E104-463)
- [x] T217 [P] Room 1.6.0 테스트를 쓴다: `journeys` 왕복과 사용자당 진행 중 여정 하나, `stage_states`·`ladder_reservations`·`ladder_replacement_history` 새 열 왕복, `runs` 시작 조건 journey 열·`max_continuous_distance_meters`·`run_fixed_time_distance_measurements` 왕복(없으면 null), version 23→24 migration 뒤 기존 행은 새 열이 null로 남고 다시 계산하지 않음 (android/core/data/src/test/kotlin/com/learnrun/core/data/db/RunAggregateDaoTest.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/db/JourneyContractMigrationTest.kt, android/core/data/src/androidTest/kotlin/com/learnrun/core/data/db/LearnRunDatabaseMigrationTest.kt) (S15P31E104-463)
- [x] T218 Room에 계약 1.6.0을 반영한다: `JourneyEntity`·`JourneyDao`, `stage_states`·`ladder_reservations`·`ladder_replacement_history` 새 열, `runs`의 `journey_id`·`journey_kind`·`max_continuous_distance_meters`, `run_fixed_time_distance_measurements`(runId FK cascade)와 `RunDao` 연결, version 24 migration·schema export. 1.6.0 Room version은 24 하나로 올리고 이 태스크가 맡는다. 004 `stage_ladders` 여정 열(004 T109), 006 `run_sessions` 연속 거리 열(006 T195), 009 `run_report_details` 수준 안내 열(009 T122)도 entity 필드와 함께 같은 `MIGRATION_23_24`에 넣고, 다른 spec은 version을 더 올리지 않고 이 열을 쓴다. 열 이름은 각 spec data-model을 따른다 (T032~T036 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/db/entity/StageEntities.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/db/entity/run/RunEntity.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/db/entity/run/RunSupplementEntities.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/db/dao/, android/core/data/src/main/kotlin/com/learnrun/core/data/db/LearnRunDatabase.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/db/LearnRunMigrations.kt, android/core/data/schemas/) (S15P31E104-463)
- [x] T219 [P] openapi 1.6.0 DTO 직렬화 테스트를 쓴다: `Journey`·`FoundationState.journeys`(없으면 빈 목록), `StageState`·`RunStart`의 journey 필드, `Tracking.maxContinuousDistanceMeters`, `Report.fixedTimeDistanceMeasurement`, `Recommendation.levelGuidance`, `LadderReservation`·`LadderHistory` 새 필드와 `NEXT_JOURNEY` 왕복, 1.6.0 필드가 없는 payload는 null로 읽음, StageAxis `RECORD`·`EASIER`·`KEEP`·`RESERVED`·`KEPT`·`NEXT_STAGE_RUN` 이전 값 읽기, run `contractVersion`은 1.1.0 그대로 (android/core/data/src/test/kotlin/com/learnrun/core/data/network/DtoSerializationTest.kt) (S15P31E104-463)
- [x] T220 DTO·도메인 매퍼와 `FakeFoundationApi`를 openapi 1.6.0대로 고친다. Fake는 서버처럼 새 행의 스테이지 축 `RECORD`·`EASIER`·`KEEP`·`RESERVED`·`KEPT`·`NEXT_STAGE_RUN`을 422 `INVALID_TRANSITION`으로 거절한다 (T038·T039·T041 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/network/dto/FoundationDtos.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/network/dto/RunDtos.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/db/mapper/RunEntityMapper.kt, android/core/data/src/fake/kotlin/com/learnrun/core/data/network/FakeFoundationApi.kt) (S15P31E104-463)
- [x] T221 [P] `StageRepository` 1.6.0 테스트를 쓴다: 첫 측정의 "시작"(`selectLadder`, choice `DEFAULT`)은 예약 `APPLIED`·`Journey`·첫 `StageState`(journeyId, current=1)·첫 주 guide·outbox를 한 트랜잭션으로 저장하고 실패하면 모두 없음, `EASIER`·`KEEP`과 재측정 `RESERVED` 경로는 `Validation`, `journeys`가 foundation outbox로 나가고 초기 복원·변경분 수신에서 Room에 들어옴 (T044 변경) (android/core/data/src/test/kotlin/com/learnrun/core/data/repository/StageRepositoryImplTest.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/sync/ConflictMergeAndRestoreTest.kt) (S15P31E104-463)
- [x] T222 `StageRepositoryImpl.selectLadder`를 1.6.0에 맞춘다: 004 `createInitialLadder`가 돌려준 `Journey`를 예약 `APPLIED`·`StageState`와 같은 Room 트랜잭션에 저장하고, 재측정 예약을 `RESERVED`·`KEPT`로 바꾸던 분기를 없앤다. `InitialRestore`·`ChangePuller`가 `journeys`를 받아 저장한다 (T051·T095·T115 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/repository/StageRepositoryImpl.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/sync/InitialRestore.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/sync/ChangePuller.kt, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/fake/FakeStageRuleEngine.kt) (S15P31E104-463)
- [x] T223 [P] fixture 1.6.0 테스트를 쓴다: 새 시나리오가 data-model 1.6.0 검증을 통과하고 같은 seed는 같은 값, 시나리오끼리 id가 겹치지 않음 (T055 변경) (android/core/fixtures/src/test/kotlin/com/learnrun/core/fixtures/SampleRunGeneratorTest.kt) (S15P31E104-463)
- [x] T224 스테이지 시나리오(`MAINTENANCE`·`CHALLENGE_PASS`·`CHALLENGE_FAIL`)에 journeyId·journeyKind를 채우고 `EXTEND_FIXED_TIME_REACHED`·`EXTEND_FIXED_TIME_SHORT`(고정 시간 미달), `REDUCE_TARGET_TIME`, `HOLD_DISTANCE`(`maxContinuousDistanceMeters`), `JOURNEY_SWITCHED`(reason `NEXT_JOURNEY`, 새 여정 스테이지 1)를 더한다. `LADDER_REPLACED`는 1.6.0 전 기록으로 남긴다 (T057·T060 변경) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/scenario/StageRunScenarios.kt, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/scenario/CalendarScenarios.kt) (S15P31E104-463)
- [x] T225 [P] 서버 기반 상태 1.6.0 테스트를 쓴다: `journeys` 왕복(없으면 빈 목록)과 `Journey` 검증(kind·axis 조합, stageCount 1~30, 사용자당 진행 중 하나, `endedAt`·`endReason` 함께), StageState·LadderReservation·LadderHistory 새 필드, 새 행의 StageAxis `RECORD`·choice `EASIER`·`KEEP`·status `RESERVED`·`KEPT`·boundary `NEXT_STAGE_RUN`은 422 `INVALID_TRANSITION`이고 저장된 이전 행은 그대로 읽힘, `NEXT_JOURNEY` 이력의 `newStartStageNumber`=1, DISTANCE 측정의 `estimatedTargetTimeMs` 허용, 여정이 없는 계정의 payload(새 필드 없음)는 null·빈 목록으로 읽음. 서버·앱을 같이 배포하므로 1.5.0 앱용 예외는 두지 않는다 (server/src/test/java/com/learnrun/stage/FoundationContractTest.java, server/src/test/java/com/learnrun/stage/FoundationSyncIntegrationTest.java, server/src/test/java/com/learnrun/stage/FoundationPayloadValidatorTest.java, server/src/test/java/com/learnrun/stage/FoundationTransitionsTest.java) (S15P31E104-463)
- [x] T226 Flyway migration을 더한다: `journeys`(진행 중 행 하나만 두는 partial unique index), `stage_states.journey_id`·`journey_kind`, `ladder_reservations.applied_journey_id`·`journey_kind`, `ladder_replacement_history`의 새 열과 reason `NEXT_JOURNEY`, `run_fixed_time_distance_measurements`(runs cascade). 기존 행은 null로 두고 다시 계산하지 않는다 (server/src/main/resources/db/migration/V45__contract_1_6_0_journey.sql) (S15P31E104-463)
- [x] T227 서버 기반 상태 동기화를 1.6.0에 맞춘다: `Journey` record·`JourneyKind`, `FoundationState`·`FoundationMutation.journeys`, `Goal` 축별 선택 값, StageState·LadderReservation·LadderHistory 새 필드, `FoundationPayloadValidator`·`FoundationTransitions`에서 새 행의 이전 값 422 거절과 DISTANCE 측정 `estimatedTargetTimeMs` 허용 (T082·T146·T155·T164 변경) (server/src/main/java/com/learnrun/stage/, server/src/main/java/com/learnrun/shared/model/Goal.java) (S15P31E104-463)
- [x] T232 [P] 앱 도메인 `LadderReplacementHistory` 검증을 1.6.0에 맞추고 테스트를 더한다: 여정 필드(`newJourneyId` 등)가 있으면 `newStartStageNumber`=1로, 여정 필드가 없는 이전 행만 `previousLastStageNumber`+1로 검사, `NEXT_JOURNEY`는 `referenceRunId` 필수, `GOAL_CHANGE`는 `referenceRunId`가 없으면 `referenceMeasurementId`를 받음 (FR-018, data-model 11절) (T019 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/stage/, android/core/domain/src/test/kotlin/com/learnrun/core/domain/model/stage/JourneyModelTest.kt) (S15P31E104-463)
- [x] T233 [P] 서버 여정 전이 테스트를 쓴다: stage의 `journeyId`가 같은 계정의 진행 중 여정이 아니거나 `ladderId`·`journeyKind`가 그 여정과 다르거나 번호가 `stageCount`보다 크면 422, 끝난 여정을 바꾸거나 `endedAt`·`endReason`을 다시 채우면 422, 여정이 바뀔 때 이전 여정 종료(사유가 이력 reason과 같음)와 이력 1건이 함께 오지 않으면 422, `NEXT_JOURNEY` 이력에 `referenceRunId`가 없으면 422, 1.6.0 전 stage(`journeyId` null)를 첫 여정으로 바꾸는 변경은 이력 없이 받음(004 FR-043), 남아 있던 `RESERVED` 예약을 `CANCELLED`로 닫는 변경은 받음, `HISTORY_START_STAGE` 검사는 여정 필드가 없는 이력에만 적용 (data-model 4-1·10·11절) (server/src/test/java/com/learnrun/stage/FoundationSyncIntegrationTest.java, server/src/test/java/com/learnrun/stage/FoundationTransitionsTest.java) (S15P31E104-463)
- [x] T234 `FoundationTransitions`·`FoundationPayloadValidator`에 T233의 여정 전이 규칙을 넣는다. 기존 `HISTORY_START_STAGE`(이어 붙인 번호) 검사는 여정 필드가 없는 이력에만 남긴다 (T082·T146·T155 변경) (server/src/main/java/com/learnrun/stage/FoundationTransitions.java, server/src/main/java/com/learnrun/stage/FoundationPayloadValidator.java) (S15P31E104-463)
- [x] T240 [P] run 시작 조건과 측정 결과에 `stageRuleVersion`(시작·측정 당시 004 스테이지 규칙 버전)을 더한다: 도메인 `RunStartSnapshot`·`MeasurementResult`, DTO·매퍼, Room 컬럼(T218의 `MIGRATION_23_24`에 같이 넣는다), 서버 record·Flyway(T226에 같이 넣는다). 1.6.0 앱이 만든 run·측정은 필수, 이전 행은 null. 011 성장 그래프가 새 거리 고정 기록과 이전 달리는 거리 기록을 이 값으로 가른다(data-model 6·9절, openapi 1.6.0) (T021·T216·T218·T226 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/run/RunStartSnapshot.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/, server/src/main/java/com/learnrun/run/, server/src/main/resources/db/migration/) (S15P31E104-463)
- [x] T241 `StageRepository.selectLadder`에 `journeyGoal: Goal?`와 `longestContinuous: ContinuousSegment?`를 더해 004 `createInitialLadder`로 넘긴다. `journeyGoal`은 003 측정 결과 화면에서 고른 첫 여정 중간 목표이고 null이면 004 기본값이다. `longestContinuous`는 003이 측정 run에서 다시 계산한 가장 긴 연속 구간으로 처음 달려요 측정이면 필수다. 범위 검사는 004가 한다. `Journey.finalGoal`은 null이 아니다(data-model 4-1절). T221 테스트에 고른 목표가 저장되는 경우를 더한다 (contracts/android-interfaces.md) (T051·T222 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/repository/StageRepository.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/repository/StageRepositoryImpl.kt, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/fake/FakeStageRuleEngine.kt) (S15P31E104-463)
- [x] T235 T226 migration의 `journeys`에 사용자 FK(`ON DELETE CASCADE`)와 `kind`·`axis`·`end_reason` CHECK(EXTEND=DURATION, REDUCE=DISTANCE)를 두고, 제약을 어기는 insert가 막히는지 통합 테스트로 확인한다 (data-model 4-1절) (server/src/main/resources/db/migration/, server/src/test/java/com/learnrun/stage/FoundationSyncIntegrationTest.java) (S15P31E104-463)

**Checkpoint**: 002~014는 `core/domain` 1.1.0 모델·port, `core/fixtures` 샘플, `fakeDebug` variant, `PhraseRegistry`·`checkCoachPhrases`, 서버 `foundation:sync`·`GET /consent-documents`·도메인 이벤트로 자기 기능을 개발할 수 있다(SC-005).

---

## Phase 3: User Story 1 - 계정을 만들고 어디서든 내 기록을 이어 본다 (Priority: P1) 🎯 MVP (S15P31E104-85)

**Goal**: Google 계정으로 가입·로그인·로그아웃·탈퇴를 하고, 재설치 뒤 같은 계정으로 닉네임·목표·스테이지·기록을 그대로 본다.

**Independent Test**: quickstart US1 1-1~1-8. 가입 → 로그아웃·재로그인 → 재설치 후 로그인 → 탈퇴까지 돌려 같은 닉네임과 저장 데이터가 보이면 통과.

### Tests for User Story 1

- [x] T083 [P] [US1] 인증 endpoint 계약 테스트를 쓴다: `POST /auth/challenges`, `/auth/google`(응답 `accountHint` 포함), `/auth/refresh`, `/auth/logout`, `/me/deletion-challenges`, `DELETE /me`, `GET·PATCH /me/profile`(`defaultPhonePosition` null 허용) (server/src/test/kotlin/com/learnrun/auth/AuthContractTest.kt)
- [x] T084 [P] [US1] 가입 통합 테스트를 쓴다: 만 14세 미만 422·`users`/`consent_records` 행 없음, 생년월일 원문이 DB·로그에 없음, User·Profile·AI_FEEDBACK 동의가 한 트랜잭션, 같은 Google subject는 새로 만들지 않고 로그인, AI 동의 없으면 계정 미생성(SC-009), 같은 계정의 `accountHint`는 로그인마다 같음 (server/src/test/kotlin/com/learnrun/auth/SignupIntegrationTest.kt)
- [x] T085 [P] [US1] 세션·삭제 통합 테스트를 쓴다: refresh 회전, 재사용 시 family 전체 폐기, 로그아웃 뒤 refresh 401, 삭제 요청 즉시 DELETION_PENDING·session 폐기·`purgeAt=요청+30일`, 대기 중 로그인·재가입 거절, 삭제 커밋 뒤 `AccountDeletionRequested` 한 번 발행 (server/src/test/kotlin/com/learnrun/auth/SessionAndDeletionIntegrationTest.kt)
- [x] T086 [P] [US1] `AuthRepositoryImpl` 테스트를 쓴다: 로그아웃 `UPLOAD_FIRST`/`KEEP_LOCAL`, 보관한 DB·outbox는 같은 계정 재로그인에서만 열림, 삭제 확정 시 로컬 기록·outbox 제거와 작업 취소, 로그인 응답 `accountHint` 보관, 초기 복원으로 저장한 완료 run마다 `RunCompleted(origin=SYNC_RESTORE)` 한 번 (android/core/data/src/test/kotlin/com/learnrun/core/data/auth/AuthRepositoryImplTest.kt)
- [x] T087 [P] [US1] 가입 화면 Compose UI 테스트를 쓴다: 닉네임 2~12자 검증, 네트워크 없을 때 이유와 재시도, 닉네임·동의 단계에서 종료 후 재실행하면 닉네임부터 다시 시작, 필수 동의 거절 시 "다시 동의"·"가입 취소" (android/feature/foundation/src/androidTest/kotlin/com/learnrun/feature/foundation/signup/SignupFlowTest.kt)

### Implementation for User Story 1

- [x] T088 [US1] Google ID token 검증기(서명·issuer·audience·expiry·challenge nonce)와 challenge 발급·만료 저장소를 만든다 (server/src/main/kotlin/com/learnrun/auth/GoogleIdTokenVerifier.kt, server/src/main/kotlin/com/learnrun/auth/AuthChallengeService.kt)
- [x] T089 [US1] 가입·로그인 서비스를 만든다: 닉네임 NFC 정규화, 만 나이를 Asia/Seoul 서버 날짜로 계산하고 생년월일 원문은 버림, `ageVerifiedAt`·`ageVerifiedOn` 저장, User·Profile·AI_FEEDBACK 동의를 원자적으로 생성, 계정 생성 때 `accountHint` 원천 무작위 값 저장 (server/src/main/kotlin/com/learnrun/auth/SignupService.kt, server/src/main/kotlin/com/learnrun/auth/AgePolicy.kt)
- [x] T090 [US1] access 15분·refresh 30일 발급, 매번 회전, refresh 해시 저장, 재사용 감지 시 family 폐기, 로그아웃을 만들고 `AuthController`에 연결한다. 로그인 응답에 `accountHint`(SHA-256 앞 16자)를 넣는다 (server/src/main/kotlin/com/learnrun/auth/SessionService.kt, server/src/main/kotlin/com/learnrun/auth/AuthController.kt)
- [x] T091 [US1] 탈퇴를 만든다: 일회성 confirmation token, 즉시 DELETION_PENDING·session 폐기, 커밋 뒤 `AccountDeletionRequested` 발행, 30일 뒤 개인 데이터 삭제 job, 대기 중 같은 subject 재가입 차단 (server/src/main/kotlin/com/learnrun/profile/AccountDeletionService.kt, server/src/main/kotlin/com/learnrun/profile/AccountPurgeJob.kt)
- [x] T092 [US1] `GET·PATCH /me/profile`을 만든다: 필드 생략은 유지, 명시적 null은 삭제, 즉시 적용 필드는 서버 수신 순서 last-write, 축·목표·빈도는 예약으로만 변경, 1.1.0 `defaultPhonePosition` null 허용 (server/src/main/kotlin/com/learnrun/profile/ProfileController.kt, server/src/main/kotlin/com/learnrun/profile/ProfileService.kt)
- [x] T093 [P] [US1] Credential Manager로 Google ID token을 받는 플랫폼 adapter를 만든다 (android/core/data/src/main/kotlin/com/learnrun/core/data/auth/GoogleCredentialAdapter.kt)
- [x] T094 [US1] `AuthRepositoryImpl`을 만든다: signIn(가입 입력 포함, `accountHint` 보관), 계정별 DB 전환, 로그아웃 정책, 삭제 요청·확정 (android/core/data/src/main/kotlin/com/learnrun/core/data/auth/AuthRepositoryImpl.kt)
- [x] T095 [US1] 로그인 뒤 서버 상태를 Room으로 받는 초기 복원을 만든다(`GET /me/profile`, `/me/foundation`, `/me/runs` 페이지 끝까지, cursor 저장). 완료된 run을 처음 저장하면 `RunCompleted(origin=SYNC_RESTORE)`를 낸다 (android/core/data/src/main/kotlin/com/learnrun/core/data/sync/InitialRestore.kt)
- [x] T096 [US1] 로그인·닉네임·생년월일 입력 화면과 ViewModel을 만든다. 가입 중간 상태는 저장하지 않는다 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/signup/)
- [x] T097 [US1] 가입 동의 단계를 만든다: `GET /consent-documents`의 현재 문구로 AI 피드백 외부 전송(필수)·학습 활용(선택)을 따로 받고 보내는 것/보내지 않는 것(위치 좌표·이름·연락처) 설명, 필수 거절 시 "다시 동의"·"가입 취소", 완료하면 002 온보딩 첫 화면 route로 이동 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/signup/SignupConsentStep.kt)
- [x] T098 [US1] 설정 계정 그룹을 만든다: 닉네임 변경, 로그아웃(미반영 기록이 있으면 "아직 올라가지 않은 기록이 있어요"와 선택지), 탈퇴 두 번 확인 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/account/)
- [x] T147 인증·가입·세션·탈퇴·프로필 서버 코드와 테스트를 Java로 옮긴다. API·오류 코드·DB 그대로 (T083~T085·T088~T092 변경) (server/src/main/java/com/learnrun/auth/, server/src/main/java/com/learnrun/profile/, server/src/test/java/com/learnrun/auth/) (S15P31E104-105)
- [x] T156 `PATCH /me/profile`이 저장 전에 002 목표 범위 검사를 부르게 한다. 축·목표·목표 거리를 바꿀 때만 검사하고 위반은 422 `details.code`·`details.field`다(002 T093) (T092 변경) (server/src/main/java/com/learnrun/profile/ProfileService.java) (S15P31E104-164)
- [x] T195 [US1] 닉네임 단계에서 입력 카드 아래 여정 안내 카드("{닉네임}님의 여정은 도시에서 시작해요")를 뺀다. 닉네임은 디오라마 팻말로만 보여 준다 (T096 변경) (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/signup/SignupScreen.kt) (S15P31E104-361)
- [x] T196 [US1] 로그인 단계를 지형 카드 10장이 넘어가며 카드마다 지형 복장 러너가 달리는 화면으로 바꾼다 (T096 변경) (android/feature/foundation/.../signup/) (S15P31E104-367)
- [x] T209 [US1] 프로필에 키(`heightCm`, 100~250cm·0.1cm)와 성별(`sex`, MALE·FEMALE·UNSPECIFIED)을 선택 필드로 더한다. 앱 모델·Room 18·DTO, 서버 `ProfileService`·Flyway, openapi `ProfileFields`, data-model을 함께 고친다(FR-005a) (T089·T096 변경) (android/core/, server/src/main/java/com/learnrun/profile/, specs/001-foundation/contracts/openapi.yaml) (S15P31E104-361)
- [x] T210 [US1] 생년월일 단계에 체중·키·성별 선택 입력을 붙이고, 가입을 마치면 체중은 011 체중 기록(ONBOARDING)으로, 키·성별은 프로필로 저장한다. 동의 화면 "보내지 않는 것"에 키·체중·성별을 더한다(FR-005a) (T096·T097 변경) (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/signup/, android/app/src/main/kotlin/com/learnrun/app/foundation/FoundationDestinations.kt) (S15P31E104-361)
- [x] T249 [US1] 로그인 배경을 지형 넘기기에서 러너 무리 영상으로 바꾼다. 무리가 화면 가운데를 크게 가로지르고, 홀수 번째 재생은 왼쪽에서 오른쪽으로, 짝수 번째는 좌우를 뒤집어 오른쪽에서 왼쪽으로 달린다. 쓰지 않는 지형 넘기기 컴포넌트는 지운다 (T196 변경) (android/core/designsystem/.../component/diorama/, android/feature/foundation/.../signup/) (S15P31E104-535)
- [x] T250 [US1] 로그인 러너 무리 재생 부하를 줄인다. 화면에 보이는 가운데 부분만 남겨 그림 크기를 절반으로 줄이고, 프레임 수를 원본과 같은 24fps로 올리고, 화면에 보이지 않을 때는 재생을 멈춘다 (T249 변경) (android/core/designsystem/.../component/diorama/RunnerCrowd.kt) (S15P31E104-538)

**Checkpoint**: `fakeDebug`로 가입·로그아웃·삭제가 되고, `serverDebug`로 quickstart 1-1·1-2·1-4~1-8이 통과한다. 1-3(재설치 복원)은 US4 서버 동기화 endpoint까지 끝나야 최종 확인된다.

---

## Phase 4: User Story 2 - 왜 권한이 필요한지 알고 허용한다 (Priority: P1) (S15P31E104-86)

**Goal**: 권한 설명 → 위치(사용 중) → 위치(항상) → 동작·피트니스 → 알림 순서로 요청하고, 결과를 권한 상태로 유지해 다른 spec이 읽게 한다.

**Independent Test**: quickstart US2 2-1~2-6, 2-8을 API 28·33·34+ 에뮬레이터에서 돌려 각 단계 뒤 `permission_states`와 `PermissionStateProvider.observe()` 값이 맞으면 통과.

### Tests for User Story 2

- [x] T099 [P] [US2] 권한 흐름 단위 테스트를 쓴다: action 순서, `canRequest=false`면 `OpenAppSettings`, 비적용 권한(API 28 동작, API 32 이하 알림) 건너뜀, 위치 NONE이면 시작만 막음 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/permission/PermissionFlowTest.kt)
- [x] T100 [P] [US2] Robolectric으로 OS 상태 매핑 테스트를 쓴다: API 28·33·34에서 `activityApplicable`·`notificationApplicable`, 설정 복귀 시 재조회, 실행 중 위치 회수 이벤트 (android/core/data/src/test/kotlin/com/learnrun/core/data/permission/AndroidPermissionStateProviderTest.kt)
- [x] T101 [P] [US2] 권한 화면 Compose UI 테스트를 쓴다: 세 권한 쓰임새 문구, 위치 거절 안내("위치가 없으면 러닝을 기록할 수 없어요")·재요청·OS 설정 버튼·다음 단계 진행, 알림 거절 뒤 배터리 안내로 이동 (android/feature/foundation/src/androidTest/kotlin/com/learnrun/feature/foundation/permission/PermissionFlowScreenTest.kt)

### Implementation for User Story 2

- [x] T102 [US2] 권한 다음 행동을 정하는 순수 규칙을 만든다(`RequestForegroundLocation`, `ExplainBackgroundLocation`, `OpenAppSettings`, `RequestActivity`, `RequestNotification`, `ShowBatteryGuide`) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/permission/PermissionFlow.kt)
- [x] T103 [US2] `AndroidPermissionStateProvider`를 만든다: OS 버전별 요청 방식, `permission_states` 저장, 앱 복귀·설정 복귀·러닝 출발 때 refresh, 위치 회수를 Flow 이벤트로 전달 (android/core/data/src/main/kotlin/com/learnrun/core/data/permission/AndroidPermissionStateProvider.kt)
- [x] T104 [US2] 권한 설명 화면과 단계별 요청·거절 안내 UI를 만들고 Activity result 실행을 UI adapter로 둔다 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/permission/)
- [x] T105 [US2] 설정 "권한·기록 안정성" 그룹에 권한 상태 행을 넣는다: 알림 거절 시 러닝 알림을 받을 수 없다는 표시, 위치·동작 상태와 OS 설정 링크 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/permission/PermissionSettingsSection.kt)
- [x] T211 [US2] 첫 실행 틀에 CTA를 내용 끝에 두고 같이 스크롤하는 `bottomBarInScroll`을 더하고 온보딩 질문 틀이 켠다 (T104 변경) (android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/diorama/FirstRunScaffold.kt, OnboardingFrame.kt) (S15P31E104-362)
- [x] T212 [US2] 권한 설명 화면의 CTA를 내용 끝에 두고, "계속을 누르면 휴대폰이 하나씩 물어봐요" 설명, 위치 카드의 "앱 사용 중 > 항상 허용" 칩, 머리의 "출발 준비 n / 2" 알약을 뺀다. 배터리 안내도 같은 머리를 써서 알약이 함께 빠진다. 위치 두 단계 요청(FR-007)은 그대로다 (T104 변경) (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/permission/PermissionFlowScreen.kt, android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/battery/BatteryGuideScreen.kt) (S15P31E104-362)

**Checkpoint**: 005·006·012가 `PermissionStateProvider.observe()`로 권한 상태를 읽을 수 있다.

---

## Phase 5: User Story 4 - 모든 기능에서 같은 사용자 데이터를 쓴다 (Priority: P1) (S15P31E104-87)

**Goal**: 오프라인에서 저장한 기록이 연결 뒤 자동으로 서버에 반영되고, 여러 기기의 기록을 잃지 않고 합치며, 시작 조건과 확정 결과를 바꾸지 않는다.

**Independent Test**: quickstart US4 4-1~4-7. `MAINTENANCE` 샘플을 저장해 004·009·011 테스트가 같은 값을 읽고, `OFFLINE_PENDING`이 연결 뒤 5분 안에 SYNCED가 되며 유실이 0이면 통과.

### Tests for User Story 4

- [x] T106 [P] [US4] run 동기화 endpoint 계약 테스트를 쓴다: `POST /me/runs:sync`, `GET /me/runs`(opaque cursor, 최대 100), Key Entities에 없는 필드는 400(`additionalProperties`), `contractVersion` 1.0.0·1.1.0 payload 모두 수용 (server/src/test/kotlin/com/learnrun/run/RunSyncContractTest.kt)
- [x] T107 [P] [US4] run 동기화 통합 테스트를 쓴다: 같은 runId는 갱신, 다른 id는 시작 시각이 같아도 보존, 같은 mutationId 재전송은 원래 ack·다른 body는 409, 오래된 영역 revision 409, 시작 snapshot 수정 409, 확정 판정 덮어쓰기 거절, 종료된 run의 tracking 변경은 보충 묶음(`gapSplits`+`gapSource`, `fatigueSignals`+`fatigueEvaluation`) 안에서 묶음별 한 번만 수용·두 번째와 묶음 밖 필드 변경은 409, 다른 계정 FK 거절, 항목 커밋 뒤 `RunAreaApplied` 한 번 발행·DUPLICATE는 미발행 (server/src/test/kotlin/com/learnrun/run/RunSyncIntegrationTest.kt)
- [x] T108 [P] [US4] 1.1.0 run payload 검증 테스트를 쓴다: `segments` 시각 역전·겹침 400, 종료된 run의 열린 구간 400, `completed` 확정 뒤 변경 거절, `splitPaceCv` 범위, `trackingEndReason`·`excludedReason` 코드 목록, 1.0.0 `painArea`만 있는 체크인 수용 (server/src/test/kotlin/com/learnrun/run/RunPayloadValidatorTest.kt)
- [x] T109 [P] [US4] Android 충돌 병합·복원 일치 테스트를 쓴다: CONFLICT 원문 보존 후 최신 서버 값과 병합(확정 값 유지), 서버 응답과 Room 값의 필드 단위 비교(SC-002), `TIMEZONE_CHANGED`·`WEEK_BOUNDARY`·`LADDER_REPLACED` 재열람 시 재계산 없음, 다른 기기에서 완료된 run을 처음 받으면 `RunCompleted(origin=SYNC_RESTORE)` 한 번 (android/core/data/src/test/kotlin/com/learnrun/core/data/sync/ConflictMergeAndRestoreTest.kt)
- [x] T110 [P] [US4] 샘플 공유 검증 테스트를 쓴다: `MAINTENANCE` seed=42를 두 번 만들어 같은 값, 004·009·011이 읽을 거리·시간·평균 페이스·케이던스·통과 여부가 한 값으로 나옴, 축 `DISTANCE`·빈도 3이 스테이지 화면과 설정에서 같은 `ProfileRepository.observe()` 값 (android/core/fixtures/src/test/kotlin/com/learnrun/core/fixtures/SharedSampleConsistencyTest.kt)

### Implementation for User Story 4

- [x] T111 [US4] run JPA entity와 JSONB 영역 검증을 만든다(OpenAPI 스키마와 같은 규칙, NaN·시각 역전·seq 중복 거절) (server/src/main/kotlin/com/learnrun/run/RunEntity.kt, server/src/main/kotlin/com/learnrun/run/RunPayloadValidator.kt)
- [x] T112 [US4] `RunPayloadValidator`에 1.1.0 규칙을 더한다: `segments`, `completed`·`goalCompletedAt` 불변, `intervalSummary`·`fatigueEvaluation`·`improvement`·`elevationProfile` 형식, deprecated 필드 읽기와 `runs.completed`·`ended_at` 열 채우기 (server/src/main/kotlin/com/learnrun/run/RunPayloadValidator.kt, server/src/main/kotlin/com/learnrun/run/RunEntity.kt)
- [x] T113 [US4] `POST /me/runs:sync`를 만든다: 항목별 트랜잭션, `start`는 최초 생성만, `tracking`·`report`·`judgement` 영역별 revision 검사와 작성자 권한, 미확정 보충만 허용, `endedAt`이 있는 run의 tracking 변경은 바뀐 필드가 보충 묶음(009 `gapSplits`+`gapSource`, 008 `fatigueSignals`+`fatigueEvaluation`) 하나 안에 있고 그 묶음을 아직 보충하지 않았을 때만 받고 묶음별 적용 여부를 남김, 항목 커밋 뒤 `RunAreaApplied` 발행 (server/src/main/kotlin/com/learnrun/run/RunSyncService.kt, server/src/main/kotlin/com/learnrun/run/RunController.kt)
- [x] T114 [US4] `GET /me/runs` 계정 범위 cursor 페이지 조회를 만든다 (server/src/main/kotlin/com/learnrun/run/RunQueryService.kt)
- [x] T115 [US4] Android에서 서버 변경분을 cursor로 받아 Room에 반영하고 CONFLICT를 병합하는 `ChangePuller`·`ConflictMerger`를 만들어 `SyncCoordinatorImpl`에 연결한다. 완료된 run을 처음 저장하면 `RunCompleted(origin=SYNC_RESTORE)`를 낸다 (android/core/data/src/main/kotlin/com/learnrun/core/data/sync/ChangePuller.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/sync/ConflictMerger.kt)
- [x] T116 [US4] 동기화 대기·지연 상태를 사용자에게 보여 주는 공통 표시(대기 건수, Doze 등으로 늦어짐)를 만든다 (android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/SyncStatusBanner.kt)
- [x] T148 run 동기화 서버 코드(`RunSyncService`·`RunQueryService`·payload 검증·entity)와 테스트를 Java로 옮긴다. 계정 잠금·동시성 동작 그대로 (T106~T108·T111~T114 변경) (server/src/main/java/com/learnrun/run/, server/src/test/java/com/learnrun/run/) (S15P31E104-106)
- [x] T179 [US4] 서버가 24시간 넘게 종료되지 않은 run을 만료로 표시한다(009 T090 결정). 매시간 배치가 `expired_at`·revision·change_log를 쓰고 `RunView`에 `expiredAt`을 더한다. 행은 지우지 않고, 만료 뒤 종료 tracking이 오면 받아서 만료를 푼다 (T113·T114 변경) (server/src/main/java/com/learnrun/run/) (S15P31E104-264)
- [x] T180 [US4] Android 복원·변경분 수신에서 만료된 미종료 run은 이 기기에 보낼 outbox 행이 없을 때 로컬에서 지운다. 보낼 행이 있으면 두고 전송 뒤 서버가 만료를 푼다 (T095·T115 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/sync/) (S15P31E104-264)
- [ ] T242 [US4] run 동기화 1.7.0 왕복 테스트를 먼저 쓴다: `fixedTimeDistanceMeasurement.gapDistanceMeters`·`paceCollapsed` 저장 후 `GET /me/runs` 반환, Room·DTO 왕복에서 값과 null 유지, 필드가 없는 이전 payload·migration 전 행은 null, GAP 거리 0 허용·음수 거절, `passed=null`이면 `paceCollapsed=null`, `paceCollapsed=true`·`passed=true`는 422, 확정 뒤 두 필드 변경은 409 `REPORT_FINALIZED` (server/src/test/java/com/learnrun/run/RunSyncContractTest.java, server/src/test/java/com/learnrun/run/RunSyncIntegrationTest.java, server/src/test/java/com/learnrun/run/RunPayloadValidatorTest.java, android/core/domain/src/test/kotlin/com/learnrun/core/domain/model/run/RunRecordValidationTest.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/db/, android/core/data/src/test/kotlin/com/learnrun/core/data/network/DtoSerializationTest.kt) (T228 변경) (S15P31E104-502) (2026-11-16 취소, S15P31E104-622)
- [ ] T243 [US4] T242 뒤 도메인 `FixedTimeDistanceMeasurement.gapDistanceMeters: Meters?`·`Report.paceCollapsed: Boolean?`를 기본 null로 더한다. GAP 거리 0 이상, 미판정(`passed=null`)이면 처짐 여부 null, 처짐 true면 `passed=false`를 검증한다. 계산·판정 규칙은 009가 맡는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/run/Report.kt) (T216 변경) (S15P31E104-502) (2026-11-16 취소, S15P31E104-622)
- [ ] T244 [US4] T243 뒤 Room 엔티티에 `run_fixed_time_distance_measurements.gap_distance_meters`·`runs.pace_collapsed` nullable 열을 더하고 새 migration·DB version·schema export를 반영한다. 기존 행은 null로 두고 다시 계산하지 않으며 기존 migration은 고치지 않는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/db/entity/run/RunSupplementEntities.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/db/entity/run/RunEntity.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/db/LearnRunDatabase.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/db/LearnRunMigrations.kt, android/core/data/schemas/) (T218 변경) (S15P31E104-502) (2026-11-16 취소, S15P31E104-622)
- [ ] T245 [US4] T244 뒤 DTO·도메인·Room 매퍼에 두 필드를 연결한다. 이전 payload의 생략·명시적 null은 null로 읽고 값이 있는 경우도 동기화·복원 왕복에서 그대로 보존한다. run `contractVersion`은 기존 1.1.0을 유지한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/network/dto/RunDtos.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/db/mapper/RunEntityMapper.kt) (T220 변경) (S15P31E104-502) (2026-11-16 취소, S15P31E104-622)
- [ ] T246 [US4] T245 뒤 서버 `FixedTimeDistanceMeasurement`·`Report` record와 저장·조회에 두 필드를 연결하고 공통 계약 1.7.0 검증을 반영한다. 새 Flyway migration으로 `run_fixed_time_distance_measurements.gap_distance_meters` nullable 열·0 이상 제약을 더하며 기존 행은 null로 둔다. report는 `runs.report` JSONB의 `paceCollapsed`로 저장한다. `RunPayloadValidator`에 GAP 거리·null·처짐 true이면 passed false 검증을 넣고 위반은 422로 반환한다. OpenAPI 1.7.0 선택 필드와 구현이 맞는지 확인하고 T242를 통과시킨다. 여정별 GAP 판정 규칙 변경은 009에서 한다 (server/src/main/java/com/learnrun/run/FixedTimeDistanceMeasurement.java, server/src/main/java/com/learnrun/run/Report.java, server/src/main/java/com/learnrun/run/RunEntity.java, server/src/main/java/com/learnrun/run/RunSyncService.java, server/src/main/java/com/learnrun/run/RunPayloadValidator.java, server/src/main/resources/db/migration/, specs/001-foundation/contracts/openapi.yaml) (T229·T226 변경) (S15P31E104-502) (2026-11-16 취소, S15P31E104-622)
- [x] T228 [P] [US4] run 동기화 1.6.0 테스트를 쓴다: start의 `journeyId`·`journeyKind`, tracking `maxContinuousDistanceMeters`, report `fixedTimeDistanceMeasurement`·`recommendation.levelGuidance`를 받아 저장하고 `GET /me/runs`로 돌려줌, 고정 시간 안 거리는 `run_fixed_time_distance_measurements`에 한 행, 새 run start의 StageAxis `RECORD`는 422 `INVALID_TRANSITION`, journey가 있는 run의 kind·axis 조합 위반(EXTEND+DISTANCE 등)과 DISTANCE 목표 거리 누락 거절, 1.6.0 필드가 없는 이전 run 수용, 확정 뒤 고정 시간 안 거리 변경은 409 `REPORT_FINALIZED`(FR-025) (server/src/test/java/com/learnrun/run/RunSyncContractTest.java, server/src/test/java/com/learnrun/run/RunSyncIntegrationTest.java, server/src/test/java/com/learnrun/run/RunPayloadValidatorTest.java) (S15P31E104-464)
- [x] T229 [US4] run 동기화 서버를 1.6.0에 맞춘다: `RunStart`·`Tracking`·`Report`·`Recommendation` record에 새 필드, `RunPayloadValidator`의 축·여정 조합 검사와 새 run `RECORD` 거절, `RunSyncService`가 report 영역과 같은 트랜잭션에 `run_fixed_time_distance_measurements`를 쓰고 `RunView`가 돌려준다 (T111~T114·T148 변경) (server/src/main/java/com/learnrun/run/) (S15P31E104-464)
- [x] T236 [P] [US4] `RunPayloadValidator` 1.6.0 보고서 조건 테스트를 쓴다: stage run의 `ladderId`가 이 계정 여정의 사다리면 `journeyId`·`journeyKind`가 그 여정과 같아야 함(여정에 속하지 않은 이전 사다리 run은 journey 없이 받음), `targetDistanceMeasurement`는 `DISTANCE` run(이전 `RECORD` 포함)에서 받음(지금은 `RECORD`만 받아 줄이기 여정 결과가 거절됨), `fixedTimeDistanceMeasurement`는 `EXTEND` run이고 `fixedDurationMs`가 시작 목표 `durationMs`와 같을 때만, `maxContinuousDistanceMeters`는 `HOLD`·`DISTANCE` run에만 거리 이하로 받음. `passed=true`인 EXTEND run의 `REPORT_INCONSISTENT`는 009 `ReportConsistencyValidator` 몫이라 여기서 보지 않는다 (FR-025, data-model 6·8·8-1절) (server/src/test/java/com/learnrun/run/RunPayloadValidatorTest.java) (S15P31E104-464)
- [x] T237 [US4] `RunPayloadValidator`에 T236 조건을 넣는다 (T112·T148 변경) (server/src/main/java/com/learnrun/run/RunPayloadValidator.java) (S15P31E104-464)
- [x] T238 [P] [US4] 앱 업데이트 전에 outbox에 쌓인 1.6.0 전 변경(새 run start의 스테이지 축 `RECORD`, `EASIER`·`KEEP` 예약)이 422 `INVALID_TRANSITION`으로 거절되면 기존 REJECTED 처리대로 그 행을 다시 보내지 않고 동기화가 다음 행으로 넘어가는지 테스트한다. 서버·앱을 같이 배포하므로 변환하거나 다시 보내는 경로는 두지 않는다 (data-model 10절) (android/core/data/src/test/kotlin/com/learnrun/core/data/sync/) (S15P31E104-464)

**Checkpoint**: quickstart 1-3(재설치 복원)과 4-1~4-7이 `serverDebug`에서 통과한다.

---

## Phase 6: User Story 5 - 가입할 때 건강 정보가 어디에 쓰이는지 알고 동의한다 (Priority: P1) (S15P31E104-88)

**Goal**: 동의 항목별로 문구 버전·동의·철회 시각을 남기고, 철회·재동의·문구 변경을 처리하며, 서버가 동의 이력으로 외부 전송 허용 여부를 최종 판단한다.

**Independent Test**: quickstart US5 5-1~5-7. 철회 뒤 시작한 run에서 철회한 용도로 전송이 허용된 사례 0건(SC-007)이면 통과. 실제 외부 전송 차단과 `FeedbackInput` 금지 필드 검사는 010이 이 판단을 써서 검증한다.

### Tests for User Story 5

- [x] T117 [P] [US5] 동의 endpoint 계약 테스트를 쓴다: `GET·POST /me/consents`, `POST /me/consents/{consentId}/withdraw` (server/src/test/kotlin/com/learnrun/consent/ConsentContractTest.kt)
- [x] T118 [P] [US5] 동의 이력 통합 테스트를 쓴다: 같은 종류·버전 활성 행 최대 1개, 재동의는 새 id, 새 문구 발효 시 `RECONSENT_REQUIRED`, offline 철회의 `withdrawalObservedAt`와 효력 시각 구분, 철회 커밋 뒤 `ConsentWithdrawn` 한 번 발행 (server/src/test/kotlin/com/learnrun/consent/ConsentHistoryIntegrationTest.kt)
- [x] T119 [P] [US5] 동의 집행 판단 테스트를 쓴다: `CONSENT_WITHDRAWN`·`RECONSENTED` fixture에서 철회 뒤 시작한 run은 `aiConsentId=null`이고 `ConsentPolicyService`가 전송을 허용하지 않음, 시작 때 미동의 run은 나중에 동의해도 불허, 철회 뒤에는 이전 run도 미발송 요청 불허, 이미 만든 피드백 기록은 유지 (server/src/test/kotlin/com/learnrun/consent/ConsentEnforcementTest.kt)
- [x] T120 [P] [US5] Android 동의 테스트를 쓴다: offline 철회 즉시 로컬 차단·동기화 대기 표시, 동의 outbox가 run보다 먼저 전송, 과거 run의 동의 참조 불변 (android/core/data/src/test/kotlin/com/learnrun/core/data/repository/ConsentRepositoryImplTest.kt)
- [x] T121 [P] [US5] 설정 동의 화면과 재동의 안내 Compose UI 테스트를 쓴다(철회·재동의, 문구 변경 뒤 앱 실행 시 재동의 화면, 거절해도 앱 사용 가능) (android/feature/foundation/src/androidTest/kotlin/com/learnrun/feature/foundation/consent/ConsentSettingsTest.kt)

### Implementation for User Story 5

- [x] T122 [US5] 동의 기록·철회 API와 효력·전송 허용 계산 `ConsentPolicyService`를 만들고 철회 커밋 뒤 `ConsentWithdrawn`을 발행한다 (server/src/main/kotlin/com/learnrun/consent/ConsentController.kt, server/src/main/kotlin/com/learnrun/consent/ConsentPolicyService.kt)
- [x] T123 [US5] run 시작 snapshot의 동의 참조를 서버 이력으로 다시 확인하는 검증을 `RunSyncService`의 start 처리에 넣는다 (server/src/main/kotlin/com/learnrun/consent/RunConsentVerifier.kt)
- [x] T124 [US5] `ConsentRepositoryImpl`에 record·withdraw·버전 변경 감지·`observeEffective`를 더하고 `RunRepository.start`가 `snapshotAtStart()`의 동의 id를 복사하게 한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/repository/ConsentRepositoryImpl.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/repository/RunRepositoryImpl.kt)
- [x] T125 [US5] 설정 "개인정보·동의" 그룹(항목별 철회·재동의, 동기화 대기 표시)과 앱 실행 시 재동의 화면을 만든다 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/consent/)
- [x] T149 동의 서버 코드(`ConsentService`·`ConsentPolicyService`·`RunConsentVerifier`)와 테스트를 Java로 옮긴다 (T117~T119·T122·T123 변경) (server/src/main/java/com/learnrun/consent/, server/src/test/java/com/learnrun/consent/) (S15P31E104-107)

**Checkpoint**: 010·011이 `ConsentRepository.observeEffective()`, run의 동의 참조, 서버 `ConsentPolicyService`·`ConsentWithdrawn`으로 전송·저장 여부를 정할 수 있다.

---

## Phase 7: User Story 3 - 배터리 절전 때문에 기록이 끊기지 않게 한다 (Priority: P2) (S15P31E104-89)

**Goal**: 배터리 최적화 제외와 제조사별 절전 예외 설정을 안내하고, 건너뛰어도 설정에서 다시 볼 수 있게 한다.

**Independent Test**: quickstart 2-7. 제조사에 맞는 절차가 보이고 "나중에"로 건너뛴 뒤 설정 "기록이 끊겨요"에서 다시 열리면 통과.

- [x] T126 [P] [US3] 배터리 안내 Compose UI 테스트를 쓴다: 일반 안내·설정 링크, 삼성 기기면 삼성 절전 예외 절차 추가, "나중에" 뒤 설정에서 재진입, `batteryGuideSeen` 저장 (android/feature/foundation/src/androidTest/kotlin/com/learnrun/feature/foundation/battery/BatteryGuideTest.kt)
- [x] T127 [US3] 배터리 안내 화면을 만든다: 제조사 판별, 배터리 최적화 설정 화면 링크만 사용(직접 제외 요청 intent는 쓰지 않음), 건너뛰기, 권한 흐름 다음 단계로 연결 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/battery/BatteryGuideScreen.kt)
- [x] T128 [US3] 설정 "권한·기록 안정성" 그룹에 "기록이 끊겨요" 항목을 넣어 배터리 안내로 연결한다 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/permission/PermissionSettingsSection.kt)

**Checkpoint**: 온보딩 뒤 권한 설명 → 배터리 안내 → 005 시작 화면 순서(FR-006)가 이어진다.

---

## Phase 8: User Story 6 - 어디서든 같은 코치가 말을 건다 (Priority: P3) (S15P31E104-90)

**Goal**: Foundational에서 만든 `CoachPhraseRuleChecker`·`PhraseRegistry`·`checkCoachPhrases`에 더해, 서버도 같은 규칙 파일을 읽고 안전 문구 규칙이 실제 기록에서 지켜지는지 확인한다.

**Independent Test**: quickstart US6 6-1~6-3. `./gradlew checkCoachPhrases`가 위반 0건(SC-008)이고 `HIGH_HEART_RATE` voice log가 `멈추고 쉬어요`만 쓰며, 서버 규칙 version·hash가 phone과 같으면 통과.

- [x] T129 [P] [US6] `HIGH_HEART_RATE` fixture의 voice log가 안전 문구만 쓰고 질환명·원인 단정이 없는지 검사하는 테스트를 쓴다 (android/core/fixtures/src/test/kotlin/com/learnrun/core/fixtures/CoachSafetyPhraseTest.kt)
- [x] T130 [P] [US6] 서버 코치 규칙 로더 테스트를 쓴다: resource의 version·hash가 `shared/coach/coach-rules.json`과 같고, 파일이 없거나 형식이 틀리면 기동 실패 (server/src/test/kotlin/com/learnrun/shared/coach/CoachRulesTest.kt)
- [x] T131 [US6] 서버가 같은 규칙 파일을 resource로 읽고 version·hash를 노출하는 로더를 만든다(010 AI 출력 검사에서 사용) (server/build.gradle.kts, server/src/main/kotlin/com/learnrun/shared/coach/CoachRules.kt)
- [x] T150 서버 코치 규칙 로더 `CoachRules`와 테스트를 Java로 옮긴다 (T130·T131 변경) (server/src/main/java/com/learnrun/shared/coach/, server/src/test/java/com/learnrun/shared/coach/) (S15P31E104-108)

**Checkpoint**: 006·008·010·012가 `PhraseRegistry`에 문구를 등록하면 CI에서 자동 검사되고, 010은 서버 로더로 같은 규칙을 쓴다.

---

## Phase 9: Polish & Cross-Cutting Concerns (S15P31E104-91)

**목적**: 여러 Story에 걸친 보안·성능 검증과 quickstart 전체 확인.

- [x] T132 [P] 서버 로그·DB에 토큰 평문, 생년월일 원문, 좌표, `accountHint` 원천 값이 남지 않는지 검사하는 테스트를 쓴다 (server/src/test/kotlin/com/learnrun/shared/LogRedactionTest.kt)
- [x] T133 [P] Room migration 테스트 틀을 만들어 schema 1(계약 1.1.0) 이후 변경이 검증되게 한다 (android/core/data/src/androidTest/kotlin/com/learnrun/core/data/db/LearnRunDatabaseMigrationTest.kt)
- [x] T134 SC-006 측정용 instrumentation 테스트를 쓴다: 정상 실행 조건에서 연결 복구 후 5분 안에 SYNCED, 유실 0. Doze·강제 중지 지연은 별도 기록 (android/app/src/androidTestFake/kotlin/com/learnrun/app/sync/OfflineSyncLatencyTest.kt)
- [x] T135 quickstart.md 전체 시나리오(US1~US6)를 `fakeDebug`·`serverDebug`로 돌리고 시나리오별 결과와 어긋난 점을 결과 기록 파일에 남긴다 (specs/001-foundation/verification.md)
- [x] T141 Docker가 있는 환경(EC2 Jenkins 또는 로컬 Docker)에서 Testcontainers 서버 테스트(`FoundationContractTest`·`FoundationSyncIntegrationTest` 17건)를 실제로 돌리고 결과를 기록한다 (T135 변경) (specs/001-foundation/verification.md) (S15P31E104-95)
- [x] T142 에뮬레이터에서 `androidTest`(`SignupFlowTest`, `PermissionFlowScreenTest`, `BatteryGuideTest`, `ConsentSettingsTest`, `LearnRunDatabaseMigrationTest`, `OfflineSyncLatencyTest`)를 실행하고 SC-006 실측과 Doze·강제 중지 지연을 기록한다 (T135 변경) (specs/001-foundation/verification.md) (S15P31E104-95)
- [x] T143 실제 Google OAuth client(Android·Web)와 개발 서버로 `serverDebug` 가입·로그인·재설치 복원(quickstart 1-1~1-8, 4-x)을 확인하고 기록한다 (T135 변경) (specs/001-foundation/verification.md) (S15P31E104-95)
- [x] T183 Google OAuth client를 발급해 연결한다: Web client ID를 `android/gradle.properties`의 `learnrun.googleServerClientId`와 EC2 `server.env`의 `LEARNRUN_GOOGLE_CLIENT_IDS`에 넣고, Android client는 `com.learnrun` + Jenkins·개인 debug 키 SHA-1로 등록한다 (T143 준비) (android/gradle.properties) (S15P31E104-95)
- [x] T184 Android client 등록용 SHA-1을 팀 공용 debug 키 하나로 맞춘다 (T183 변경): `android/keystore/debug.keystore`를 두고 `:app`·`:wear`의 `signingConfigs.debug`가 이 파일을 쓰게 해, 팀원 PC·Jenkins 빌드와 wear 앱이 같은 SHA-1로 서명되게 한다 (android/app/build.gradle.kts, android/wear/build.gradle.kts) (S15P31E104-95)
- [x] T151 로그·DB 민감 정보 검사 테스트(`LogRedactionTest`)를 Java로 옮기고, 서버 Kotlin plugin을 빼고 `server/src/**/*.kt`가 0개인지 확인한다 (T132 변경) (server/src/test/java/com/learnrun/shared/LogRedactionTest.java) (S15P31E104-109)
- [x] T193 debug 빌드에만 network security config를 넣어 `10.0.2.2`·`localhost`·`127.0.0.1` cleartext를 허용한다. 에뮬레이터 `serverDebug`가 로컬 서버(`http://10.0.2.2:8080`)에 붙지 못했다. release·benchmark에는 넣지 않는다 (android/app/src/debug/, specs/001-foundation/quickstart.md) (S15P31E104-352)
- [x] T194 로컬 서버용 access JWT를 발급하는 `scripts/dev_token.py`를 만든다. 로컬 DB에 테스트 사용자·세션 행을 넣고 `LEARNRUN_JWT_SIGNING_KEY`로 서버 `JwtService`와 같은 HS256·claim으로 서명한다. 다른 spec quickstart의 `$TOKEN`·`$DEV_TOKEN` 발급 방법이 없었다 (scripts/dev_token.py, specs/001-foundation/quickstart.md) (S15P31E104-352)

2026-11-11 글자 줄바꿈(C3):

- [x] T247 공용 글자 스타일 줄바꿈을 어절 단위(`WordBreak.Phrase`)로 바꿔 단어 중간에서 끊기지 않게 하고, 한 줄 라벨은 넘치면 말줄임한다. `DESIGN.md`에 규칙을 적는다 (android/core/designsystem/.../theme/LearnRunTypography.kt, DESIGN.md) (S15P31E104-528)

2026-11-11 마스코트 속도(C3):

- [x] T248 홈 마스코트·지형 연출 루프를 시스템 애니메이터 배율로 나눠 폰 설정(0.5배 등)과 상관없이 실제 시간 속도로 돌린다. 배율 0(애니메이션 끄기)이면 멈춘 첫 프레임을 그린다 (android/core/designsystem/.../component/diorama/) (S15P31E104-536)

---

## Phase 10: User Story 7 - 계정은 그대로 두고 기록을 처음부터 다시 시작한다 (Priority: P2) (S15P31E104-354)

**Goal**: 계정·닉네임·나이 확인·동의 기록은 남기고 나머지 계정 데이터를 서버에서 바로 지운 뒤, 이 기기 기록도 지우고 온보딩부터 다시 시작한다. 다른 기기 session은 폐기하고 다시 로그인하면 이전 기기 DB를 지운다(FR-030~FR-035).

**Independent Test**: quickstart US7 7-1~7-4. `AccountResetIntegrationTest`가 계정 열이 있는 모든 표에서 남김 목록 밖 행 0건(SC-011)을 확인하고, 앱에서 두 단계 확인 뒤 온보딩 첫 화면으로 가면 통과.

### Tests for User Story 7

- [x] T195 [P] [US7] 기록 초기화 서버 통합 테스트를 쓴다: 계정 열이 있는 모든 표에 행을 넣고 초기화한 뒤 `information_schema`로 찾은 표에서 남김 목록(`users`·`consent_records`·`auth_sessions`·`deletion_challenges`·`admin_audit_log`·기본값 `user_profiles`) 밖 행 0건, 닉네임·나이 확인·동의·감사 기록 그대로, 프로필 기본값, `data_reset_at`, 요청한 session family 유지·다른 session 폐기, 친구 상대 쪽 행 삭제, 다른 계정 데이터 그대로, 삭제 token으로 초기화 불가·초기화 token으로 삭제 불가, 만료·재사용 token 422, 로그인 응답 `dataResetAt` (server/src/test/java/com/learnrun/profile/AccountResetIntegrationTest.java)
- [x] T196 [P] [US7] 기록 초기화 endpoint 계약 테스트를 더한다: `POST /me/data-reset-challenges` 201, `POST /me/data-reset` 200·헤더 없음 400·잘못된 token 422, `TokenPair.dataResetAt` (server/src/test/java/com/learnrun/auth/AuthContractTest.java)
- [x] T197 [P] [US7] `AuthRepositoryImpl` 기록 초기화 테스트를 쓴다: 서버 성공 뒤에만 계정 DB 삭제·작업 취소·`AccountDeletionHook` 호출·같은 session으로 빈 DB 열기, 실패·오프라인이면 아무것도 지우지 않음, 로그인 응답 `dataResetAt`이 기기 값과 다르면 잠가 둔 DB 삭제, 진행 중 표시가 남은 채 앱을 다시 열면 DB 삭제 (android/core/data/src/test/kotlin/com/learnrun/core/data/auth/AuthRepositoryImplTest.kt)
- [x] T198 [P] [US7] `AccountViewModel` 기록 초기화 테스트를 쓴다: 두 단계 진행, 체크 전 확정 불가, 오프라인·만료 시 안내와 처음 확인부터, 성공하면 온보딩 이동 신호 (android/feature/foundation/src/test/kotlin/com/learnrun/feature/foundation/account/AccountViewModelTest.kt)

### Implementation for User Story 7

- [x] T199 [US7] migration을 더한다: `users.data_reset_at`, `deletion_challenges.purpose`(`DELETION`·`DATA_RESET`, 기존 행 `DELETION`) (server/src/main/resources/db/migration/V39__account_data_reset.sql)
- [x] T200 [US7] `AccountResetService`와 endpoint를 만든다: 계정 잠금 한 트랜잭션에서 data-model 18절 표 순서로 지우고 프로필 기본 행을 다시 넣음, 요청 session family 밖 session 폐기, `data_reset_at` 기록, 삭제 challenge와 용도 분리, `TokenPair.dataResetAt` (server/src/main/java/com/learnrun/profile/AccountResetService.java, server/src/main/java/com/learnrun/profile/ProfileController.java, server/src/main/java/com/learnrun/auth/)
- [x] T201 [US7] 앱 기록 초기화 흐름을 만든다: `FoundationApi`·DTO, `AuthRepository.requestDataReset`·`confirmDataReset`, `DataResetMarkers`(진행 중 표시·계정별 `dataResetAt`), 로그인·앱 재실행 때 이전 DB 삭제, fake 서버 초기화 (android/core/data/src/main/kotlin/com/learnrun/core/data/auth/, android/core/domain/src/main/kotlin/com/learnrun/core/domain/port/AuthRepository.kt, android/core/data/src/fake/kotlin/com/learnrun/core/data/)
- [x] T202 [US7] 설정 > 프로필에 기록 초기화 행과 두 단계 확인 시트를 넣고 상태별 `@Preview`를 붙인다. 성공하면 온보딩 첫 화면으로 보낸다. Figma 화면이 없어 탈퇴 시트 패턴을 따르고 `docs/design/screens.md`에 적는다 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/account/, android/app/src/main/kotlin/com/learnrun/app/, docs/design/screens.md)

- [x] T203 [US7] 초기화 뒤 이전 변경 거절 서버 통합 테스트를 쓴다: 초기화 전 run의 start·tracking·report를 다시 보내면 start는 422 `DATA_RESET_STALE`, 나머지는 404로 항목 거절되고 run·change_log가 다시 생기지 않음, `X-Data-Reset-At`이 이전 값인 변경 요청은 409 `DATA_RESET_STALE`·조회와 현재 값·헤더 없는 요청은 통과 (server/src/test/java/com/learnrun/profile/DataResetStaleWriteIntegrationTest.java)
- [x] T204 [US7] 서버가 초기화 이전 변경을 거절하게 한다: run start 검증기(`startedAt < data_reset_at`), `/me/**` 변경 요청의 `X-Data-Reset-At` 검사, 오류 코드 `DATA_RESET_STALE`과 openapi 표 (server/src/main/java/com/learnrun/profile/DataResetRunStartVerifier.java, server/src/main/java/com/learnrun/auth/DataResetGuard.java, specs/001-foundation/contracts/openapi.yaml)
- [x] T205 [US7] 앱 테스트를 더한다: 변경 요청에만 `X-Data-Reset-At` 헤더(없으면 `none`), `DATA_RESET_STALE`이면 outbox 행을 버리고 다시 보내지 않음 (android/core/data/src/test/kotlin/com/learnrun/core/data/network/AuthClientTest.kt, android/core/data/src/testFake/kotlin/com/learnrun/core/data/sync/SyncCoordinatorTest.kt)
- [x] T206 [US7] 앱이 기기 초기화 시각을 헤더로 보내고 `DATA_RESET_STALE`이면 outbox 행을 버리게 한다. 새 `dataResetAt`은 기기 DB를 지운 뒤 기억한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/network/AuthInterceptor.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/sync/SyncCoordinatorImpl.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/auth/AuthRepositoryImpl.kt)

- [x] T207 [US7] 초기화 응답을 놓친 기기가 다시 열 때 서버 초기화 시각을 받아 기억한다: 기억하기 전에는 `X-Data-Reset-At`을 보내지 않고, 초기 복원 뒤 `GET /me/profile`의 `user.dataResetAt`(서버 `UserView`에 추가)을 기억한다. 테스트: 서버 커밋 뒤 응답 유실 → 재실행 → 새 변경이 올라감 (android/core/data/src/main/kotlin/com/learnrun/core/data/auth/, server/src/main/java/com/learnrun/profile/UserView.java, android/core/data/src/test/kotlin/com/learnrun/core/data/auth/AuthRepositoryImplTest.kt)
- [x] T208 [US7] `DELETE /me`를 초기화 헤더 검사에서 빼고, 헤더를 보낸 run start는 시작 시각을 비교하지 않으며 헤더 없는 요청만 10분 허용 오차로 비교한다. 테스트: 어긋난 헤더로도 탈퇴, 헤더를 맞춘 요청의 이전 시각 run start 수용, 헤더 없는 9분 전 run 수용 (server/src/main/java/com/learnrun/auth/DataResetGuard.java, server/src/main/java/com/learnrun/profile/DataResetRunStartVerifier.java, server/src/test/java/com/learnrun/profile/DataResetStaleWriteIntegrationTest.java)
- [x] T230 [P] [US7] 기록 초기화 통합 테스트에 1.6.0 표를 더한다: `journeys`·`run_fixed_time_distance_measurements` 행을 넣고 초기화하면 0건, 다른 계정 행은 그대로(data-model 18절) (T195 변경) (server/src/test/java/com/learnrun/profile/AccountResetIntegrationTest.java) (S15P31E104-465)
- [x] T231 [US7] `AccountResetService` 삭제 순서에 `journeys`를 넣고(`stage_states`·`ladder_*`가 참조하면 그 뒤), `run_fixed_time_distance_measurements`는 `runs` cascade로 지워지는지 확인한다 (T200 변경) (server/src/main/java/com/learnrun/profile/AccountResetService.java) (S15P31E104-465)
- [x] T239 [US7] `USER_TABLES`에서 `journeys`를 여정이 참조하는 `stage_ladders`보다 앞에 둔다. `AccountResetIntegrationTest`에 `stage_ladders`를 가리키는 `journeys` 행이 있는 계정을 초기화해도 FK 오류 없이 0건이 되는 경우를 더한다 (T200 변경) (server/src/main/java/com/learnrun/profile/AccountResetService.java, server/src/test/java/com/learnrun/profile/AccountResetIntegrationTest.java) (S15P31E104-465)

**Checkpoint**: quickstart 7-1~7-5가 `serverDebug`에서 통과하고, 새 사용자 소유 표가 생기면 `AccountResetIntegrationTest`가 빠진 표를 알려 준다. 초기화 뒤 기기에 남은 이전 변경은 서버가 거절한다(FR-036).

---

## Dependencies & Execution Order

### Phase 의존성

- **계약 1.7.0(US4)**: (2026-11-16 취소, S15P31E104-622: 두 필드를 쓰지 않아 T242~T246은 하지 않는다.) T242(테스트 먼저) → T243 → T244 → T245 → T246 순서다. 009의 GAP 거리·깊이 가드 판정과 결과 표시, 004의 해당 판정값 사용은 T242~T246이 끝난 뒤 진행한다.
- **계약 1.7.0 배포 순서**: 서버는 모르는 필드를 거절하므로(`fail-on-unknown-properties`) 두 필드를 받는 T246을 앱이 보내기 시작하는 T245보다 먼저 배포하거나 같은 MR로 머지한다.

- **Setup (Phase 1)**: 의존성 없음. 002~014 전체의 Setup이 이 phase를 전제로 한다.
- **Foundational (Phase 2)**: Setup 완료 후. 001의 모든 User Story와 002~014의 Foundational·User Story를 막는다.
- **US1·US2·US4·US5 (Phase 3~6, P1)**: Foundational 완료 후 병렬 가능. 단 아래 Story 간 연결을 따른다.
- **US3 (Phase 7, P2)**: US2의 권한 흐름(T104) 다음 단계로 연결되며 T103와 같은 파일(T128)을 고친다.
- **US6 (Phase 8, P3)**: Foundational 후 바로 가능. 코치 규칙 원본(T013)은 Setup, 검사기·`PhraseRegistry`·`checkCoachPhrases`(T028~T030)는 Foundational에 있어 006·008·010·012가 US6 전에도 쓸 수 있다.
- **Polish (Phase 9)**: 원하는 Story가 끝난 뒤.
- **US7 (Phase 10, P2)**: US1 탈퇴(T091·T098)와 다른 spec의 사용자 소유 표가 모두 있어야 한다. 서버 T199 → T200, 앱 T201 → T202 순서이고 서버와 앱은 병렬로 할 수 있다.
- **EC2·Jenkins(T137~T139, T158~T160)**: T158 → T159·T160(병렬) → T137 → T138 → T139(T160의 배포 스크립트 사용) 순서다. T140(P2)은 T137 뒤, T141·T143(P9)은 T159·T160 뒤에 한다.
- **서버 Java 이식(T144~T151)**: P1 T144 → P2 T145·T146 → U1 T147·U4 T148·U6 T150(병렬) → U5 T149(U4 `RunStartVerifier` 다음) → P9 T151 순서로 phase별 MR을 낸다. 이식 중에는 Kotlin과 Java가 한 모듈에서 함께 컴파일되도록 Kotlin plugin을 두고, 모두 옮긴 T151에서 뺀다. 002~014의 서버 task는 T151까지 끝난 뒤 시작한다.

### Story 간 연결

- US1의 가입 동의 단계(T097)가 US5 AS1·AS2와 SC-009를 함께 다룬다. 가입은 필수 동의 없이 끝날 수 없어서 US1에 두었다. 동의 문구(T080)는 Foundational에 있다. US5는 설정에서의 철회·재동의·문구 버전·서버 집행 판단을 맡는다.
- US1의 재설치 복원(quickstart 1-3, T095)의 서버 검증은 US4 서버 endpoint(T113·T114)와 Foundational의 `foundation:sync`(T082) 뒤에 최종 확인한다. 그 전에는 `FakeFoundationApi`로 검증한다.
- US5 T121는 US4 T113(`RunSyncService`)에 동의 검증을 붙인다.
- 완료 이벤트 `RunCompleted`는 T047에서 만들고, `SYNC_RESTORE`를 내는 곳은 T095(전체 복원)와 T115(변경분 수신)다.

### 다른 spec이 맡는 것

- 케이던스 미기록 안내(FR-008, US2 AS5 "러닝은 되지만 케이던스가 기록되지 않는다는 점을 한 번 알린다")는 006이 러닝 시작·결과 화면에서 맡는다. 001은 권한 상태(`activity=DENIED`)만 제공한다.
- `FeedbackProvider` 구현·fake·동의 gate(`ConsentGate`)·설정 키·`FeedbackInput`과 그 직렬화 검사는 010이 맡는다. 001은 port 선언(T072)과 전송 허용 판단(T122)만 둔다.
- 사다리 스테이지 계산(`StageRuleEngine.createInitialLadder` 실제 규칙)은 004가 구현한다. 001 `selectLadder`(T051)는 저장 트랜잭션만 맡는다.

### Phase 안 순서

- 테스트 task를 먼저 쓰고 실패를 확인한 뒤 구현한다.
- 모델 → Room·DTO → repository → sync → UI, 서버는 migration → 서비스 → controller 순서다.

### 002~014가 기다리는 지점

- 도메인 모델·port 전체: T016~T026
- `Goal` 1.1.0 선택 하위 값·`GoalSnapshot.goal` nullable·`StageState.challengeGoal` nullable: T016, T019, T021, Room T032·T033, DTO T038·T039, 서버 T076
- `Tracking.segments`·`completed`·`goalCompletedAt`·`cadenceValid`·`trackingRuleVersion`·`trackingEndReason` 코드: T022, Room T034·T033, DTO T039, 서버 T076·T112
- `intervalSummary`·`excludedReason` 코드(007), `fatigueEvaluation`(008): T023, Room T035, DTO T039
- `splitPaceCv`·`improvement`·`gapSource`·`elevationProfile`(009): T024, Room T033·T035, DTO T039
- `painAreas`·`autoPause`·`defaultPhonePosition` nullable(005): T021, T018, Room T033·T032 — `autoPause`는 2026-11-06 자동 일시정지 제거로 지웠다(S15P31E104-459). T021·T033·T039의 `autoPause`·`auto_pause`는 당시 구현 기록이다
- `MeasurementResult.estimatedTargetTimeMs`(003·011): T019, T032, T076
- 진행 중 run의 tracking 전송 보류(006): T053
- 종료 뒤 tracking 보충 `supplementTracking`(008·009): T045, T049, 서버 T107·T113
- `RunCompleted` 이벤트(011·013): T026, T048, `SYNC_RESTORE` T095·T115
- 서버 도메인 이벤트(010·011·012): 정의 T071, 발행 `RunAreaApplied` T113, `ConsentWithdrawn` T122, `AccountDeletionRequested` T091
- `StageRepository.selectLadder`(003·004): T051
- 서버 `foundation:sync`·`GET /me/foundation`(002·003·004·012): T081, T082
- 코치 `PhraseRegistry`·검사기·`checkCoachPhrases`(006·008·010·012): T028, T029
- 동의 문구 seed·`GET /consent-documents`: T080
- 시각 표시 포맷터(FR-022, 모든 화면): T066
- 서버 `FeedbackProvider` port(010): T072
- Room·repository·SyncCoordinator: T032~T054
- 샘플 fixture: T056~T063
- 내비게이션·설정 뼈대: T068
- 로그인 응답 `accountHint`(012): T090·T094
- 권한 상태: US2(T103), 동의 효력: US5(T124·T122)

---

## Parallel Example: Foundational

```bash
# 도메인 모델은 파일이 달라 함께 진행
Task: "T018 User·UserProfile·GoalChangeReservation 모델 (android/core/domain/.../model/)"
Task: "T019 StageState·MeasurementResult·LadderReservation·LadderReplacementHistory 모델 (android/core/domain/.../model/stage/)"
Task: "T021 RunRecord 본체 (android/core/domain/.../model/run/RunRecord.kt)"
Task: "T022 추적 표본 타입 (android/core/domain/.../model/run/TrackingSamples.kt)"
Task: "T025 PermissionState·ConsentRecord·CoachCharacterRules 모델"
```

## Parallel Example: User Story 1

```bash
# 테스트 먼저 함께 작성
Task: "T083 인증 endpoint 계약 테스트 (server/src/test/kotlin/com/learnrun/auth/AuthContractTest.kt)"
Task: "T084 가입 통합 테스트 (server/src/test/kotlin/com/learnrun/auth/SignupIntegrationTest.kt)"
Task: "T086 AuthRepositoryImpl 테스트 (android/core/data/src/test/.../auth/AuthRepositoryImplTest.kt)"
Task: "T087 가입 화면 Compose UI 테스트 (android/feature/foundation/src/androidTest/.../signup/SignupFlowTest.kt)"
```

---

## Implementation Strategy

### MVP (User Story 1)

1. Phase 1 Setup → Phase 2 Foundational을 끝낸다. 이 시점에 002~014 담당자가 fixture와 `fakeDebug`로 병렬 개발을 시작한다.
2. Phase 3 US1(가입·로그인·로그아웃·삭제, 가입 동의 단계 포함)을 끝낸다.
3. quickstart 1-1·1-2·1-4~1-8로 US1을 따로 검증한다.

### 이후 순서

1. US2(권한) → US4(서버 동기화·복원, quickstart 1-3 최종 확인) → US5(동의 관리·서버 집행 판단)를 P1으로 진행한다. 인원이 있으면 Foundational 뒤 서버(US4·US5 서버 task)와 Android(US1·US2 화면)를 나눠 병렬로 한다.
2. US3(배터리 안내) → US6(서버 코치 규칙 로더·안전 문구 검사) → Polish.
3. 공통 계약을 다시 바꿀 때는 spec.md Key Entities 개정 → data-model·openapi·fixture → 이 tasks.md에 변경 task 추가 순서로 한다(research 6·11절).
