# 002 온보딩 T083 검증 기록

## 검증 범위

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
