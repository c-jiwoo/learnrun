# 002 온보딩 검증 기록

## 2026-10-26: 001 T152·T153 반영 후속 작업

기준: `origin/dev` `6bd22bda`. 기반 동기화는 JVM·Robolectric in-memory Room으로, T098 설정 화면은 API 36 에뮬레이터에서 검증했다. 실제 기기의 비행기 모드·재설치, 실행 중인 서버와의 통신은 확인하지 않았다.

| 검증 | 결과 |
| --- | --- |
| `OnboardingRepositoryImplTest` | 22개 통과. 단계 저장의 프로필·진행 상태·outbox 트랜잭션, 완료·이어 가기 |
| `OnboardingCompleteTest` | 8개 통과. 필수 입력과 완료 조건 |
| `OnboardingOfflineSyncTest` (`src/testFake`) | 5개 통과. 오프라인 전체 저장 후 profile → onboarding 전송, 서버·Room 진행 상태 일치, 빈 DB에서 완료 복원, 409 서버 우선 병합, 완료 422 후 입력 복귀, 응답 유실 재전송, 늦은 ack의 새 로컬 값 보존 |
| `GoalChangePlannerTest` | 15개 통과. 목표 즉시 patch, null 목표 허용, 이전 축·목표 예약 취소, 주간 빈도 예약·적용일 |
| `GoalSettingsRepositoryImplTest` | 9개 통과. patch·취소·주간 빈도 예약의 원자성, 검증·DB 실패 시 전체 롤백 |
| `FakeFoundationApiTest` | 9개 통과. 스테이지 전 주간 빈도 직접 변경 허용, 스테이지 뒤 주간 빈도만 422, 축·목표 patch 허용 |
| `SyncCoordinatorTest` | 31개 통과. 기존 outbox 전송·등록 종류 회귀 검사 |
| `:core:data:compileServerDebugKotlin` | 통과 |
| `:app:compileFakeDebugJavaWithJavac`·`:app:hiltJavaCompileFakeDebug` | 통과. 새 온보딩 mutation의 실제 앱 Hilt 멀티바인딩 확인 |
| 변경 영역 ktlint format | 통과 |
| `GoalSettingsViewModelTest` | T098 반영 후 9개 통과. 이전 예약 숨김·자동 정리, 빈 목표 즉시 저장, 주간 빈도 예약·취소, 동시 저장 결과, 변경 없음 처리. 개정 전 테스트 실패 2건 해소 |
| `:feature:onboarding:testDebugUnitTest` | 전체 25개 통과(ViewModel 테스트 9개 포함) |
| `GoalSettingsScreenTest` | API 36 `LearnRun002Api36` 에뮬레이터에서 10개 통과·실패 0·건너뜀 0. 실제 선택·입력·저장·예약 취소·결과 문구와 이전 축·목표 예약 숨김 확인 |

실행 명령:

```powershell
.\gradlew.bat :core:data:testFakeDebugUnitTest --tests '*Onboarding*Test' --tests '*GoalSettingsRepositoryImplTest' --tests '*FakeFoundationApiTest' --tests '*SyncCoordinatorTest' :core:domain:test --tests '*GoalChangePlannerTest' :core:data:compileServerDebugKotlin --console=plain
.\gradlew.bat :feature:onboarding:testDebugUnitTest :feature:onboarding:assembleDebugAndroidTest --console=plain
.\gradlew.bat :feature:onboarding:connectedDebugAndroidTest '-Pandroid.testInstrumentationRunnerArguments.class=com.learnrun.feature.onboarding.settings.GoalSettingsScreenTest' --console=plain
```

온보딩 API는 현재 `changeSeq`를 내려주지 않는다(`OnboardingProgressService`의 change log 제외 정책). 따라서 서버가 주는 `revision`·`updatedAt`을 반영하고 `changeSeq`는 null로 유지한다. 확장 응답에 `changeSeq`가 있으면 함께 보관하도록 했으며, 늦은 ack 테스트에서 확인한다.

