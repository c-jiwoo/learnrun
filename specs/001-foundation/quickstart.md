# Quickstart: 001 기반 검증

001 구현이 [spec.md](spec.md)의 인수 시나리오와 SC-001~009를 만족하는지 확인하는 순서다. 엔티티·검증 규칙은 [data-model.md](data-model.md), REST는 [contracts/openapi.yaml](contracts/openapi.yaml), Android port·fixture·fake 경계는 [contracts/android-interfaces.md](contracts/android-interfaces.md)를 기준으로 한다. 아래 명령의 모듈·task 이름은 [plan.md](plan.md)의 Project Structure를 따른다.

## 1. 준비물

| 항목 | 버전·조건 | 확인 |
| --- | --- | --- |
| JDK | 21 (Temurin 권장) | `java -version` |
| Android SDK | platform 37, build-tools 최신, Android Studio 최신 안정판 | `sdkmanager --list_installed` |
| 에뮬레이터·기기 | phone API 28·API 34 이상 각 1대(Google Play 이미지), Wear OS 3 이상 1대(013 연동 확인 시) | `adb devices` |
| Docker | Docker Desktop 또는 Engine + Compose v2 | `docker compose version` |
| Google OAuth | Google Cloud 프로젝트 `learnrun`(동의 화면 외부·테스트, 팀원 계정을 테스트 사용자로). Web client ID는 `android/gradle.properties` `learnrun.googleServerClientId`와 서버 `LEARNRUN_GOOGLE_CLIENT_IDS`에 같은 값. Android client는 패키지 `com.learnrun`과 빌드에 쓴 서명 키 SHA-1마다 하나씩(Jenkins debug 키 `28:11:E8:...:B2:E1`, 각자 PC는 `./gradlew :app:signingReport`로 확인해 추가) | Google Cloud Console |

Windows PowerShell에서는 `./gradlew` 대신 `.\gradlew.bat`을 쓴다. 저장소를 받은 뒤 `git config core.hooksPath .githooks`를 한 번 실행한다.

## 2. 환경 구성

```bash
# PostgreSQL 16 (server/compose.yaml)
docker compose -f server/compose.yaml up -d
docker compose -f server/compose.yaml ps        # postgres healthy 확인

# 서버: 기동할 때 Flyway가 db/migration을 적용한다. http://localhost:8080/api/v1
cd server
./gradlew bootRun --args='--spring.profiles.active=local'

# 적용된 migration 확인(Flyway Gradle plugin은 쓰지 않는다)
docker compose -f compose.yaml exec postgres \
  psql -U learnrun -d learnrun -c 'SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank'
```

compose 기본 DB·사용자·비밀번호는 모두 `learnrun`이다(`POSTGRES_*` 환경 변수로 바꿀 수 있다).

서버 `local` profile에는 다음 값을 환경 변수로 준다. 값은 저장소에 커밋하지 않는다.

| 변수 | 용도 |
| --- | --- |
| `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` | compose PostgreSQL 접속 |
| `LEARNRUN_GOOGLE_CLIENT_IDS` | ID token audience 검증용 Web client ID |
| `LEARNRUN_JWT_SIGNING_KEY` | access/refresh JWT 서명 키(UTF-8 32바이트 이상). 로컬은 `openssl rand -hex 32` 같은 임의 값을 쓰고 개발·운영 서버 키를 쓰지 않는다 |
| `LEARNRUN_FEEDBACK_PROVIDER=fake` | GMS 호출 비활성(research §7 임시 기본값) |

### 로컬 서버 API를 curl로 부를 때 쓰는 토큰(`$TOKEN`·`$DEV_TOKEN`)

