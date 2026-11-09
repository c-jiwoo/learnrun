# 002 온보딩 검증 기록

## MR !191: T083 검증 범위

MR !191은 T083의 오프라인 온보딩 동기화·복원 테스트를 보강하고 검증 결과를 기록한다. T092 구현과 완료 체크는 이미 병합된 [P2 MR !189](https://lab.ssafy.com/s15-final/S15P31E104/-/merge_requests/189)의 책임이며, 이 MR에서 다시 완료 처리하지 않는다.

기존 문서에 섞여 있던 U2·U5 결과는 각 MR의 검증 기록을 참조한다. 해당 기록은 당시 실행한 결과이며, !191에서 재실행한 결과가 아니다.

- [U2 MR !192](https://lab.ssafy.com/s15-final/S15P31E104/-/merge_requests/192): T093 프로필 목표 범위 통합 검증.
- [U5 MR !190](https://lab.ssafy.com/s15-final/S15P31E104/-/merge_requests/190): T095~T099 목표·주간 빈도 변경 검증. 분리 전 API 36 에뮬레이터의 `GoalSettingsScreenTest` 10개 통과 기록과 분리 후 미재실행 사실도 해당 MR에 있다.
- P2의 과거 66개 통과 기록은 !189에 있다. 아래 최신 T083 결과와 합산하지 않는다.

## 2026-10-27: 최신 dev 병합 후 T083 재검증

기준 dev: `6a54c215`. !191의 기존 수정 `a5b83e15`에 해당 dev를 병합한 상태에서 실행한다. 테스트 위치는 `android/core/data/src/testFake/kotlin/com/learnrun/core/data/onboarding/OnboardingOfflineSyncTest.kt`다.

```powershell
# android/에서 실행
.\gradlew.bat :core:data:testFakeDebugUnitTest --tests '*OnboardingOfflineSyncTest' --console=plain
.\gradlew.bat :core:data:ktlintCheck --console=plain
```

결과: `OnboardingOfflineSyncTest` 30개 통과, 실패 0, 오류 0, 건너뜀 0. Gradle 빌드 성공을 확인했다. 개수는 `core/data/build/test-results/testFakeDebugUnitTest/TEST-com.learnrun.core.data.onboarding.OnboardingOfflineSyncTest.xml` 기준이다.

`:core:data:ktlintCheck`도 통과했다.

### 확인하는 동작

- 네트워크 전송 없이 단계와 완료 상태를 로컬 Room·outbox에 먼저 저장한다.
- 동기화 시 profile PATCH를 onboarding PUT보다 먼저 보내고 대기 행을 비운다.
- `GET /me/profile` 응답과 Room `userProfile`을 각각 도메인 모델로 변환해 전체 값을 비교한다. 경험·러닝 답변·축·목표·주간 빈도뿐 아니라 프로필의 나머지 필드도 비교에 포함한다. `revision`·`updatedAt`도 각각 비교한다.
- `GET /me/onboarding`의 진행 상태와 Room 값, `revision`·`updatedAt`이 같은지 확인한다.
- fake 서버 상태를 유지하고 빈 계정 DB를 다시 연 뒤 완료 상태가 복원되고 `resumeStep()`이 null인지 확인한다.

### 검증 한계와 남은 작업

JVM·Robolectric(API 36), in-memory Room, `FakeFoundationApi`·`FakeOnboardingApi`로 검증한다. 실제 기기의 비행기 모드 전환, 앱 삭제·재설치, 로그인 후 화면 이동, 실행 중인 서버와의 통신은 검증하지 않는다. 빈 DB에서 완료 상태가 복원되는 테스트를 실제 재설치 후 온보딩 화면 미표시까지 확인한 것으로 해석하지 않는다.

T083 체크는 위 자동 테스트 범위의 완료를 뜻한다. quickstart 6-3·6-4의 실제 기기·실서버·화면 시나리오까지 완료했다는 뜻은 아니다. 이 검증은 전체 quickstart 실행(T089)에 남아 있으며 T089는 미완료로 유지한다. T085·T086·T088도 이 MR의 완료 범위에 포함하지 않는다.

온보딩 API는 현재 `changeSeq`를 내려주지 않는다. `revision`·`updatedAt`을 반영하고 `changeSeq`는 null로 유지하며, 확장 응답에 `changeSeq`가 있으면 저장하는 경로는 늦은 ack 테스트에서 확인한다.

## 2026-10-28: 실제 011·012·013 연결(T085·T086)

기준 dev: `8bac2a81`(!191 병합 포함). 아래 검증은 해당 dev에 이번 후속 작업을 반영한 상태에서 실행하며, 앞의 T083 실행 결과와 합산하지 않는다.

- 011 체중 저장은 기존 실제 `WeightRecordRepositoryImpl` 바인딩을 쓴다. 실제 저장소로 체중 기록·프로필·진행 상태 동시 저장과 실패 시 전체 롤백을 검사한다.
- 앱 온보딩 알림 slot의 기본값을 기존 012 `RunReminderPrompt`로 연결한다. 012가 설정을 저장한 뒤 002의 완료 콜백을 부른다. feature 모듈 사이 참조는 추가하지 않았다.
- 013의 `HealthConnectWeightReader`를 온보딩 `HealthWeightReader`로 연결한다. 체중 읽기 권한을 먼저 확인하고 초기 조회 기간(최근 30일)의 최신 기록을 기본값으로 전달한다. 원본 시간대가 없으면 기기 시간대를 쓰며, 읽기 오류는 수동 입력으로 이어 간다. 동기화 토큰과 체중 기록·프로필은 변경하지 않는다.
- 기존 알림 컴포넌트의 배치·디자인은 바꾸지 않았다. Figma 노드 210:2와 spec 문구 차이는 `docs/design/screens.md`의 기존 메모를 따른다.

### 실행 결과

2026-10-28 KST에 실행했다. 아래 결과의 JUnit XML 시작 시각은 08:56:59~09:04:46이다. 모든 묶음의 실패·오류·건너뜀은 0개다.

| 범위 | 통과 |
| --- | ---: |
| `core/domain` 온보딩 | 126 |
| `feature/onboarding` JVM | 25 |
| `core/data` 온보딩·체중 저장 `fakeDebug` | 73 |
| `core/data` 온보딩·체중 저장 `serverDebug` | 43 |
| 앱 알림 실제 저장소 통합 3개·온보딩 gate 7개 `fakeDebug` | 10 |
| 같은 앱 통합 테스트 `serverDebug` | 10 |
| 서버 `com.learnrun.onboarding.*` | 112 |

Android 명령은 의존성을 준비한 뒤 `--offline`을 붙여 실행했다. 아래 범위를 묶어 실행했으며, 앱의 양쪽 variant에서 Hilt 컴파일도 통과했다.

```powershell
# android/
.\gradlew.bat :core:domain:test --tests 'com.learnrun.core.domain.onboarding.*' :feature:onboarding:testDebugUnitTest --offline --console=plain
.\gradlew.bat :core:data:testFakeDebugUnitTest --tests '*Onboarding*Test' --tests '*WeightGoalSaveTest' --offline --console=plain
.\gradlew.bat :core:data:testServerDebugUnitTest --tests '*Onboarding*Test' --tests '*WeightGoalSaveTest' --offline --console=plain
.\gradlew.bat :app:testFakeDebugUnitTest --tests '*OnboardingExternalIntegrationTest' --tests '*OnboardingGateNavigationTest' --offline --console=plain
.\gradlew.bat :app:testServerDebugUnitTest --tests '*OnboardingExternalIntegrationTest' --tests '*OnboardingGateNavigationTest' --offline --console=plain
.\gradlew.bat :core:data:ktlintCheck :app:ktlintCheck :feature:onboarding:ktlintCheck --offline --console=plain
# server/
.\gradlew.bat test --tests 'com.learnrun.onboarding.*' --console=plain
```

세 모듈의 `ktlintCheck`도 통과했다. 통과 개수는 각 모듈 `build/test-results/<task>/TEST-*.xml`에서 집계했다.

### 2026-10-29 재실행(MR !295 리뷰 반영 후)

기준: `origin/dev` `b24a3006b`를 p8 브랜치에 merge한 `624925786`에, 하단 고정 CTA 클릭 수정(`c323ad59e`)과 리뷰 반영 커밋(`23d132a79`)을 올린 상태. 2026-10-29 KST, WSL(Linux)에서 실행했다. JUnit XML 시작 시각은 11:47:26~11:51:51이고 실패·오류·건너뜀은 0개다.

```bash
# android/
./gradlew --max-workers=4 -Pkotlin.daemon.jvmargs=-Xmx3g :app:ktlintCheck :app:testFakeDebugUnitTest :core:data:testFakeDebugUnitTest --console=plain
```

| 범위 | 통과 |
| --- | ---: |
| `:app:testFakeDebugUnitTest` 전체 | 241 |
| 그중 `OnboardingExternalIntegrationTest`·`OnboardingGateNavigationTest` | 11 |
| `:core:data:testFakeDebugUnitTest` 전체 | 1118 |
| 그중 `*Onboarding*Test`·`WeightGoalSaveTest` | 73 |

`:app:ktlintCheck`도 통과했다. 이번에는 위 명령만 다시 돌렸다. `core/domain`·`feature/onboarding`·`serverDebug` variant·서버 테스트는 다시 돌리지 않았으므로 위 2026-10-28 결과가 마지막 실행 결과다.

T086의 앱 연결 검증은 `app/src/test/.../OnboardingExternalIntegrationTest.kt`에 뒀다. CI에서 양쪽 variant를 반복 실행하기 위해 JVM·Robolectric으로 실제 002·012 저장소와 Room·Compose·내비게이션을 연결했다. ViewModel에 넣은 19:00과 매일 요일로 한 번 저장, 알림 권한 거절 후 완료, 건너뛰기 때 저장 없음, 요일 미선택 때 미완료를 확인한다. 시간 선택 대화상자는 거치지 않으며, 012 기본 시간(오전 7시)은 `feature/engagement` `RunReminderPromptTest`가 본다. 다음·건너뛰기는 터치(`performClick`)로 누른다. 로그인 상태에서 게이트가 띄우는 "온보딩을 마쳐요" 스낵바가 하단 CTA 자리를 덮어 터치를 가로채므로, 스낵바가 사라진 뒤 누른다. 실제 011 체중 저장·후속 쓰기 실패 시 전체 롤백은 `core/data/src/test/.../WeightGoalSaveTest.kt`가 검증한다.

### 문구 검토(T088)

`feature/onboarding/src/main/res/values/strings.xml`의 문자열 80개와 `WeightGoalSection`의 표시 경로를 확인했다. 체중 입력·목표·기간·범위 오류는 입력 안내이고, 경고는 "무리한 목표일 수 있어요. 그대로 저장하려면 한 번 더 눌러 주세요"로 돼 있다. 식단·섭취 칼로리 질문과 의료·영양 진단 표현은 없어 사용자 문구를 바꾸지 않았다(FR-013). 체중 목표 화면은 후속 설계 전까지 연결하지 않는다(T068·T079).

### 남은 전체 검증(T089)

실제 기기의 비행기 모드 전환·앱 재설치·실행 중인 서버와의 통신, Health Connect 실기기 권한과 기록 조회, OS 알림 발송, 알림 단계 건너뛰기 링크 터치(게이트 스낵바가 떠 있을 때 포함)는 이번 JVM 통합 검증 범위 밖이다. T068·T079의 체중 목표 화면은 설계 대기 상태다. 자동 테스트 성공을 이 시나리오들의 성공으로 처리하지 않으며 T089는 미완료로 유지한다.

## 2026-10-30: T089 quickstart 전체 실행

기준 dev `4b880c144`(!295·!293 포함). 에뮬레이터 `learnrun_s25plus`(API 36, Google Play 이미지, `-gpu host`). fakeDebug와 serverDebug를 같은 에뮬레이터에서 돌렸다. serverDebug는 개발 서버 대신 로컬 서버(같은 커밋을 Docker `eclipse-temurin:21-jdk`에서 `bootJar`, PostgreSQL 16 컨테이너, `--spring.profiles.active=local`, fake feedback provider)에 `-Plearnrun.apiBaseUrl=http://10.0.2.2:8080/api/v1/`로 붙였다. 확인 일시 2026-10-30 09:05~10:00 KST.

serverDebug 로그인: 에뮬레이터에 Google 계정이 없어 실제 Google 로그인을 못 했다. `scripts/dev_token.py`로 로컬 DB에 테스트 사용자(동의 포함, 프로필 빈 상태)와 세션을 만들고, 커밋하지 않은 임시 계측 테스트로 그 access 토큰을 앱 `TokenStore`(Keystore 암호화)에 넣어 로그인 상태를 만들었다. 가입 화면(닉네임·생년월일·동의)은 fakeDebug에서만 거쳤다. 서버 값은 로컬 psql로 확인했다.

### 자동 테스트

| 범위 | 통과 | 실패 | 건너뜀 |
| --- | ---: | ---: | ---: |
| core/domain 온보딩(`com.learnrun.core.domain.onboarding.*`, GoalInput 포함) | 126 | 0 | 0 |
| core/data 온보딩·체중 fakeDebug(`*Onboarding*`, `*WeightGoalSaveTest`) | 75 | 0 | 0 |
| app 통합 fakeDebug / serverDebug(`*OnboardingExternalIntegrationTest`, `*OnboardingGateNavigationTest`) | 11 / 11 | 0 / 0 | 0 / 0 |
| feature/onboarding `connectedDebugAndroidTest`(API 36, `am instrument`) | 16 | 26 | 0 |
| 서버 `com.learnrun.onboarding.*`(GoalInput* 71개 포함) | 113 | 0 | 0 |
| SC-004 GoalInput 앱·서버 | 앱은 위 core/domain에 포함, 서버 `GoalInput*` 71 | 0 | 0 |

- Gradle은 Windows 에뮬레이터를 직접 못 봐서 `:feature:onboarding:assembleDebugAndroidTest`로 만든 APK를 설치하고 `am instrument -w -r com.learnrun.feature.onboarding.test/androidx.test.runner.AndroidJUnitRunner`로 돌렸다.
- 서버 테스트는 WSL에 Docker 소켓이 없어 Docker 컨테이너(비 root 사용자, 호스트 docker.sock)에서 `./gradlew test --tests 'com.learnrun.onboarding.*'`로 돌렸다. root로 돌리면 `EmbeddedPostgresSupport`의 initdb가 실패해 75건이 오류로 나온다(환경 문제, 코드 실패 아님).
- 계측 테스트 실패 26건
  - 24건: 하단 고정 CTA(`다음`·`저장` 등)에 `performScrollTo()`를 불러 `Semantic Node has no parent layout with a Scroll SemanticsAction`로 실패한다. `ExperienceFlowTest` 4, `GoalScreenTest` 7, `GoalSettingsScreenTest` 8, `WeightGoalScreenTest` 4, `FrequencyAndReminderTest` 1. 버튼이 스크롤 영역 밖 하단 고정으로 바뀐 뒤 계측 테스트를 고치지 않은 것으로 보인다.
  - `GoalScreenTest#settingsShowSavedGoal`: `settings_goal_axis` 노드에서 '이어 달리는 시간' 텍스트를 찾지 못한다.
  - `GoalSettingsScreenTest#showsCurrentValuesAndMondayNotice`: '시간' 부분 문자열을 찾지 못한다.

### 시나리오

| # | fakeDebug | serverDebug(로컬 서버) | 보류 사유·메모 |
| --- | --- | --- | --- |
| 1-1 | 통과 | 통과 | "달려 본 적 있어요?"와 세 선택지 |
| 1-2 | 통과 | - | "꾸준히 달려요" 뒤 다섯 선택지, "잘 모르겠어요" 없음 |
| 1-3 | 통과 | 통과 | `continuous_run_answer_minutes=0`, `run_answer_choice=UNKNOWN`(서버 `onboarding_progress`도 UNKNOWN) |
| 1-4 | 통과 | 통과 | 경험·답 저장 후 목표 화면 |
| 1-5 | 통과 | - | "하나를 골라야 다음으로 넘어갈 수 있어요" |
| 2-1 | 통과 | 통과 | NEW·PAST → 시간(기본 추천), CURRENT → 거리 |
| 2-2 | 통과 | 통과 | 5·125분 "10~120분 사이", 12분 "5분 단위" 안내로 저장 안 됨. 빈 값 저장 `goal=null`, 30분 저장(serverDebug 서버 `goal={"axis":"DURATION","durationMs":1800000}`) |
| 2-3 | 부분 | 통과 | 온보딩 거리 프리셋은 동작. serverDebug에서 10km 프리셋 저장 → 서버 `distanceMeters=10000.0`. 하프(21097.5) 저장은 따로 하지 않았다. 설정 화면 거리 목표에는 프리셋이 없고 스테퍼만 있다 |
| 2-4 | 통과 | - | RECORD 5km·목표 기록 비움 → `target_distance_meters=5000`, `goal_target_time_ms=null`. 거리 없이 다음 → "기록 줄이기는 목표 거리를 꼭 정해 주세요" |
| 2-5 | 통과 | - | 9:00·80:00 → "1km당 2~15분" 안내, 30:00 저장(`goal_target_time_ms=1800000`) |
| 2-6 | 통과 | - | 0.3·50km "1~42km 사이", 5.3km "0.5km 단위" 안내, 반올림 제안 없음 |
| 2-7 | 부분 | - | WEIGHT 저장 뒤 설정 요약 "체중 줄이기 · 목표 60kg"으로 일치. 설정에서 DISTANCE·목표 없음으로 저장하면 운동 목표 요약 칸이 비고, 편집 화면 스테퍼는 "1 km"를 보이지만 저장 값은 `goal=null`이다(아래 발견 사항) |
| 3-1 | 실패 | - | 기본값 NEW·PAST 2 / CURRENT 3은 맞다. 설명이 "처음이라면 3번을 권해요. 몸이 회복할 날이 하루씩 끼어요."로 고정이라 NEW 기본값 2와 어긋난다(quickstart 기대 "일주일에 몇 번 달릴지 정해요") |
| 3-2 | 통과 | - | 2에서 −, 5에서 + 눌러도 값 유지, 버튼 비활성 표시 |
| 3-3 | 통과 | 통과 | fakeDebug 4로 저장 → `weekly_frequency=4`, `notification_days=[]`, 알림 안내로 이동. serverDebug는 3으로 저장해 서버 `weekly_frequency=3` |
| 3-4 | 통과 | 실패 | 건너뛰기 → `reminder_outcome=SKIPPED`, `completed_at` 기록, `notification_settings.enabled=0`, 다음 화면 권한 설명 → 배터리 안내 → 측정 모드 시작 화면(첫 측정 안내 카드). serverDebug에서 앱을 다시 열어 게이트 스낵바 "온보딩을 마쳐요"가 떠 있는 동안 "건너뛰기"를 터치하면 2회 모두 넘어가지 않았다(스낵바가 링크를 완전히 가린다). 스낵바가 사라진 뒤에는 넘어간다 |
| 3-5 | 통과 | - | 초깃값 오전 7:00. 켬·오후 7:00·매일 → `notification_time=19:00`, `notification_days=[1..7]`, `reminder_outcome=ENABLED`, 주간 빈도 2와 무관 |
| 3-6 | 통과 | - | 켬·요일 없음에서 "켜려면 요일을 하루 이상 골라 주세요", 다음을 눌러도 진행 안 됨. 끈 채 다음은 SKIPPED로 완료 |
| 3-7 | 통과 | - | 알림 권한을 회수하고 켬·매일 → OS 권한 창에서 거절 → 온보딩 완료(`ENABLED`, 완료) |
| 4-1 | 통과 | - | 체중 70 저장 → `weight_records` 70.0 `MANUAL/ONBOARDING` 한 건, 프로필 `current_weight_kg=70.0` |
| 4-2 | 통과 | - | 빈 값 "현재 체중을 넣어 주세요", 29.9 "30~200kg 사이", 70.05 "0.1kg 단위" |
| 4-3 | 보류 | - | 에뮬레이터에서 fake `HealthWeightReader` 값을 넣을 방법이 없다. 자동 테스트(`WeightGoalScreenTest`, 위 계측 실패에 포함)로만 본다 |
| 4-4 | 통과 | - | 현재 70·목표 72 → "목표 체중은 현재 체중보다 작아야 해요" |
| 4-5 | 통과 | - | 70→60·4주 → "무리한 목표일 수 있어요…" 한 번, 다시 누르면 저장(`goal_target_weight_kg=60`, `goal_period_weeks=4`) |
| 4-6 | 통과 | - | 설정에서 현재 70·목표 65·기간 비움 저장 → `goal_axis=WEIGHT`, `goal_target_weight_kg=65`, `goal_period_weeks=null` |
| 4-7 | 부분 | - | WEIGHT 프로필로 완료 후 측정 시작 화면에 "목표에 거리·시간이 없어 목표 도달 조건 없이 안전 상한까지 재요". 측정·사다리 생성까지는 돌리지 않았다. 현재 체중 없는 WEIGHT 완료 시도는 하지 않았다 |
| 4-8 | 통과 | - | 체중 화면·경고 문구에 식단·섭취 칼로리·진단 표현 없음 |
| 5-1 | 통과 | - | `FIRST_VALID` 샘플 공간: "목표는 바로 바뀌고, 주간 빈도는 다음 주 월요일(11월 2일)부터 적용돼요." |
| 5-2 | 통과 | - | 같은 공간에서 RECORD → DURATION 저장 → 프로필 즉시 변경, AXIS·GOAL 예약 없음 |
| 5-3 | 부분 | - | 5-2 뒤 run 수 1건 그대로. XP·사다리 처리는 004 범위라 보지 않았다 |
| 5-4 | 통과 | - | 3 → 4 저장 → `goal_change_reservations` `WEEKLY_FREQUENCY 3→4 PENDING`, 프로필 3 유지. 예약 `effective_on`은 샘플 시계 기준 2026-10-26으로, 화면 문구(11월 2일, 실제 시계)와 다르다 |
| 5-5 | 통과 | - | stage 없는 계정에서 WEIGHT → DISTANCE 저장 → 프로필 즉시, 예약 0건, 스테이지 잠금 유지 |
| 5-6 | 부분 | - | 체중 없는 계정에서 WEIGHT 저장 시 "현재 체중을 넣어 주세요" 먼저, 체중 넣으면 `addManual(GOAL_CHANGE)` 한 건과 프로필 반영, 요약 "체중 줄이기 · 목표 65kg". 사다리 있는 계정의 GOAL_CHANGE 교체는 보지 않았다 |
| 5-7 | 통과 | - | 4 예약 뒤 5로 재변경 → 이전 CANCELLED + 새 PENDING, 다시 3으로 저장 → 모두 CANCELLED, 프로필 3 유지 |
| 5-8 | 자동 대체 | - | 고정 시각을 정할 debug Clock이 없다(C6). `ProfileGoalChange` 자동 테스트로 대체 |
| 5-9 | 보류 | 보류 | 로컬 서버에 stage 있는 계정을 만들지 못했다(아래 010 기록의 동기화 막힘). 서버 통합 테스트(`com.learnrun.onboarding.*` 113건 통과)로 대체 |
| 5-10 | 보류 | - | RECORD 5km 측정이 있는 샘플 계정을 만들지 못했다 |
| 6-1 | 통과 | - | 목표 저장 직후 강제 종료 → 재실행 시 주간 빈도 화면(값 3)부터 |
| 6-2 | 보류 | - | 온보딩 미완료면 앱이 바로 온보딩 화면으로 가서 홈·시작 화면으로 들어갈 경로를 찾지 못했다. 게이트 스낵바 "온보딩을 마쳐요"는 확인 |
| 6-3 | - | 통과 | 비행기 모드로 경험~알림 건너뛰기까지 완료 → Room에 CURRENT·30·DISTANCE 10km·주 3·SKIPPED·완료, 서버는 빈 값. 복구 1분 뒤 서버 `user_profiles`·`onboarding_progress` 값이 Room과 같다 |
| 6-4 | - | 통과 | 완료 계정 앱 삭제 → 재설치 → 같은 사용자 세션 주입 → 온보딩 없이 001 권한 안내로 이동 |
| 6-5 | - | 통과 | `dev_token.py` 새 사용자로 `PUT /me/onboarding {lastSavedStep: COMPLETED}` → 422 `ONBOARDING_INCOMPLETE`(`details.field=experience`) |

SC-001 참고: serverDebug 첫 계정은 서버 `started_at` 00:49:30 → `completed_at` 00:50:56(UTC), 약 1분 26초.

### 발견 사항

- 3-4: 앱을 다시 연 직후 알림 단계에서 게이트 스낵바가 "건너뛰기" 링크를 덮어 터치가 먹지 않는다. T086 JVM 테스트는 스낵바가 사라진 뒤 누르도록 맞췄으므로 이 상황은 자동 테스트가 잡지 못한다.
- 3-1: 주간 빈도 설명 문구가 기본값과 관계없이 "처음이라면 3번을 권해요"다. S15P31E104-408에서 spec US3 AS1대로 "일주일에 몇 번 달릴지 정해요."로 고쳤다(`FrequencyDescriptionTest`). 기기 재확인 전이라 위 표의 결과는 그대로 둔다.
- 2-7: 설정에서 거리 축을 목표 없이 저장하면 요약이 비고 편집 화면은 "1 km"를 보인다.
- 계측 테스트 26건 실패(위 자동 테스트 절).
- 측정 모드 시작 화면의 "뒤로" 버튼(온보딩 직후)은 눌러도 이동하지 않는다. 시스템 뒤로는 앱을 닫는다.

T089는 실패 항목이 있어 미완료로 둔다.

## 2026-11-02: T089 재실행

2026-10-30 실패 뒤 고친 MR(!353 계측 테스트 정비, !354 설정 목표 없음 표시, !355 알림 단계 건너뛰기 가림)이 들어간 dev에서 다시 돌렸다.

### 자동 테스트

같은 날 오전 재실행에서 `feature/onboarding` 계측 테스트 42건이 모두 통과(실패 0)했고, 나머지 자동 테스트(core/domain·core/data·app 통합·서버 `com.learnrun.onboarding.*`)도 통과했다. 이번 절에서는 다시 돌리지 않았다.

### 시나리오(fakeDebug)

- 기준 dev `56a33d71f`(2026-11-02 14:16 KST). WSL에서 `./gradlew :app:assembleFakeDebug :app:assembleServerDebug -Plearnrun.apiBaseUrl=http://10.0.2.2:8080/api/v1/ --max-workers=2`로 빌드했다.
- 기기: 에뮬레이터 `learnrun_s25plus`(API 36, `-gpu host -dns-server 8.8.8.8,1.1.1.1 -memory 4096`). `pm clear com.learnrun.fake` 뒤 새 계정으로 가입했다. 값은 `run-as`로 꺼낸 Room DB를 sqlite로 봤다.
- 확인 일시 2026-11-02 14:40~15:20 KST.
- 흐름: 꾸준히 달려요(CURRENT)·20~30분 → 거리 하프 저장 → 목표 화면으로 돌아가 시간·체중 검사 → 체중(현재 70·목표 60·4주) 저장 → 주 4회 → 알림 건너뛰기 → 권한·배터리 → 첫 측정(에뮬레이터 위치를 초당 약 2.8m씩 옮겨 4분 20초) → 시작 스테이지 → 설정 변경.

| # | 결과 | 메모 |
| --- | --- | --- |
| 1-1 | 통과 | "달려 본 적 있어요?"와 세 선택지 |
| 1-2 | 통과 | "꾸준히 달려요" 뒤 다섯 선택지, "잘 모르겠어요" 없음 |
| 1-4 | 통과 | `experience=CURRENT`, `continuous_run_answer_minutes=20`, `run_answer_choice=FROM_20_TO_30`, 목표 화면으로 이동 |
| 1-5 | 통과 | 답 없이 다음 → "하나를 골라야 다음으로 넘어갈 수 있어요" |
| 2-1 | 통과(CURRENT) | CURRENT → 거리에 "기본 추천". NEW·PAST는 이번에 다시 보지 않았다 |
| 2-2 | 통과 | 125·5분 "이어 달리는 시간은 10~120분 사이로 넣어 주세요", 12분 "5분 단위로 넣어 주세요", 저장 안 됨 |
| 2-3 | 통과 | 하프 프리셋 저장 → `goal_axis=DISTANCE`, `goal_distance_meters=21097.5` |
| 2-7 | 통과 | 설정 요약 "체중 줄이기 · 목표 60kg"(WEIGHT 저장 뒤), 거리 축을 목표 없이 저장하면 편집 화면 스테퍼 "목표 없음", 요약 "달리는 거리 · 목표 없음"(!354 확인) |
| 3-1 | 실패 | CURRENT 기본값 3은 맞다. 설명은 여전히 "처음이라면 3번을 권해요. 몸이 회복할 날이 하루씩 끼어요."로 고정이다. 같은 날 005 재실행 때 만든 PAST 계정은 기본값 2인데도 같은 문구였다(quickstart 기대 "일주일에 몇 번 달릴지 정해요"). !385 뒤 재확인에서 통과(아래 "3-1 재확인") |
| 3-2 | 통과 | 2에서 "한 번 줄이기", 5에서 "한 번 늘리기" 비활성, 값 유지 |
| 3-3 | 통과 | 4로 저장 → `weekly_frequency=4`, `notification_days=[]`, 알림 안내로 이동 |
| 3-4 | 통과 | 알림 단계에서 앱 강제 종료 → 다시 열어 화면이 뜬 직후 "건너뛰기" 터치 → 바로 다음 화면. `reminder_outcome=SKIPPED`, 완료 시각 기록, `notification_settings.enabled=0`. 다음 화면 순서 권한 설명 → 배경 위치 안내 → 알림 권한 → 배터리 안내 → 측정 모드 시작 화면. 이번 fakeDebug에서는 게이트 스낵바가 보이지 않아 가림 상황 자체가 재현되지 않았다(serverDebug 아래 참고) |
| 3-5 | 일부 | 시간 선택기 초깃값 오전 7:00만 봤다 |
| 4-1 | 통과 | 현재 70 저장 → `weight_records` 70.0 `MANUAL/ONBOARDING` 한 건, 프로필 `current_weight_kg=70.0` |
| 4-2 | 통과 | 빈 값 "현재 체중을 넣어 주세요", 29.9 "체중은 30~200kg 사이로 넣어 주세요", 70.05 "체중은 0.1kg 단위로 넣어 주세요" |
| 4-4 | 통과 | 현재 70·목표 72 → "목표 체중은 현재 체중보다 작아야 해요" |
| 4-5 | 통과 | 70→60·4주 → "무리한 목표일 수 있어요. 그대로 저장하려면 한 번 더 눌러 주세요", 다시 누르면 저장(`goal_target_weight_kg=60`, `goal_period_weeks=4`) |
| 4-7 | 통과(현재 체중 있는 경우) | WEIGHT 프로필로 완료 → 측정 시작 화면 "목표에 거리·시간이 없어 목표 도달 조건 없이 안전 상한까지 재요". 측정 run `goal_snapshot_goal_axis=null`. 4분 20초 측정 뒤 "스테이지 1 · 3분 이어 달리기" 추천 → 시작하면 `stage_ladders.axis=DURATION`, `first_stage_goal_duration_ms=180000`, 홈 "현재 스테이지 1 · 3분". 현재 체중 없는 WEIGHT 완료 시도는 하지 않았다 |
| 5-1 | 통과 | stage가 생긴 계정의 설정 주간 빈도: "바꾼 주간 빈도는 다음 주 월요일(11월 9일)부터 적용돼요." |
| 5-2 | 통과 | WEIGHT → 시간 30분 저장 → 프로필 즉시 `DURATION`·1800000, `goal_change_reservations` 0건 |
| 5-4 | 통과 | 4 → 5 저장 → `WEEKLY_FREQUENCY 4→5 PENDING`, `effective_on=2026-11-09`(화면 문구와 같음), 프로필 4 유지 |
| 5-7 | 통과 | 3으로 다시 바꾸면 4→5 `CANCELLED` + 4→3 `PENDING`, 다시 4로 저장하면 모두 `CANCELLED`, 프로필 4 유지 |
| 6-1 | 통과(알림 단계) | 알림 단계에서 강제 종료 → 다시 열면 알림 단계부터, 앞 단계 값 유지 |

이번에 다시 보지 않은 행(1-3·2-4~2-6·3-6·3-7·4-3·4-6·4-8·5-3·5-5·5-6·5-8~5-10·6-2)은 2026-10-30 결과를 그대로 둔다.

같이 확인한 것: 온보딩 직후 측정 모드 시작 화면의 "뒤로" 버튼이 이제 스테이지 잠금 홈으로 간다(2026-10-30 발견 사항 해소).

### 시나리오(serverDebug, 로컬 서버)

- 같은 커밋의 serverDebug(`-Plearnrun.apiBaseUrl=http://10.0.2.2:8080/api/v1/`)를 로컬 서버 컨테이너(2026-10-30과 같은 구성)에 붙였다. 확인 일시 2026-11-02 15:00~15:20 KST.
- 로그인: 에뮬레이터에 Google 계정이 없어 2026-10-30과 같이 `scripts/dev_token.py`(로컬 DB, `--ttl-minutes 1440`)로 사용자·세션을 만들고, 커밋하지 않은 임시 계측 테스트로 access 토큰을 앱 `TokenStore`에 넣었다. 임시 파일은 끝난 뒤 지웠다. 서버 값은 `docker exec lr-verif-pg psql`로 봤다.

| # | 결과 | 메모 |
| --- | --- | --- |
| 1-1 | 통과 | 새 사용자 첫 화면 "달려 본 적 있어요?" |
| 1-3 | 통과 | 처음 달려요 → "잘 모르겠어요"(목록 아래로 스크롤) → Room·서버 `experience=NEW`, `continuous_run_answer_minutes=0`, `run_answer_choice=UNKNOWN` |
| 2-1 | 통과(NEW·PAST) | NEW·PAST 모두 시간에 "기본 추천" |
| 3-1 | 실패 | NEW·PAST 기본값 2인데 설명이 "처음이라면 3번을 권해요. 몸이 회복할 날이 하루씩 끼어요."(fakeDebug와 같음). !385 뒤 fakeDebug 재확인에서 통과(아래 "3-1 재확인"), serverDebug는 다시 보지 않음(문구는 서버 값과 무관한 화면 리소스) |
| 3-3 | 통과 | 3으로 저장 → 서버 `weekly_frequency=3` |
| 3-4 | 통과(serverDebug) | 알림 단계에서 강제 종료 → 다시 열면 게이트 스낵바 "온보딩을 마쳐요"가 이제 화면 위쪽에 뜨고, 떠 있는 동안 아래 "건너뛰기"를 누르면 바로 권한 안내로 넘어간다(2026-10-30 실패 해소, !355 확인). 서버 `reminder_outcome=SKIPPED`, `completed_at` 기록 |
| 4-1 | 통과 | WEIGHT·현재 70 → 서버 `user_profiles.axis=WEIGHT`, `goal=null`, `current_weight_kg=70.00`, `weight_records` 70 `MANUAL/ONBOARDING` 한 건 |
| 4-7 | 일부 | WEIGHT 프로필 측정 모드 시작 화면 "목표에 거리·시간이 없어 목표 도달 조건 없이 안전 상한까지 재요". 측정은 30초만 달려 "측정이 인정되지 않았어요"로 끝냈고, 사다리 생성은 fakeDebug에서 봤다 |
| 6-3 | 일부(온보딩 값 통과, 알림 값 유실) | 비행기 모드로 경험(가끔·10~20분)~목표(시간 30분)~주 3회~알림 켬·매일 07:00까지 완료 → Room에 모두 저장, 서버는 빈 값. 복구 1분 뒤 서버 `user_profiles`(PAST·10·DURATION·`{"axis":"DURATION","durationMs":1800000}`·3)와 `onboarding_progress`(COMPLETED·FROM_10_TO_20·ENABLED·완료)가 Room과 같다. 다만 알림 설정은 복구 직후 `PUT /me/notification-settings`가 422로 거절되고, 앱이 Room 알림을 꺼짐(`notification_settings.enabled=0`, 프로필 `notification_time=null`, `notification_days=[]`)으로 되돌렸다(아래 발견 사항) |
| 6-4 | 통과 | 완료 계정(4-1 사용자) 앱 삭제 → 재설치 → 같은 사용자 새 세션 주입 → 온보딩 없이 001 권한 안내로 이동 |

### 발견 사항(2026-11-02 재실행 당시, 이 MR에서는 고치지 않음)

- 3-1: 주간 빈도 설명이 기본값과 관계없이 "처음이라면 3번을 권해요"다(2026-10-30과 같음, 아직 고쳐지지 않았다). Bug S15P31E104-408(!385)로 고쳐졌고 아래 재확인에서 통과했다.
- 6-3 알림: 로컬 서버 `push_devices`에 이 에뮬레이터의 기기 행이 없고, 서버 `NotificationSettingsService`는 알림을 켤 때 기기 id가 없으면 `DEVICE_REQUIRED`(422)로 막는다. 422 본문은 로그에 남지 않아 오류 코드는 추정이다. 결과적으로 온보딩에서 켠 알림이 서버 거절 뒤 아무 안내 없이 꺼진다. 에뮬레이터에서 push 기기 등록이 안 되는 환경 문제일 수 있어 실기기에서 다시 봐야 한다(012 범위). FR-026 기준으로는 실패다. 오류 코드와 상관없이 서버 거절 뒤 안내 없이 끄는 앱 동작 자체가 결함일 수 있으므로, 012 실기기 검증(T076·T077) 때 422 본문을 확인하고 재현되면 Bug로 만든다(인수 실기기 목록에 등록). 그전까지 T089 미완료 사유에 넣는다.
  - 2026-11-03 원인 확인(Bug S15P31E104-418): `DEVICE_REQUIRED`가 아니다. 앱은 알림을 켤 때 이 기기 id를 항상 같이 저장한다. 복구 때 001 profile 변경이 먼저 올라가고, `SyncCoordinatorImpl.ackProfile`이 서버 프로필(알림 시간 null·요일 빈 값)로 Room 프로필을 덮어쓴다. 이어서 012가 켜짐·시간 없음으로 보내 서버가 `TIME_REQUIRED`(422)로 거절했다. 재현 테스트 `NotificationSettingsOfflineSyncTest`가 수정 전에 실패한다. -418에서 012가 보내지 않은 알림 시간·요일은 서버 프로필로 덮지 않게 고쳤다. 실기기 6-3 재검증은 아직 가입하지 않은 Google 계정이 있어야 해서 남겨 둔다.

### 3-1 재확인(!385 머지 뒤)

- 기준 dev `fe95857d6`(Bug S15P31E104-408 !385 포함). WSL에서 `./gradlew :app:assembleFakeDebug --max-workers=2`로 빌드했다.
- 기기: 에뮬레이터 `learnrun_s25plus`(`-gpu host -dns-server 8.8.8.8,1.1.1.1 -no-snapshot-load`). 경험마다 `pm clear com.learnrun.fake` 뒤 새 계정으로 가입해 질문 4/5(주간 빈도)까지 갔다. 목표는 기본 추천 그대로 비워 두고 넘겼다.
- 확인 일시 2026-11-02 16:45~16:58 KST.

| 경험 | 이어 달리기 답 | 기본값 | 설명 | 결과 |
| --- | --- | --- | --- | --- |
| 처음 달려요(NEW) | 5~10분 | 2회, "이번 주에 깃발 2개를 모아요" | "일주일에 몇 번 달릴지 정해요." | 통과 |
| 가끔 달려요(PAST) | 10~20분 | 2회, "이번 주에 깃발 2개를 모아요" | "일주일에 몇 번 달릴지 정해요." | 통과 |
| 꾸준히 달려요(CURRENT) | 20~30분 | 3회, "이번 주에 깃발 3개를 모아요" | "일주일에 몇 번 달릴지 정해요." | 통과 |

세 경우 모두 "처음이라면 3번을 권해요" 문구는 없고, 범위 안내는 "2번에서 5번 사이로 정할 수 있어요"다. spec US3 AS1·FR-015(NEW·PAST 2회, CURRENT 3회)와 quickstart 3-1 기대와 같아 3-1은 통과다.

2026-10-30에 실패였던 3-4·2-7·계측 테스트와 3-1(Bug S15P31E104-408, !385)은 이제 통과다. 남은 사유는 6-3 알림 값 유실(실기기 확인 대기) 하나뿐이라 T089는 아직 완료하지 않는다.


## 2026-11-09: 세계 기록 기준 목표 입력 검증(T165·T167~T169·T173·T174)

기준 dev는 `1c164d9d4`(004·006·013 병합 포함)다. 작업 브랜치는 `002-onboarding-goals/u2`, 별도 작업 폴더는 `spec002-validation`이다. 같은 폴더에서 진행 중인 009 작업과 섞이지 않게 분리했다.

### 변경과 경계 표본

- 앱 `GoalInputValidator`와 서버 `GoalInputPolicy`가 각각 004의 `WorldRecordLimit`을 호출한다. 세계 기록표·VDOT 식은 복제하지 않았다.
- RECORD 목표 기록은 세계 기록보다 느리고 1km당 15분 이하여야 한다. DURATION 최종 목표 거리와 DISTANCE 목표 기록도 같은 한계를 검사한다.
- 공용 JSON·Kotlin 표본은 73개다. 5km 12분 거절, 30분 허용, 15분/km 초과 거절, 표준 거리 6개와 외삽 1km·보간 7.5km·15km의 경계 앞뒤를 포함한다.
- 경계 27개는 004 Java `WorldRecordLimit.minRecordMs`를 실행해 산출했다. 아래 도구는 현재 004 구현으로 다시 계산해 JSON 표본의 수치와 기대 판정을 대조한다. Kotlin 표본과 JSON의 일치는 `GoalInputCasesParityTest`가 확인한다.

```powershell
# 저장소 루트. JDK 21 이상(java·javac)이 필요하다.
python shared/onboarding/check-world-record-boundaries.py
```

### 검사 순서

새 표본으로 기존 앱 검증기를 실행했을 때 75개 중 24개가 실패했고, 구현 후 온보딩 도메인 160개·화면 모델 35개가 모두 통과했다. 서버 정책 단위 테스트는 선택 필드를 버리지 않고 입력하며, 실제 PATCH 통합 테스트도 같은 표본을 쓴다. 최종 목표만 넣고 고정값을 빠뜨린 두 표본은 001 구조 검증이 먼저 400으로 거절한다. 이 경우는 범위 정책의 422와 구분해 검사하고, 실패 시 프로필이 유지되는지도 확인한다.

### 보류 범위

- 사용자의 2026-11-08 결정에 따라 003 호출부와 이에 연결된 T166·T170은 수정하지 않았다. `ProfileStageTarget`의 기존 동작도 유지했다. 003 T090·T101 연동 후 고정값·축 변환 및 보류된 StageSync 테스트를 마저 확인해야 한다.
- T089는 전체 완료로 표시하지 않는다. 기존 검증 기록의 6-3 알림 값 유실에 대한 실기기 확인이 남아 있고, 새 목표 변환을 포함하는 003·004 연동 시나리오도 보류다. 이번 자동 테스트 결과를 실제 기기·실행 서버의 전체 시나리오 통과로 해석하지 않는다.


### 실행 명령

아래는 검증 대상을 나눠 적은 명령이다. 확장 재검증에서는 도메인·data·두 앱 variant·계측·ktlint 대상을 한 Gradle 호출로 실행했다. 화면 모델 단위 테스트는 앞선 별도 실행에서 통과했다.

아래 Android 확장 검증은 기본 Kotlin 힙 1GB에서 `core:data` 컴파일이 `OutOfMemoryError`로 실패해, 저장소 설정을 바꾸지 않고 명령행에 `-Pkotlin.daemon.jvmargs=-Xmx4g --max-workers=1`을 붙여 재실행했다.

```powershell
# android/에서 실행. 확장 재검증에만 위 힙·작업자 옵션을 적용했다.
.\gradlew.bat :core:domain:test --tests 'com.learnrun.core.domain.onboarding.*'
.\gradlew.bat :feature:onboarding:testDebugUnitTest
.\gradlew.bat :core:data:testFakeDebugUnitTest --tests '*Onboarding*' --tests '*WeightGoalSaveTest'
.\gradlew.bat :app:testFakeDebugUnitTest --tests '*OnboardingExternalIntegrationTest' --tests '*OnboardingGateNavigationTest'
.\gradlew.bat :app:testServerDebugUnitTest --tests '*OnboardingExternalIntegrationTest' --tests '*OnboardingGateNavigationTest'
.\gradlew.bat :feature:onboarding:connectedDebugAndroidTest '-Pandroid.testInstrumentationRunnerArguments.class=com.learnrun.feature.onboarding.goal.GoalScreenTest,com.learnrun.feature.onboarding.settings.GoalSettingsScreenTest'
.\gradlew.bat :core:domain:ktlintCheck :core:fixtures:ktlintCheck :feature:onboarding:ktlintCheck
# server/에서 실행
.\gradlew.bat spotlessApply test --tests 'com.learnrun.onboarding.*'
```

화면 테스트 대상은 API 37 `Medium_Phone_API_37.0` 에뮬레이터다. 서버 통합 테스트는 실행 중인 원격 서버 대신 embedded PostgreSQL과 Spring 전체 컨텍스트를 사용한다.


### serverDebug 검증 보류 사유

`:app:compileServerDebugKotlin`이 `InitialDataSeeder.kt:127`에서 `Cannot access 'RoomDatabase' which is a supertype of 'LearnRunDatabase'`로 실패해 해당 variant의 앱 통합 테스트를 실행하지 못했다. `app/build.gradle.kts:136`은 Room을 `fakeDebugImplementation`에만 넣고 있고, `src/debug/.../InitialDataSeeder.kt`는 두 debug variant에서 함께 컴파일된다. 이 두 파일은 기준 dev와 같으며 이번 변경에 포함하지 않았다. Room 의존성 선언도 `git blame` 기준 `7cfd1ccb41`부터 존재한다. 해당 앱 빌드 문제를 고친 뒤 serverDebug 통합 테스트를 다시 실행해야 한다.


### 최종 결과

| 대상 | 결과 | 범위·제약 |
| --- | --- | --- |
| 온보딩 도메인 | 통과 160개 | 공용 표본 73개와 JSON 일치 검사 포함 |
| 온보딩 화면 모델 | 통과 35개 | 목표 입력·저장 분기 및 오류 문구 선택 |
| Room·온보딩 저장소(fakeDebug) | 통과 75개 | `*Onboarding*`·`*WeightGoalSaveTest` |
| 앱 내비게이션·외부 연동(fakeDebug) | 통과 11개 | `OnboardingExternalIntegrationTest`·`OnboardingGateNavigationTest` |
| 앱 내비게이션·외부 연동(serverDebug) | 실행 보류 | 위 Room 의존성 누락으로 앱 컴파일 실패 |
| 서버 온보딩 | 통과 181개 | 정책·공용 표본·실제 PATCH·DB 저장 원자성 |
| 세계 기록 수치 대조 | 통과 27개 | Java 004 구현으로 공용 JSON 경계 재계산 |
| 목표·설정 화면 계측 | 실행 실패(환경) | API 37 Espresso 초기화 오류. 동작 검증 통과로 계산하지 않음 |
| Kotlin 스타일 | 통과 | domain·fixtures·feature/onboarding `ktlintCheck` |
| Java 스타일 | 통과 | 서버 `spotlessCheck` |

JVM 자동 테스트 합계는 462개(281개 Android + 181개 서버)이며 실패·오류·건너뜀은 없다. 계측 테스트는 이 합계에 넣지 않았다. API 37에서 시작된 11개가 모두 `NoSuchMethodException: android.hardware.input.InputManager.getInstance []`로 실패했고 소요 시간이 0으로 기록돼, 화면 동작 단언에 도달하지 못했다. 두 화면 테스트 클래스의 컴파일·APK 생성은 통과했다. 새로 추가한 여섯 화면 테스트는 세계 기록 거절·15분/km 상한 안내·옛 힌트 부재를 각각 확인하며, API 36 등 호환 환경에서 다시 실행해야 한다. API 36 시스템 이미지가 로컬에 없어 추가 계측 실행은 보류했다.

확장 Gradle 호출 전체는 serverDebug 컴파일과 계측 환경 오류 두 항목 때문에 실패로 끝났다. 위 개별 통과 결과를 전체 빌드 성공으로 표시하지 않는다. T167 체크는 테스트 추가·컴파일 완료를 뜻하며 계측 실행 통과를 뜻하지 않는다. T166·T170·T089는 미완료로 유지한다.