설치돼 있던 API 37 이미지에서는 Espresso의 `InputManager.getInstance` 호출이 `NoSuchMethodException`으로 실패했다. Google 공식 AOSP API 36 이미지(revision 2)를 임시 폴더에 다운로드해 체크섬을 검증하고, 테스트 전용 AVD에서 다시 실행했다. 프로젝트의 SDK·테스트 의존성과 기존 AVD 설정은 바꾸지 않았다.

T098은 Figma MCP 부재에 대해 사용자 확인을 받고 기존 화면 구조·스타일을 유지한 채 완료했다. 전체 검증 T089는 완료 처리하지 않는다.

## 2026-10-26: 001 T156 병합 이후 T093·T099

`git fetch origin`으로 받은 `origin/dev` `e5fda6d2`에서 T156 완료와 `ProfileService.checkGoalRange` 연결을 확인하고 작업 브랜치에 병합했다. 공용 표본을 실제 PATCH 요청으로 보내고 MockMvc·embedded PostgreSQL 16으로 저장 결과까지 검사했다.

| 검증 | 결과 |
| --- | --- |
| `GoalInputPolicyIntegrationTest` (T093) | 29개 통과. 공용 달리기 목표 표본 26개, 부분 PATCH의 병합 후 범위 검사, 거절된 mutationId 수정 후 재시도, RECORD 거리 누락의 선행 400 검증 |
| `GoalChangeReservationPolicyTest` (T099) | 10개 통과. 스테이지 뒤 범위 안 목표는 200·범위 밖 목표는 422와 오류 필드, 주간 빈도는 422 RESERVATION_REQUIRED, null 목표 허용, 예약 미생성·거절 시 일부 적용 방지 |
| `GoalInputPolicyTest` | 공용 입력 표본 39개 통과 |
| `ProfileGoalRangeTest` (001 T156) | 7개 통과 |
| 변경 테스트 파일 Spotless 검사 | 통과 |

합계 85개 통과·실패 0·건너뜀 0. T093·T099의 T156 의존성은 해소됐다. 현재 체중 자체의 검사는 011 책임으로 PATCH 범위 검사에서 제외한다는 001 정책을 유지하고, WEIGHT 표본 전체의 정책 정합성은 `GoalInputPolicyTest`에서 확인한다.

```powershell
.\gradlew.bat test --tests '*GoalInputPolicyIntegrationTest' --tests '*GoalChangeReservationPolicyTest' --tests '*ProfileGoalRangeTest' --tests '*GoalInputPolicyTest' --console=plain
```

## 2026-10-26: 브랜치 분리 후 재검증

P2(T092·T083 테스트), U2(T093), U5(T095~T099)를 나눈 뒤 각 브랜치에 `origin/dev` `89369f55`를 병합하고 다시 돌렸다.

| 브랜치 | 검증 | 결과 |
| --- | --- | --- |
| P2 | `:core:data:testFakeDebugUnitTest` `*Onboarding*Test`·`*SyncCoordinatorTest`, `:app:hiltJavaCompileFakeDebug`, ktlint | 66개 통과. `OnboardingOfflineSyncTest` ktlint 위반 3건 정리 |
| U2 | `GoalInputPolicyIntegrationTest`·`GoalInputPolicyTest`·`ProfileGoalRangeTest`, Spotless | 75개 통과 |
| U5 | `GoalChangePlannerTest`·`GoalSettingsRepositoryImplTest`·`FakeFoundationApiTest`·`GoalSettings*`(onboarding JVM), `:app:hiltJavaCompileFakeDebug`, ktlint | 42개 통과 |
| U5 | `GoalChangeReservationPolicyTest`·`ProfileGoalRangeTest`, Spotless | 17개 통과 |

에뮬레이터 `GoalSettingsScreenTest`는 다시 돌리지 않았다.