다른 spec quickstart의 curl 예시는 `Authorization: Bearer $TOKEN`(009는 `$DEV_TOKEN`)을 쓴다. 로컬 서버는 Google 로그인 없이 `scripts/dev_token.py`로 받는다. 서버는 매 요청 `auth_sessions`·`users` 행을 다시 읽으므로, 스크립트가 compose PostgreSQL에 테스트 사용자(프로필·현재 문구 동의 포함)와 세션 행을 넣고 그 세션으로 서버 `JwtService`와 같은 HS256 access JWT(iss `learnrun`, sub, sid, `token_use=access`)를 서명한다. 서버가 migration을 적용한 뒤(bootRun 한 번) 쓴다.

```bash
# bootRun에 준 서명 키와 같은 값을 같은 셸에 둔다
export LEARNRUN_JWT_SIGNING_KEY=<로컬 서버에 준 값>

export TOKEN=$(python3 scripts/dev_token.py)                    # 새 테스트 사용자, 60분 유효
export DEV_TOKEN=$TOKEN
python3 scripts/dev_token.py --user-id <users.id>               # 앱으로 가입한 기존 사용자로 세션만 만든다
python3 scripts/dev_token.py --no-consent --ttl-minutes 15      # 동의 없는 사용자, 15분
curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/v1/me/foundation
```

토큰은 stdout, 사용자·세션 id는 stderr로 나온다. 같은 테스트 사용자를 계속 쓰려면 stderr의 사용자 id를 `--user-id`로 넘긴다. compose를 쓰지 않으면 `--database-url postgresql://learnrun:learnrun@127.0.0.1:5432/learnrun`으로 로컬 `psql`을 쓴다. 개발 서버(`learn-run.run`)에는 쓰지 않는다. 그 서버 토큰은 앱 로그인으로만 받는다.

```bash
# Android: 서버 없이 개발할 때
cd android
./gradlew :app:installFakeDebug

# Android: 개발 서버(https://learn-run.run/api/v1/)와 붙일 때
./gradlew :app:installServerDebug

# Android: 로컬 서버와 붙일 때(에뮬레이터는 10.0.2.2:8080)
./gradlew :app:installServerDebug -Plearnrun.apiBaseUrl=http://10.0.2.2:8080/api/v1/
```

로컬 서버는 http라 debug 빌드만 `10.0.2.2`·`localhost`·`127.0.0.1`의 cleartext를 허용한다(`android/app/src/debug/res/xml/debug_network_security_config.xml`). 다른 주소의 http와 release·benchmark 빌드의 http는 막힌다. 실기기는 `adb reverse tcp:8080 tcp:8080` 뒤 `-Plearnrun.apiBaseUrl=http://127.0.0.1:8080/api/v1/`로 설치한다. 로컬 서버에서 Google 로그인까지 하려면 서버 `LEARNRUN_GOOGLE_CLIENT_IDS`에 `learnrun.googleServerClientId`와 같은 Web client ID를 준다.

`fakeDebug`는 Room + FakeFoundationApi, `serverDebug`는 Room + Retrofit adapter다. 두 variant 모두 `core/fixtures`의 debug 메뉴로 샘플을 넣을 수 있다.

## 3. 자동 테스트

```bash
# 순수 규칙·port 계약 (JUnit5)
cd android
./gradlew :core:domain:test

# Room·outbox·sync coordinator·fixture 결정성 (Robolectric, Room in-memory)
./gradlew :core:data:testFakeDebugUnitTest :core:fixtures:test

# ViewModel·화면 이동 (feature 모듈은 flavor가 없다)
./gradlew :feature:foundation:testDebugUnitTest :app:testFakeDebugUnitTest

# 가입·동의·권한·설정 화면 (Compose UI test, 기기·에뮬레이터 필요)
./gradlew :feature:foundation:connectedDebugAndroidTest
# DB migration·SC-006 측정 (기기·에뮬레이터 필요)
./gradlew :core:data:connectedFakeDebugAndroidTest :app:connectedFakeDebugAndroidTest

# 서버 단위·Testcontainers(PostgreSQL 16)·OpenAPI 계약 검사
cd ../server
./gradlew test
./gradlew test --tests '*ContractTest'

# 코치 문구 검사 (shared/coach/coach-rules.json)
cd ../android
./gradlew :core:domain:test --tests '*CoachPhraseRuleChecker*'
./gradlew checkCoachPhrases
```

