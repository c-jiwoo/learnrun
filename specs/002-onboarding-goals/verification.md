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
