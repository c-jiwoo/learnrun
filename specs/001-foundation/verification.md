# 001 검증 결과 (T135)

## 2026-11-06 T191: 기존 노트북 agent 구성 확인

- Jenkinsfile의 노트북 우선 선택·20초 대기 후 EC2 경로, 같은 MR 소스/대상 커밋 checkout, 단계별 검사·테스트 결과·로그 수집과 Docker agent·JCasC 노드가 이미 구현돼 있었다. `7e9a94e2e`의 workers 8·test forks 4 튜닝을 유지했다.
- `scripts/tests/jenkins_pipeline_test.groovy`: 가용/부재 분기와 20초 timeout 인자, 노트북 checkout의 소스/대상 SHA 일치 확인 통과.
- JCasC YAML 파싱 통과. `docker compose -f infra/jenkins/agent/compose.yaml config --no-env-resolution --no-interpolate --quiet` 통과(비밀값 없이 설정 검증).
- 미실행: 실제 노트북 online/offline MR 빌드·시간 측정, Docker 이미지 빌드. 현재 Docker Desktop Linux 엔진 파이프가 없어 로컬 엔진에 연결되지 않았다. 코드 구성 완료와 실제 환경 확인을 구분한다.

## 2026-11-06 T190: main 릴리스 배포

- Jenkinsfile의 배포·서버 연결 APK 분기를 main push로 옮기고, dev/main의 마지막 성공 커밋 파일을 분리했다. 릴리스 MR은 대상 main을 합쳐 검사한다.
- 실제 Jenkinsfile을 GroovyShell로 파싱하고 `scripts/tests/jenkins_pipeline_test.groovy`를 실행해 dev/main 변경 감지, 최초 main 빌드, 동일 main 커밋 생략, 릴리스 MR 병합 대상, main/dev/MR/수동 실행의 배포·APK 분기를 확인했다. 변경 전 main 변경 감지 테스트 실패를 확인했고 변경 후 통과했다.
- JCasC YAML 파싱과 dev/main trigger·dev Jenkinsfile 설정 확인 통과. GitLab 플러그인의 브랜치 이름 필터는 쉼표 목록을 받는다([공식 문서](https://plugins.jenkins.io/gitlab-plugin/#plugin-content-branch-filtering)). `git diff --check` 통과.
- 미실행: EC2 JCasC reload·GitLab 보호 설정/웹훅 필터 확인·E-6a~E-6c 실제 실행. push·MR·배포·팀 메시지는 수행하지 않았다. 이 항목은 코드 구현을 마쳤다는 뜻이며 공개 서버의 전환 완료를 뜻하지 않는다.

실행 명령(PowerShell, 설치된 Gradle 배포판의 Groovy 사용):

```powershell
$groovyJar = Get-ChildItem $env:USERPROFILE/.gradle/wrapper/dists -Recurse -Filter 'groovy-4*.jar' | Select-Object -First 1
java '-Dfile.encoding=UTF-8' -cp "$($groovyJar.DirectoryName)/*" groovy.ui.GroovyMain scripts/tests/jenkins_pipeline_test.groovy
```

[quickstart.md](quickstart.md) 4절 시나리오(US1~US6)를 어디까지 확인했는지 적는다. 기준 시점은 2026-10-20 `dev`(P1·P2·US1~US6 머지)에 Phase 9 작업을 더한 상태다.

이 환경에는 에뮬레이터·기기, Docker, 실제 Google OAuth client, 띄워 둔 서버가 없다. 그래서 `fakeDebug`·`serverDebug` 앱을 기기에서 직접 돌리는 확인은 하나도 못 했다. 아래 "확인"은 전부 자동 테스트(JVM 단위·Robolectric·embedded PostgreSQL 16)로 본 것이다.

## 돌린 명령

| 명령 | 결과 |
| --- | --- |
| `cd server && ./gradlew ktlintCheck test build --write-locks` | 통과. 테스트 159개 중 142개 통과, 17개 건너뜀(`FoundationContractTest` 8개·`FoundationSyncIntegrationTest` 9개, Testcontainers라 Docker 없어서 건너뜀), 실패 0 |
| `cd android && ./gradlew :core:data:assembleFakeDebugAndroidTest :app:assembleFakeDebugAndroidTest ktlintCheck lint --write-locks` | 통과. androidTest APK 두 개 컴파일, ktlint·lint 위반 0 |
| `cd android && ./gradlew build checkCoachPhrases :feature:foundation:assembleDebugAndroidTest` | 통과. JVM·Robolectric 테스트 583개 모두 통과(건너뜀 0). `checkCoachPhrases`는 "코치 규칙 1.0.0: 문구 0개, 실패 0건, 경고 0건" |

`src/androidTest` 테스트(`SignupFlowTest`, `PermissionFlowScreenTest`, `BatteryGuideTest`, `LearnRunDatabaseMigrationTest`, `OfflineSyncLatencyTest`)는 컴파일만 했고 실행하지 않았다. 기기 실행 결과는 아래 [T142 기기 androidTest](#t142-기기-androidtest)에 있다. Robolectric 테스트는 `@Config(sdk = [36])`로 돌렸다(아래 어긋난 점 참고).

## 표 읽는 법

- **확인**: 기대 결과의 핵심을 자동 테스트로 봤다.
- **일부**: 규칙·상태 전이는 테스트로 봤지만 기기 화면, 실제 서버 연결, 시간 실측 같은 나머지는 못 봤다.
- **미확인**: 확인할 환경이 없거나 담당 구현이 아직 없다.

## US1 계정·복원

| # | 결과 | 확인한 것 (근거) | 못 본 것 |
| --- | --- | --- | --- |
| 1-1 | 일부 | users·Profile·AI_FEEDBACK 동의를 같은 시각으로 함께 만듦(`SignupIntegrationTest`), TokenPair·accountHint 응답 형식(`AuthContractTest`), 가입 단계 진행(`SignupViewModelTest`), 가입 후 온보딩 자리로 이동(`SessionGateNavigationTest`) | 실제 Google 계정 선택, `serverDebug` 기기 실행, SC-001 2분 실측 |
| 1-2 | 확인 | 만 14세 미만 422·`users`/`consent_records` 행 없음, 생년월일 원문이 DB·로그에 없음(`SignupIntegrationTest`, `LogRedactionTest`), 서버 거절 시 생년월일 단계로 돌아감(`SignupViewModelTest`) | 기기 화면 |
| 1-3 | 일부 | 서버 응답과 Room 값 필드 단위 비교(`ConflictMergeAndRestoreTest`), 초기 복원·중단 뒤 이어 받기(`AuthRepositoryImplTest`), `GET /me/runs` cursor(`RunSyncContractTest`), fixture를 Room에 넣고 outbox 남김(`RoomFoundationSeedWriterTest`) | 앱 삭제·재설치, `serverDebug`와 실제 서버 왕복. `/me/foundation` 계약 테스트(`FoundationContractTest`)는 Docker가 없어 건너뜀 |
| 1-4 | 일부 | 로그아웃 뒤 refresh·access 401(`SessionAndDeletionIntegrationTest`), 로그아웃 후 가입 화면(`SessionGateNavigationTest`), 로그아웃 확인(`AccountViewModelTest`) | 기기에서 개인 데이터가 화면에서 사라지는지 |
| 1-5 | 일부 | `UPLOAD_FIRST`·`KEEP_LOCAL`, 보관 DB는 같은 계정 재로그인에서만 열림(`AuthRepositoryImplTest`, `OutboxDaoTest`), 선택지 표시(`AccountViewModelTest`), `OFFLINE_PENDING` 요약(`SampleInjectorSummaryTest`) | 기기에서 안내 문구·흐름 |
| 1-6 | 확인 | `DELETION_PENDING`·`purgeAt=요청+30일`·모든 session 폐기, 같은 Google 계정 로그인·재가입 거절, 30일 뒤 삭제 job(`SessionAndDeletionIntegrationTest`), 두 번 확인(`AccountViewModelTest`), 로컬 기록·outbox 삭제(`AuthRepositoryImplTest`) | 기기 화면 |
| 1-7 | 일부 | 네트워크 없으면 이유와 재시도(`SignupViewModelTest`), 로그인 전에 Offline으로 끝나고 계정 DB를 열지 않음(`AuthRepositoryImplTest`) | 실제 비행기 모드 |
| 1-8 | 일부 | 가입 도중 종료 후 닉네임부터 다시 시작(`SignupViewModelTest`), 같은 subject 동시 가입은 계정 하나(`AuthAbuseIntegrationTest`) | 실제 강제 종료. `SignupFlowTest`는 컴파일만 함 |

## US2·US3 권한·배터리

API 28·33·34 에뮬레이터에서 돌려야 하는데 에뮬레이터가 없다. OS 권한 dialog와 설정 화면 왕복은 전부 미확인이고, 판단 로직만 Robolectric·단위 테스트로 봤다.

| # | 결과 | 확인한 것 (근거) | 못 본 것 |
| --- | --- | --- | --- |
| 2-1 | 일부 | 설명 화면 → 위치 요청 흐름(`PermissionFlowViewModelTest`) | 화면 문구 표시. `PermissionFlowScreenTest`는 컴파일만 함 |
| 2-2 | 일부 | 위치 허용 뒤 항상 허용 안내, API별 요청 권한(`PermissionFlowTest`, `PermissionsForTest`), API 28은 전경 위치만으로 `ALWAYS`(`AndroidPermissionStateProviderTest`) | OS 설정 이동 |
| 2-3 | 일부 | 거절 안내·재요청·다음 단계 진행(`PermissionFlowViewModelTest`), 위치 NONE은 러닝 시작만 막음(`PermissionFlowTest`) | 기기 화면. 005 시작 화면 안내 카드는 005 담당 |
| 2-4 | 일부 | 다시 묻지 않음이면 OS 설정으로 보냄, 복귀 시 재조회(`PermissionFlowTest`, `PermissionCanAskAgainTest`, `AndroidPermissionStateProviderTest`, `PermissionSettingsViewModelTest`) | 실제 OS 동작 |
| 2-5 | 일부 | 동작 권한 거절은 러닝을 막지 않고 케이던스만 비움(`PermissionFlowTest`), `NO_CADENCE` fixture(`SampleRunGeneratorTest`) | 케이던스 미기록 안내 1회는 006 담당 |
| 2-6 | 일부 | 알림 거절해도 배터리 안내로 감(`PermissionFlowViewModelTest`), API 32 이하 알림 단계 건너뜀(`PermissionFlowTest`, `AndroidPermissionStateProviderTest`) | 설정 화면 알림 불가 표시 |
| 2-7 | 일부 | 일반·삼성 안내, 나중에 저장, 설정에서 다시 열림, 직접 제외 요청 intent 안 씀(`BatteryGuideViewModelTest`, `BatterySettingsLauncherTest`) | 실제 삼성 기기. `BatteryGuideTest`는 컴파일만 함 |
| 2-8 | 일부 | 달리는 중 회수 이벤트 한 번, 프로세스가 죽은 사이 회수도 알림(`AndroidPermissionStateProviderTest`), `PERMISSION_REVOKED` fixture의 종료 사유(`SampleRunGeneratorTest`) | 006 연결 |

## US4 공통 데이터·동기화

| # | 결과 | 확인한 것 (근거) | 못 본 것 |
| --- | --- | --- | --- |
| 4-1 | 확인 | 스테이지 화면과 설정이 같은 `observe` 값을 읽음(`SharedSampleConsistencyTest`), 프로필 저장(`ProfileRepositoryImplTest`) | 004 stage 화면 자체 |
| 4-2 | 확인 | 같은 seed·clock·owner면 같은 bundle, 004·009·011이 읽는 값이 하나(`SampleRunGeneratorTest`, `SharedSampleConsistencyTest`) | - |
| 4-3 | 일부 | outbox 유지, 죽은 프로세스의 SYNCING 복구, backoff 재예약(`SyncCoordinatorTest`, `OutboxDaoTest`). SC-006 측정 테스트 `OfflineSyncLatencyTest`를 작성했다 | `OfflineSyncLatencyTest` 실행(기기 필요). 5분 실측은 아직 없음. Doze·강제 중지 지연도 미측정 |
| 4-4 | 일부 | 다른 기기에서 완료된 run을 받으면 `SYNC_RESTORE` 한 번(`ConflictMergeAndRestoreTest`), cursor 증분 수신(`RunSyncContractTest`) | 기기 두 대 |
| 4-5 | 확인 | 시작 시각이 같아도 두 run 보존, 같은 mutationId는 원래 ack·다른 body 409(`RunSyncIntegrationTest`, `SyncLedgerEmbeddedPostgresTest`, `FakeFoundationApiTest`), fixture(`SampleRunGeneratorTest`) | - |
| 4-6 | 확인 | `TIMEZONE_CHANGED`·`WEEK_BOUNDARY`·`LADDER_REPLACED`를 다시 열어도 재계산 없음(`ConflictMergeAndRestoreTest`), 달력 소속 불변(`CalendarAndTransitionTest`, `TimeFormatterTest`), 시작 snapshot 수정 409·확정 판정 덮어쓰기 거절(`RunSyncIntegrationTest`) | 기기 시간대 실제 변경 |
| 4-7 | 확인 | Key Entities에 없는 필드는 400(`RunSyncContractTest`, `RunPayloadValidatorTest`) | - |

## US5 동의

가입 동의(5-1~5-3)는 US1에서 함께 다뤘다. 설정의 철회·재동의(5-4~5-6)는 US5 머지 뒤 서버 embedded PostgreSQL 테스트와 Android Robolectric·ViewModel 테스트로 봤고, 재동의·설정 동의 화면 기기 테스트(`ConsentSettingsTest`)는 컴파일만 했다.

| # | 결과 | 확인한 것 (근거) | 못 본 것 |
| --- | --- | --- | --- |
| 5-1 | 일부 | 두 동의를 따로 보냄(`SignupViewModelTest`) | 보내지 않는 항목 설명이 화면에 보이는지. `SignupFlowTest`는 컴파일만 함 |
| 5-2 | 확인 | AI 동의 없으면 계정 미생성(`SignupIntegrationTest`), 다시 동의·가입 취소(`SignupViewModelTest`), AI 동의 없는 가입 입력은 서버에 안 보냄(`AuthRepositoryImplTest`) | - |
| 5-3 | 일부 | AI만 동의하면 동의 행 하나(`SignupIntegrationTest`) | 이후 run의 `trainingConsentId=null`. run 시작은 006 담당 |
| 5-4 | 일부 | 철회 `withdrawnAt`·`ConsentWithdrawn` 1회(`ConsentHistoryIntegrationTest`), `CONSENT_WITHDRAWN` 재생에서 철회 뒤 run 전송 불허·이전 run 참조 불변(`ConsentEnforcementTest`), offline 철회 즉시 차단(`ConsentRepositoryImplTest`) | 설정 화면에서 철회하는 기기 흐름, 피드백 유지·provider 호출 0회는 010 |
| 5-5 | 확인 | 재동의는 새 id·새 run만 참조·소급 없음(`ConsentEnforcementTest` `RECONSENTED`), run 시작 때 동의 id 복사(`ConsentRepositoryImplTest`) | - |
| 5-6 | 일부 | 새 문구 발효 시 `RECONSENT_REQUIRED`(`ConsentHistoryIntegrationTest`·`ConsentRepositoryImplTest`), 재동의 화면 동의·거절과 거절해도 진행(`ConsentViewModelTest`), 옛 버전 409(`ConsentContractTest`·`FakeFoundationApiTest`) | 앱 재실행 시 재동의 화면이 실제 기기에서 뜨는지(`ConsentSettingsTest` 컴파일만) |
| 5-7 | 미확인 | - | 010 담당 |

## US6 코치 규칙

| # | 결과 | 확인한 것 (근거) | 못 본 것 |
| --- | --- | --- | --- |
| 6-1 | 일부 | `checkCoachPhrases` 통과(phone·watch·server 사본 version·hash 일치), 서버 사본 일치(`CoachRulesTest`), 검사 규칙(`CoachPhraseRuleCheckerTest`) | 등록된 `PhraseSource`가 아직 0개라 실제 문구 검사는 한 건도 없음. 006·008·010·012가 등록한 뒤 다시 돌려야 함 |
| 6-2 | 확인 | `HIGH_HEART_RATE` 음성 기록은 안전 문구만, 질환명·원인 단정 없음(`CoachSafetyPhraseTest`) | - |
| 6-3 | 일부 | `checkSpeech` 3초 초과 실패 규칙(`CoachPhraseRuleCheckerTest`, 측정값 주입) | 실제 TTS 실측(기기 필요) |

## Phase 9 추가 검사

| task | 결과 | 내용 |
| --- | --- | --- |
| T132 | 확인 | `LogRedactionTest`: embedded PostgreSQL 16에서 가입·로그인·refresh·run 동기화·실패 요청을 돌리고 root를 DEBUG로 내린 상태에서 logback 출력과 public schema 전체 행을 훑었다. token·Google ID token·nonce·생년월일 원문·좌표가 없고, 좌표는 `runs.tracking`에만 있고, `accountHint`는 `users.account_hint` 16자로만 남는다. 이 테스트에서 소수 3자리 좌표 쌍(`37.5665, 126.978`)이 로그에서 안 지워지는 걸 찾아 `LogRedactor`를 고쳤다 |
| T133 | 컴파일만 | `LearnRunDatabaseMigrationTest`: schema 1 JSON으로 DB를 만들고 앱 builder로 열어 Room 검증을 거친다. version을 올릴 때 쓸 자리를 주석으로 둠 |
| T134 | 컴파일만 | `OfflineSyncLatencyTest`: 오프라인에서 run 3개를 끝내며 바로 보내기를 실패시켜 RETRY·backoff를 만들고, 앱 재실행을 흉내 낸 뒤 연결 복구부터 SYNCED까지를 실제 시계로 잰다. 서버 유실 0도 확인한다. Doze·강제 중지 측정 방법은 파일 주석에 적음 |
| T141 | 확인 | Jenkins(EC2, Docker socket 연결, MR !118 build #26, 최신 `dev`를 합친 상태)에서 `./gradlew spotlessCheck test`를 돌렸다. `FoundationContractTest` 8개·`FoundationSyncIntegrationTest` 9개 모두 통과(건너뜀 0). 서버 테스트 전체는 379개 중 실패 1개(`GoldenSyncAcceptanceTest`, KEEP 예약의 `selectedFirstGoal` 축 검사 문제로 별도 작업에서 고침). 처음에는 두 번째로 도는 Testcontainers 클래스가 전부 `CannotGetJdbcConnectionException`으로 실패했다. `@Container`가 컨테이너를 클래스마다 내렸다 띄우는데 Spring test context는 캐시돼 첫 컨테이너 포트를 계속 썼기 때문이다. `PostgresIntegrationTest`가 컨테이너를 JVM당 한 번만 띄우게 고쳤다 |

## T142 기기 androidTest

2026-10-28에 기기 두 대에서 001 androidTest 6종을 돌렸다.

| 기기 | 사양 |
| --- | --- |
| 에뮬레이터 | AVD `learnrun_s25plus`, Android 36, 1080×2340, 450dpi |
| 실기기 | Galaxy S24+ (SM-S926N), Android 17, 1080×2340 |

**처음 결과**

| 테스트 | 에뮬레이터 | 실기기 |
| --- | --- | --- |
| `SignupFlowTest` | 4개 중 1개 실패(`nicknameMustBeTwoToTwelveCharacters`) | 실행 불가(Espresso) |
| `PermissionFlowScreenTest` | 통과 | 실행 불가(Espresso) |
| `BatteryGuideTest` | 5개 중 1개 실패(`laterSavesSeenAndSettingsReopensGuide`) | 실행 불가(Espresso) |
| `ConsentSettingsTest` | 통과 | 실행 불가(Espresso) |
| `LearnRunDatabaseMigrationTest` | 10개 중 1개 실패(`schema1OpensWithAppBuilder`) | 10개 중 1개 실패(같은 테스트) |
| `OfflineSyncLatencyTest` | 통과 | 통과 |

**실기기 수동 확인**: `fakeDebug` 앱을 새로 빌드해 설치하고 `pm clear` 뒤 가입부터 봤다. 화면 캡처는 `/home/ssafy/.claude/jobs/047c2e00/tmp/shots/`에 있다(레포 밖).

| 확인 | 결과 | 캡처 |
| --- | --- | --- |
| 닉네임 1자 → "다음" | "닉네임은 2~12자로 정해 주세요." 표시 | `03-nickname-1char.png` |
| 닉네임 13자 → "다음" | 같은 문구 표시 | `04-nickname-13char.png` |
| 닉네임 8자 → "다음" | 생년월일 화면으로 이동 | `05-birthdate.png` |
| 19950301 → 필수 동의 → 가입하기 | 가입 뒤 온보딩 화면 | `06-consent.png`, `07-after-signup.png` |
| 설정 → 아래로 스크롤 → "기록이 끊겨요" | 배터리 안내 열림 | `09-settings-scrolled.png`, `10-battery-guide.png` |
| "나중에" → 다시 "기록이 끊겨요" | 설정으로 돌아갔다가 안내가 다시 열림 | `11-after-later.png`, `12-battery-reopen.png` |
| `am force-stop` 뒤 다시 실행 | 로그인 유지, 계정 DB를 열고 온보딩 화면 복원, `logcat -b crash` 비어 있음 | `13-relaunch.png` |

**고친 것**

- `SignupFlowTest`: 앱 문제가 아니라 테스트 문제였다. 에뮬레이터 캡처에서도 오류 문구는 보였다. 오류 문구는 `OutlinedTextField`의 `supportingText`라 입력란 node(`MergeDescendants`)에 합쳐지는데, 합친 tree(기본값)에서 태그로 찾으면 `assertIsDisplayed`가 실패했다. 합치기 전 tree(`useUnmergedTree = true`)에서 찾고, 문구 내용까지 확인하게 고쳤다.
- `BatteryGuideTest`: 테스트가 `PermissionSettingsSection`만 따로 그리는데 스크롤 부모가 없어 `performScrollTo`가 실패했다. 앱의 `PermissionSettingsRoute`도 section을 스크롤 없는 `Column`에 바로 그리므로 `performScrollTo`를 뺐다.
- `LearnRunDatabaseMigrationTest`: 앱 builder(`UserDatabaseProvider`)는 1→17 경로가 다 있었다. 테스트 안에 따로 적은 수동 migration 목록에서 011이 더한 `MIGRATION_10_11`·`11_12`·`12_13`이 빠져 1→17 경로가 끊겼다(011 커밋 `b4aba848` S011-P2-T011, `86c7ad86` S011-P2-T017, `d27fd803` S011-U1-T025는 provider에만 넣었다). 목록을 `LearnRunMigrations.ALL` 하나로 모아 provider와 테스트가 같이 쓰게 했다. 같은 회귀를 JVM에서 잡도록 `LearnRunMigrationsTest`(Robolectric, schema 1 JSON으로 만든 DB를 앱 목록으로 최신 version까지 연다)를 더했다. 목록에서 migration 하나를 빼면 이 테스트가 같은 "A migration from 1 to 17 was required but not found"로 실패하는 것도 확인했다.

**최종 결과**

| 테스트 | 에뮬레이터 | 실기기 |
| --- | --- | --- |
| `SignupFlowTest` | 4/4 통과 | 실행 불가(Espresso) |
| `PermissionFlowScreenTest` | 3/3 통과 | 실행 불가(Espresso) |
| `BatteryGuideTest` | 5/5 통과 | 실행 불가(Espresso) |
| `ConsentSettingsTest` | 6/6 통과 | 실행 불가(Espresso) |
| `LearnRunDatabaseMigrationTest` | 10/10 통과 | 10/10 통과 |
| `OfflineSyncLatencyTest` | 통과 | 통과 |

**SC-006 실측**(`OfflineSyncLatencyTest`, run 3개, 연결 복구부터 SYNCED까지, logcat `SC006`): 에뮬레이터 1092ms, 실기기 1189ms·1230ms. 고친 뒤 마지막 실행은 에뮬레이터 1133ms, 실기기 1179ms. 5분 기준 안이다.

**Doze·강제 중지 지연**: 미측정. `fakeDebug`는 서버가 앱 안의 `FakeFoundationApi`라 네트워크를 끊어도 전송이 실패하지 않아서 "연결 복구 → SYNCED" 지연을 만들 수 없다. 실제 서버로 가는 `serverDebug`(T143, 실제 OAuth 필요)에서 다음 방법으로 잰다.
- Doze: 오프라인에서 run을 끝냄 → `adb shell dumpsys deviceidle force-idle` → 비행기 모드 해제 → `adb shell dumpsys deviceidle unforce`. 해제 시각과 `adb logcat -s WM-WorkerWrapper`의 SyncWorker 실행 시각 차이, 그리고 run이 SYNCED가 된 시각을 적는다.
- 강제 중지: 오프라인에서 run을 끝냄 → `adb shell am force-stop com.learnrun` → 연결 복구. 사용자가 앱을 다시 열 때까지 WorkManager가 돌지 않으므로 재실행 시각부터 SYNCED까지를 따로 적는다.

**Android 17 Espresso**: 실기기(Android 17)에서는 Compose 테스트 4종이 시작하자마자 Espresso가 `InputManager.getInstance`를 찾지 못해 실패한다. 앱 문제가 아니라 테스트 라이브러리가 Android 17을 아직 지원하지 않아서다. 그래서 Compose 테스트는 에뮬레이터 결과로 갈음했다. Espresso·Compose UI test 버전을 올리는 작업은 따로 해야 한다.

## T143 serverDebug 실기기 확인

2026-10-28에 실기기(Galaxy S24+ SM-S926N, Android 17)에 Jenkins #356 `app-server-debug.apk`(dev `learn-run.run`)를 깔고 실제 Google 계정 `learnrun5@gmail.com`(서버 닉네임 `LRTest`)으로 돌렸다. 서버 쪽은 nginx access log와 PostgreSQL 조회로 확인했다.

| 시나리오 | 결과 | 비고 |
| --- | --- | --- |
| 로그인(1-1 일부) | 통과 | 계정 선택 → `POST /auth/google` 200 → 온보딩·권한·배터리 → 첫 측정 화면. 이미 있는 계정이라 닉네임·생년월일·동의 단계는 지나지 않았다 |
| 1-3 재설치 복원 | 일부 통과 | 앱 삭제·재설치 뒤 같은 계정 로그인 → 온보딩을 건너뛰고 권한 안내로 감. 설정에 닉네임 `LRTest`·주 3회 복원. run 목록 비교는 못 함(아래) |
| 1-4 로그아웃 | 통과 | 첫 화면으로 돌아감. `POST /auth/logout` 204, `auth_sessions.revoked_at` 기록, push device 삭제 |
| 1-5 미전송 변경 뒤 로그아웃 | 통과(run 대신 프로필 변경) | 비행기 모드에서 주간 빈도를 바꾸고 로그아웃 → "아직 올라가지 않은 기록이 있어요"와 올리고/기기에 두고/취소. 기기에 두고 로그아웃 → 같은 계정 재로그인 뒤 서버 `weekly_frequency`가 바뀐 값으로 올라감 |
| 1-7 비행기 모드 가입 | 통과 | "인터넷에 연결되어 있지 않아 가입할 수 없어요. 연결한 뒤 다시 시도해 주세요." 서버 요청 없음 |
| 4-3 오프라인 → 재실행 → 복구 | 통과(run 대신 프로필 변경) | 비행기 모드에서 주간 빈도 변경 → 앱 강제 종료·재실행 → 비행기 모드 해제 6초 뒤 `PATCH /me/profile` 200, 서버 값 일치 |
| 1-1 새 계정 가입 | 통과(서버 기록) | 같은 날 개발 서버에 실제 Google 가입 두 건(09:37, 15:32)이 있었고, 둘 다 `users` 1행과 `consent_records` `AI_FEEDBACK` 행이 같은 시각으로 생겼다. 기기 조작은 하지 않았다 |
| 1-2·1-6 | 서버 테스트로 갈음 | `SignupIntegrationTest`(만 14세 미만 422), `SessionAndDeletionIntegrationTest`(삭제 대기·session 폐기·재가입 거절)가 Jenkins에서 돈다. 1-6을 실제 계정으로 하면 30일 동안 그 계정을 못 쓴다 |
| 1-8 | T142로 갈음 | 가입 중 강제 종료 뒤 닉네임부터 다시 시작은 앱 안 흐름이라 T142 `SignupFlowTest`로 확인했다 |
| 4-4 기기 두 대 | 미확인 | |

**run 목록 복원(1-3)을 못 한 이유**: quickstart는 debug 메뉴로 `FIRST_VALID`·`MAINTENANCE`를 주입하라고 하지만, `SampleInjectorActivity`는 bundle을 만들어 요약만 보여 주고 Room에 넣지 않는다(`SampleInjectorScreen.kt`의 `TODO(T046~T054)`). 실제로 달린 run이 있어야 확인할 수 있다.

**동기화 요청이 빠진 로컬 변경**: 온라인에서 온보딩을 마치거나 설정에서 주간 빈도를 바꿔도 45초 넘게 서버로 가지 않았다. `ProfileRepositoryImpl`·`OnboardingRepositoryImpl` 등은 outbox에 쓰기만 하고 `SyncCoordinator.requestSync`를 부르지 않는다. 그래서 변경은 다음 앱 cold start(`APP_FOREGROUND`)·로그인·연결 복구·run 종료 때에야 전송된다. 백그라운드에서 돌아오는 것만으로는 보내지 않는다. 그사이 앱을 지우면 변경이 사라진다. 실제로 온보딩을 마친 뒤 앱이 지워진 계정은 서버에 `onboarding_progress` 행이 없어 재설치 뒤 온보딩을 처음부터 다시 했다. T188로 고친다.

## 어긋난 점

- **accountHint 원천 값**: T089는 "계정 생성 때 `accountHint` 원천 무작위 값 저장"인데, 구현은 원천 값을 저장하지 않고 SHA-256 앞 16자만 `users.account_hint`에 둔다(US1에서 정함, data-model 1절과 맞음). T132 검사도 이 기준이다. tasks.md T089 문구를 고쳐야 한다.
- **오류 코드가 openapi에 없음** — 해소(문서 반영): openapi `Error.error.code` 설명에 서버가 내는 코드·HTTP 상태·details 표를 넣고, endpoint마다 4xx 응답 설명과 `/auth/challenges` 429 `RATE_LIMITED`·Retry-After를 더했다. `GET /me/runs`는 cursor를 만료시키지 않아 410 대신 잘못된 cursor에 400을 낸다는 점도 적었다. 오류 코드 표는 서버 코드(`ErrorCodes`, `AuthErrorCodes`, `GlobalExceptionHandler`, `RunSyncService` 등)와 수동으로 대조했다. 둘을 자동으로 비교하는 테스트는 없다. 410·413·503은 표에 "서버 미구현"으로 따로 적었다.
- **삭제 대기 계정 오류 코드 두 개** — 해소(문서 반영): 인증이 필요한 경로는 JWT 필터의 403 `ACCOUNT_BLOCKED`, `/auth/google`은 403 `ACCOUNT_DELETION_PENDING`으로 지금 동작 그대로 openapi에 적었다. 코드는 하나로 합치지 않았다.
- **android-interfaces.md와 다른 port** — 해소(문서 반영): `PermissionStateProvider`·`ConsentRepository` signature, `DomainResult` 감싸기 규칙, `SyncReason`·`SyncPhase` 값, 코치 port·구현 위치를 실제 port에 맞췄다.
- **phraseKey 등록 위치** — 해소(문서 반영): 006·007·008 문서(미완료 task 포함)를 core:domain `PhraseSource` + `CoachPhraseSources.ALL` 등록으로 고쳤다. coach-rules.json에는 문구를 넣지 않는다.
- **009 시그니처**: `ReportResult`·`JudgementEngine` 시그니처가 009 문서와 다르다.
- **동의 id** — 해소(문서 반영): data-model 14절에 서버 id 발급, ack 때 로컬 id·아직 안 보낸 run start 참조 교체, ack 전 로컬 id를 참조한 run은 저장하되 전송 불허를 적었다.
- **quickstart `./gradlew flywayInfo`** — 해소(문서 반영): bootRun 기동 때 migration이 적용된다고 고치고 확인은 `flyway_schema_history` 조회로 바꿨다. feature 모듈 task 이름(`connectedDebugAndroidTest`)과 `checkCoachPhrases` 출력 설명도 맞췄다.
- **Robolectric SDK**: Robolectric 4.17이 SDK 37을 지원하지 않아 Robolectric 테스트는 sdk 36으로 돈다(compileSdk·targetSdk는 37).
- **CI**: GitLab 프로젝트에 runner가 0개라 CI 파이프라인은 한 번도 돌지 않았다. 위 결과는 전부 로컬 실행이다.
- **SC-006과 backoff**: 오프라인이 길면 즉시 전송이 계속 실패해 `attempts`가 쌓인다. 두 가지로 연결 복구 뒤 5분을 지킨다. (1) `ConnectivitySyncTrigger`가 기본 네트워크가 인터넷 검증을 마칠 때 연결 하나당 한 번 `CONNECTIVITY_RESTORED`를 요청하고, 이 이유와 `MANUAL`일 때만 네트워크 오류(`RETRY:OFFLINE`) 행의 backoff를 건너뛴다. (2) 네트워크 오류 backoff는 최대 4분(jitter로 2~4분)까지만 늘려, callback을 못 받아도(프로세스가 없을 때 등) 예약 작업이 연결 뒤 4분 안에 돈다. 서버 응답(429·5xx, Retry-After)으로 생긴 대기는 연결 복구에도 지키고 최대 1시간 상한도 그대로다. 연결된 채 Timeout이 반복되면 트리거가 다시 오지 않으므로 15초~4분 backoff를 지킨다(`SyncCoordinatorTest`, `ConnectivitySyncTriggerTest`). `OfflineSyncLatencyTest`는 오프라인 중 실패를 여러 번 쌓은 뒤 잰다. Doze·강제 중지에서는 WorkManager가 늦게 돌아 5분을 넘길 수 있다(따로 측정).

## 남은 확인

남은 확인은 tasks.md T137~T143(Jira 변경 Task)과 research 9절 "확인 필요" 항목으로 추적한다. EC2·에뮬레이터·실제 OAuth client가 준비되면 진행한다.

- 에뮬레이터(API 28·33·34)에서 `:feature:foundation:connectedDebugAndroidTest`, `:core:data:connectedFakeDebugAndroidTest`, `:app:connectedFakeDebugAndroidTest` 실행. Android 36 에뮬레이터·Android 17 실기기는 T142에서 확인
- ~~Docker로 Testcontainers 테스트(`FoundationContractTest`, `FoundationSyncIntegrationTest`) 실행~~ — T141에서 Jenkins로 확인(위 Phase 9 추가 검사)
- Google OAuth client를 받아 `serverDebug`로 1-1·1-3·1-6 실제 왕복 — T143에서 확인(1-1은 서버 기록, 1-2·1-6은 서버 테스트로 갈음). run 목록 복원과 4-4(기기 두 대)는 실제 run이 생긴 뒤 확인
- ~~`OfflineSyncLatencyTest` 실행~~ — T142에서 확인. Doze·강제 중지 지연은 `serverDebug`(T143)에서 측정
- ~~5-4·5-6의 기기 화면 흐름(`ConsentSettingsTest`)~~ — T142에서 에뮬레이터로 확인