Robolectric 테스트는 `@Config(sdk = [36])`로 돈다. Robolectric 4.17이 SDK 37을 지원하지 않아서다(compileSdk·targetSdk는 37).

`./gradlew checkCoachPhrases`는 두 가지를 함께 돈다. `:app`·`:wear:checkCoachPhrases`는 assets 사본의 version·sha256이 원본과 같은지 보고 `코치 규칙 사본 N개: version …, sha256 …`을 찍는다. `:core:domain:checkCoachPhrases`는 `CoachPhraseSources.ALL`에 등록한 `PhraseSource`의 문구 전부를 규칙으로 검사하고 `코치 규칙 <version>: 문구 N개, 실패 N건, 경고 N건`을 찍는다. 실패는 빌드 실패, 20자 초과는 경고(`w:`)로 남는다. 서버 사본은 `server`의 `CoachRulesTest`가 확인한다.

## 4. 시나리오와 기대 결과

### US1 계정·복원

| # | 대상 | 절차 | 기대 결과 |
| --- | --- | --- | --- |
| 1-1 | AS1, SC-001, SC-009 | `serverDebug`로 처음 실행 → Google 계정 선택 → 닉네임 `러너01` → 생년월일(만 14세 이상) → AI 피드백 동의 → 가입 | 2분 안에 002 온보딩 첫 화면. DB `users` 1행, `consent_records`에 `AI_FEEDBACK` 활성 행 1개가 같은 트랜잭션 시각으로 존재 |
| 1-2 | FR-005 | 만 14세 미만 생년월일로 가입 | 422, `users`·`consent_records` 행 없음. 생년월일 원문이 DB·로그에 없음 |
| 1-3 | AS2, SC-002, FR-003 | 1-1 계정에 debug 메뉴로 `FIRST_VALID`, `MAINTENANCE` fixture 주입 → 동기화 완료 → 앱 삭제·재설치 → 같은 계정 로그인 | 닉네임·profile·stage·run 목록이 삭제 전과 필드 단위로 같음. `GET /me/profile`, `/me/foundation`, `/me/runs` 응답과 Room 값 비교 테스트 통과 |
| 1-4 | AS3 | 설정 → 로그아웃 | 개인 데이터가 화면에서 사라지고 로그인 화면. refresh 재사용 시 401 |
| 1-5 | Edge | `OFFLINE_PENDING` fixture로 미반영 기록을 만든 뒤 로그아웃 | "아직 올라가지 않은 기록이 있어요"와 올린 뒤 로그아웃·로컬 보관 선택. 보관 시 같은 계정 재로그인에서만 보임 |
| 1-6 | AS4, FR-004 | 설정 → 탈퇴 → 두 번 확인 | `status=DELETION_PENDING`, `purgeAt=요청+30일`, 모든 session 폐기. 같은 Google 계정 로그인·재가입 거절 |
| 1-7 | AS5 | 비행기 모드로 가입 시도 | 가입 불가 이유와 재시도 버튼. 서버·Room에 계정 없음 |
| 1-8 | Edge | 닉네임·동의 화면에서 앱 강제 종료 후 재실행 | 닉네임 입력부터 다시 시작, 반쯤 만든 계정 없음 |

### US7 기록 초기화

| # | 대상 | 절차 | 기대 결과 |
| --- | --- | --- | --- |
| 7-1 | AS1·AS2, FR-030 | 기록·스테이지·체중이 있는 계정으로 설정 → 프로필 → 기록 초기화 | 첫 확인에 지워지는 것·남는 것이 보이고, 계속 → 두 번째 확인은 "모두 지워진다는 걸 확인했어요"를 체크해야 버튼이 켜짐 |
| 7-2 | AS3, FR-031, SC-011 | 7-1에서 두 번째 확인까지 마침 | 온보딩 첫 화면. DB에서 그 계정의 runs·stage_states·weight_records·xp_awards·friendships·onboarding_progress 등 0행, `users`·`consent_records`는 그대로, `users.data_reset_at` 채워짐. 자동 검사는 `AccountResetIntegrationTest` |
| 7-3 | AS4, FR-032·FR-034 | 같은 계정으로 두 기기 로그인 → 기기 A에서 초기화 | 기기 B는 다음 요청에서 로그인 화면. 다시 로그인하면 이전 기록이 보이지 않음 |
| 7-5 | AS7, FR-036 | 초기화 직전 비행기 모드로 러닝을 하나 끝내 outbox에 두고 → 연결 뒤 초기화 → 서버 DB 확인 | 그 run이 서버에 생기지 않고, 앱 outbox에서도 사라짐. 자동 검사는 `DataResetStaleWriteIntegrationTest` |
| 7-4 | AS5, FR-033 | 비행기 모드로 첫 확인 시도 | "인터넷에 연결되어 있지 않아요" 안내, 서버·Room 그대로 |

### US2·US3 권한·배터리

API 28, API 33, API 34 이상 에뮬레이터에서 각각 돌린다. 각 단계 뒤 `permission_states`와 `PermissionStateProvider.observe()` 값을 확인한다.

| # | 대상 | 절차 | 기대 결과 |
| --- | --- | --- | --- |
| 2-1 | AS1, FR-006 | 온보딩 완료 직후 | 권한 설명 화면에 위치·동작·피트니스·알림 쓰임새가 한두 문장씩 보임 |
| 2-2 | AS2, FR-007 | 계속 → 위치 허용 | 백그라운드 위치 안내 → OS 설정 순서. 허용 시 `location=ALWAYS` |
| 2-3 | AS3, SC-004 | 위치 거절 | "위치가 없으면 러닝을 기록할 수 없어요", 재요청·OS 설정 버튼, 다음 단계 진행 가능. 005 시작 화면에서는 시작 버튼 자리에 권한 안내 카드 |
| 2-4 | AS4, FR-010 | "다시 묻지 않음" 거절 후 재요청 | OS dialog 없이 설정 화면으로 이동, 복귀 시 상태 재조회 |
| 2-5 | AS5, FR-008 | 동작 권한 거절 후 `NO_CADENCE` fixture 재생 | 러닝 허용, 케이던스 미기록 안내 1회, `cadenceSamples=[]` |
| 2-6 | AS6, FR-009 | 알림 거절 | 배터리 안내로 이동. 설정에 알림 불가 표시. API 32 이하는 `notificationApplicable=false` |
| 2-7 | US3 AS1~3 | 배터리 안내 → 나중에 → 설정 "기록이 끊겨요" | 일반 안내 + 삼성 기기면 삼성 절전 예외 절차, 건너뛰기 후 설정에서 다시 열림 |
| 2-8 | Edge | `PERMISSION_REVOKED` fixture 또는 달리는 중 설정에서 위치 회수 | Flow로 006에 회수 이벤트 전달, run `trackingEndReason`에 흔적 보존 |

### US4 공통 데이터·동기화

| # | 대상 | 절차 | 기대 결과 |
| --- | --- | --- | --- |
| 4-1 | AS1 | 002에서 축 `DISTANCE`, 주간 빈도 3 저장 | stage 화면(004)과 설정이 같은 값 표시(둘 다 `ProfileRepository.observe()`를 읽음) |
| 4-2 | AS2, FR-021, SC-005 | `SampleRunGenerator.generate(MAINTENANCE, seed=42, fixedClock, owner)` 두 번 실행 | 두 bundle의 id·수치·시각이 같음. 009·011·004 테스트가 같은 거리·시간·평균 페이스·케이던스·통과 여부를 읽음 |
| 4-3 | AS3, FR-019, SC-006 | 비행기 모드에서 `OFFLINE_PENDING` 주입 → 앱 종료·재실행 → 네트워크 복구 | outbox 유지, 복구 후 5분 안에 `syncState=SYNCED`. 서버 run 수와 로컬 run 수 일치, 유실 0 |
| 4-4 | AS4, FR-020 | 같은 계정 기기 A·B 로그인 → A에서 run 저장·동기화 → B 앱 재진입 | B에 같은 runId 기록 표시 |
| 4-5 | FR-020, Edge | `SAME_TIME_DIFFERENT_IDS`, `DUPLICATE_MUTATION` fixture | 시작 시각이 같아도 두 run 모두 보존. 같은 mutationId 재전송은 원래 ack, 다른 body는 409 |
| 4-6 | FR-025 | `TIMEZONE_CHANGED`, `WEEK_BOUNDARY`, `LADDER_REPLACED` fixture 저장 후 기기 시간대·profile 변경 | `localDate`·`belongingWeek`·시작 조건·확정 판정이 그대로. 재열람으로 재계산 없음 |
| 4-7 | AS5 | Key Entities에 없는 필드를 run에 넣어 sync | 서버 400(`additionalProperties`). 계약 버전 개정 없이 필드 추가 불가 |

Doze·강제 중지 상태의 지연은 SC-006과 따로 기록한다(research §5).

### US5 동의

| # | 대상 | 절차 | 기대 결과 |
| --- | --- | --- | --- |
| 5-1 | AS1, FR-013 | 가입 중 동의 화면 | 필수 AI 피드백·선택 학습 두 항목이 따로 보이고 보내지 않는 항목(위치 좌표·이름·연락처) 설명 포함 |
| 5-2 | AS2, SC-009 | AI 피드백 미동의로 가입 | 계정 미생성, 안내 + "다시 동의"·"가입 취소". 가입 취소 시 서버·Room에 흔적 없음 |
| 5-3 | AS3 | AI만 동의 | 가입 성공, 이후 run `trainingConsentId=null` |
| 5-4 | AS4, FR-016, SC-007 | 설정에서 AI 동의 철회 → `CONSENT_WITHDRAWN` fixture 재생 | `withdrawnAt` 기록, 철회 뒤 시작한 run `aiConsentId=null`, `ConsentPolicyService`가 전송 불허, `ConsentWithdrawn` 이벤트 1회. 이전 run의 생성된 피드백은 유지. fake provider 호출 0회 확인은 010 quickstart에서 한다 |
| 5-5 | AS5 | 다시 동의 → 새 run 시작 | 새 consent id, 새 run만 참조. 과거 run에 소급하지 않음 |
| 5-6 | AS6, FR-015 | 서버 `consent_documents`에 새 버전 발효 → 앱 재실행 | 재동의 화면, 거절해도 앱 사용 가능, 효력 `RECONSENT_REQUIRED` |
| 5-7 | FR-017 | 010 `FeedbackInput` serializer 테스트(010 소유) | 좌표·이름·닉네임·연락처·계정 식별자·날짜 필드가 존재하지 않음 |

### US6 코치 규칙

| # | 대상 | 절차 | 기대 결과 |
| --- | --- | --- | --- |
| 6-1 | AS1, FR-023, SC-008 | `./gradlew checkCoachPhrases` | 006·008·010·012가 `CoachPhraseSources.ALL`에 등록한 phrase key 전부 통과, 이름·해요체 불일치 0. 등록이 0개면 `문구 0개`로 통과하므로 문구 수를 같이 본다 |
| 6-2 | AS2, FR-024 | `HIGH_HEART_RATE` fixture의 voice log 검사 | `멈추고 쉬어요`만 사용, 질환명·원인 단정 없음 |
| 6-3 | AS3 | 20자 초과 문구 TTS 실측(`checkSpeech`) | 한 문장, 실측 3초 이하. 초과 시 실패 |

## 5. 다른 spec이 이 결과를 쓰는 방법

- 002~012는 `core/fixtures`의 `SampleScenario`를 조합해 자기 인수 테스트를 돈다. 006·013 없이도 run·stage·측정 데이터를 얻는다.
- `fakeDebug`로 화면을 개발하고, 서버 집행(Google 검증·복원·동의 최종 집행)이 걸린 시나리오만 `serverDebug`로 다시 확인한다(android-interfaces의 경계 표).
- 계약 변경이 필요하면 [spec.md](spec.md) 개정 → data-model·openapi·fixture 순으로 고친 뒤 이 문서의 해당 시나리오를 다시 돈다.

## 6. EC2 개발 서버·Jenkins 확인

구성과 처음 한 번 할 일은 [infra/README.md](../../infra/README.md)에 있다. 결정은 [research.md](research.md) 12절.

| # | 확인 | 방법 | 기대 결과 |
| --- | --- | --- | --- |
| E-1 | 외부 포트 | `sudo ufw status numbered`, `sudo ss -tlnp` | 공개 인터페이스는 22·80·443만 허용, `tailscale0`은 허용. API(8080)는 `127.0.0.1`, PostgreSQL(5432)은 Tailscale IP에만 publish된다 |
| E-2 | HTTPS·프록시 | `curl -I http://k15e104.p.ssafy.io/`, `curl https://k15e104.p.ssafy.io/api/v1/consent-documents`, `curl -I https://k15e104.p.ssafy.io/jenkins/` | http는 https로 301. API는 200, 공개 `/jenkins/`는 404(webhook 경로만 열림) |
| E-2c | 서비스 도메인 | `curl -I http://learn-run.run/`, `curl https://learn-run.run/api/v1/consent-documents`, `curl -I https://www.learn-run.run/api/v1/consent-documents`, `curl -I https://learn-run.run/jenkins/project/learnrun` | http는 https로 301, API는 200, www는 `https://learn-run.run/...`으로 301, `/jenkins/`는 404 |
| E-2b | 어드민 콘솔 | tailnet 기기에서 `http://k15e104:8081/jenkins/`, `psql -h k15e104 -U learnrun`. tailnet 밖에서 같은 주소 | tailnet에서는 Jenkins 로그인 화면과 DB 접속이 되고, 밖에서는 연결되지 않는다 |
| E-3 | MR 빌드(android만) | `android/`만 바꾼 `dev` 대상 MR을 연다 | MR에 `jenkins/build`가 `pending`→`running`→결과로 바뀌고, 로그에 `android=true, server=false`, 최신 `dev`를 합친 merge가 보인다. Mattermost에 결과가 온다 |
| E-4 | MR 빌드(shared) | `shared/`를 바꾼 MR | Android·Server 단계가 둘 다 돈다 |
| E-5 | 머지 차단 | 테스트가 실패하는 MR | `jenkins/build`가 failed로 MR에 표시되고 실패 댓글이 달린다(머지 차단은 팀 규칙, GitLab 설정은 켜지 않음) |
| E-6a | dev 검사 | `server/`가 바뀐 MR을 `dev`에 머지 | 검사만 하고 배포 단계는 건너뜀. 공개 API 이미지가 바뀌지 않음 |
| E-6b | 릴리스 검사 | `origin/main`을 합친 dev로 `dev → main` MR을 열고 Jenkins 검사 | main을 합쳐 검사하고 배포하지 않음 |
| E-6c | main 배포 | E-6b가 성공한 MR을 main에 머지 | `learnrun-server:<commit>`이 `current`로 올라가고 E-2 API가 200. Android 변경이 있으면 서버 연결 APK가 artifact에 남음. main의 마지막 성공 이력이 dev와 별도로 저장됨 |
| E-7 | 배포 실패 되돌림 | 서버에서 `infra/dev-server/deploy.sh <뜨지 않는 이미지 tag>` | 후보 컨테이너 health가 실패해 교체하지 않고, 지금 서버가 그대로 남아 API가 배포 중에도 계속 200. 스크립트는 1로 끝나고 후보 컨테이너는 지워진다 |
