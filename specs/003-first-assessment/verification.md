> 과거 검증 이력: 아래 결과는 당시 구현 기준이다. 2026-11-05 인터벌 제거·2026-11-06 자동 일시정지 제거 이후의 요구사항이나 제거 완료 증거로 쓰지 않는다. 현재 기준은 각 spec.md를 따른다.

# 003 검증 결과

## 2026-10-27 T062~T065 통합 검증 (S15P31E104-273)

기준은 `origin/dev`의 `16c2f899`와 이번 브랜치의 통합 테스트다. 당시 미병합 상태인 !208·!209의 수정은 포함하지 않았다. 제품 코드는 바꾸지 않고 테스트를 추가·보강했다.

| 태스크 | 연결한 실제 구현과 검증 내용 |
| --- | --- |
| T062 | 003 계획·시작 매퍼와 005 요청 팩토리, 첫 측정·재측정 안내 카드, 체크인 제외, PHONE·PHONE_WATCH 허용, WATCH 잠금 UI·요청 차단, GPS 미준비 차단 |
| T063 | 006 RunEngine과 AssessmentRunPolicy의 구간별 HUD·cue, 목표·안전 상한·20초 정지·사용자 종료, 자동 일시정지 설정에 무관한 정지 종료. 실제 controller·Room의 측정 기록 저장과 종료 runId 발행, app 내비게이션의 `006 → 009 결과 → 003 체감 강도` runId 유지 |
| T064 | 실제 DefaultLadderRules로 추천 golden 비교. AssessmentRepositoryImpl·StageRepositoryImpl·StageRuleEngineImpl·Room으로 예약 생성·출발 시 적용(스테이지 8에서 새 사다리 스테이지 9 시작)·이전 run·측정 이력·012 XP·연속 기록 보존·빈도만 변경 시 유지·축/목표 변경 시 취소 |
| T065 | 실제 004 홈의 첫 측정 잠금·측정 시작 진입, 나의 기록·설정 탭 사용 후 잠금 유지와 일반 러닝 진입점 부재. 실제 Room 기반 TodayRunPlan의 유효 측정 전 준비 상태도 회귀 확인 |

### 실행 결과

[quickstart.md](quickstart.md) §4의 선택 테스트를 실행했다. JUnit XML 기준 총 **189회 실행**, 실패·오류·건너뜀 0건이다. 같은 core:data 테스트 3개를 두 variant에서 실행한 횟수를 포함한다.

| 모듈 / variant | 실행 수 |
| --- | ---: |
| app / fakeDebug | 20 |
| feature:prerun / debug | 17 |
| feature:assessment / debug | 5 |
| feature:tracking / debug | 20 |
| core:data / fakeDebug | 67 |
| core:data / serverDebug | 3 |
| core:domain | 47 |
| core:fixtures | 10 |

- 변경한 Kotlin 파일에 한정한 app·core:data·feature:tracking·feature:prerun의 ktlint 검사도 통과했다. 저장소 전체의 ktlint 통과를 의미하지는 않는다.
- UI는 Robolectric, 저장은 Room in-memory, 센서는 재생 표본을 사용했다. 측정 정책·추적 엔진·004 교체 규칙은 실제 구현이다. 내비게이션 테스트는 화면 slot의 종료·결과 콜백을 제어하며, controller의 종료 runId 발행과 HUD 연결은 별도 테스트로 확인했다.
- `serverDebug`는 Android 데이터 모듈의 variant다. 실제 서버 HTTP 왕복을 검증했다는 뜻이 아니다.
- 실기기·에뮬레이터 수동 실행, 실제 GPS 품질·음성 출력, 운영 사용자 지표, 원격 CI는 이번 범위에 포함하지 않았다. SC-004의 잠금 분기는 자동 테스트로 확인했으며 운영 사용자 전체에 대한 실측은 아니다.
- 기존 Gradle 변환 캐시 오류를 피하려고 임시 Gradle 사용자 홈을 사용했다. SDK·의존성·사용자의 Gradle 설정 파일은 변경하지 않았다.

## 2026-10-27 S15P31E104-267 리뷰 보완

- 범위: T070·T072. 현재 목표 검사에 필요한 규칙이 없으면 `Unavailable`, 프로필·축이 없으면 `REQUIRED` 오류로 선택을 차단한다. 예약 값으로 대신 통과시키지 않는다.
- 경계 상황 8개를 추가했다: 규칙 누락, 프로필 누락, 축 누락, RECORD 거리 변경, 주간 빈도만 변경, 재측정 목표 변경, 첫 사다리 저장 실패 롤백, 현재 프로필이 과거 WEIGHT 상태인 경우의 run 보존.
- 기존 테스트는 선택 전에 현재 프로필의 축을 제공하고 실제 `DefaultLadderReplacementRule`을 주입하도록 보완했다. golden 표본은 각 표본의 목표를 현재 프로필에도 준비하되 공유 golden 파일은 변경하지 않았다.

| 명령 | 결과 |
| --- | --- |
| `:core:data:testFakeDebugUnitTest --tests 'com.learnrun.core.data.assessment.*'` | 37개 통과, 실패·오류·건너뜀 0. 첫 측정 22, 재측정 8, 제안 갱신 5, 이력 보존 1, golden 비교 1 |
| `:core:data:testServerDebugUnitTest --tests 'com.learnrun.core.data.assessment.*'` | 같은 37개 통과, 실패·오류·건너뜀 0. 실제 서버 호출 없이 서버 연동 flavor에서 저장소 회귀 확인 |
| `:core:data:ktlintCheck` | 변경 Kotlin 파일로 범위를 제한해 통과 |

실기기 수동 검증·실제 서버 통신·원격 CI는 이 결과에 포함하지 않는다. 아래의 2026-10-20 결과는 당시 검증 이력이며 이번 변경으로 T062~T065 전체 통합 검증을 완료 처리하지 않는다.

## 2026-10-27 S15P31E104-268 리뷰 보완

- 범위: T071·T073. `AssessmentResultScreen.onRetrySave`의 빈 기본값을 없애 호출부가 저장 재시도 동작을 반드시 전달하도록 했다. 앱 route는 기존 `retryInvalidSave` 연결을 유지하며, 해당 동작을 사용하지 않는 테스트에서도 콜백을 명시한다.
- `:feature:assessment:testDebugUnitTest`: 33개 통과, 실패·오류·건너뜀 0. 저장 실패 시 저장 재시도만 호출하고 새 측정을 시작하지 않는 Compose 테스트 포함.
- `:feature:assessment:ktlintCheck`: 변경 Kotlin 파일로 범위를 제한해 통과.
- 266 수정이 포함된 최신 dev 병합 후 재검증: `:feature:assessment:testDebugUnitTest` 33개, app의 `AssessmentRunSlotTest`·`PreRunAssessmentNavigationTest`·`IntervalRunSlotTest`·`AssessmentStartIntegrationTest` 7개, tracking의 `RunScreenTest` 8개 통과. 총 48개이며 실패·오류·건너뜀 0.
- 후속 T074: 저장 재시도 중 결과 조회가 실패하면 `Missing`으로 전환하고 `saveInvalid`를 추가 호출하지 않으며 제안 화면으로 이동하지 않는 테스트를 추가했다. 제품 코드는 변경하지 않았다. 추가 후 `:feature:assessment:testDebugUnitTest` 34개 통과(실패·오류·건너뜀 0), 변경 테스트 파일의 ktlint도 통과했다.
- 화면 배치·문구는 변경하지 않았다. 실기기 수동 검증·원격 CI는 실행하지 않았다.

---

## 2026-10-27 버그 수정 회귀 검증

이 절은 S15P31E104-266 화면 연결 수정 범위의 검증이다. 아래의 2026-10-20 결과는 당시 기록으로 보존하며, 이번 검증이 T062~T065 전체 통합 검증을 대신하지는 않는다.

| 범위 | 결과 |
| --- | --- |
| `:app:testFakeDebugUnitTest` 중 `AssessmentRunSlotTest`, `PreRunAssessmentNavigationTest`, `IntervalRunSlotTest`, `AssessmentStartIntegrationTest` | 7개 통과. 실제 RunScreen과 AssessmentHud 연결, 구간 갱신, 단일 탭 종료, 종료 처리 중 중복 요청 차단, 기존 시작·인터벌 연결 확인 |
| `:feature:tracking:testDebugUnitTest --tests '*RunScreenTest'` | 8개 통과. 일반 러닝 화면·종료 조작 회귀 확인 |

- 위 자동 테스트는 총 15개이며 실패·오류·건너뜀은 없다. 화면 테스트는 Robolectric으로 실행했다.
- 변경 코드의 ktlint와 tracking lint는 브랜치 분리 전 통합 상태에서 통과했다. tracking lint에 기존 `RunTrackingService.kt:96`의 `InlinedApi` 경고 1개가 있었다.
- Figma MCP는 접근 권한 오류로 조회하지 못했다. 사용자가 제공한 `Learn Run (1).zip`의 측정 무효(217:2)·러닝 화면(221:2) PNG를 확인하고 기존 UI를 재사용했다. Figma 파일은 수정하지 않았으며 전체 화면의 시안 일치를 검증한 것은 아니다.
- 실기기·에뮬레이터 수동 실행, 실제 서버 왕복, 원격 CI는 이번에 실행하지 않았다.
- 기존 로컬 Gradle 변환 캐시 오류를 피하려고 임시 Gradle 사용자 홈과 별도 변환 캐시를 사용했다. 프로젝트 SDK·의존성 설정은 변경하지 않았다.

---

- 확인일: 2026-10-20
- 환경: Windows 11, JDK 21(Gradle 내려받기), Android SDK platform 37·build-tools 37, 에뮬레이터 없음, Docker 꺼짐
- 범위: quickstart.md의 자동 테스트와 시나리오 표. 실행하지 않은 항목은 보류 사유를 적었다.

## 1. 자동 테스트

quickstart 1절 명령을 이 저장소 구성에 맞춰 돌렸다. 서버는 Java라 `server/src/test/java`, fixture가 필요한 golden 테스트는 `core:fixtures` 테스트에 있다(tasks.md 협의 사항 2·11).

| 명령 | 결과 |
| --- | --- |
| `./gradlew :core:domain:test` | 통과. 127개(003: 계획 13, 종료 판정 12, 문구 3, 예약 전이 첫 측정 7·재측정 5, 연속 무효 7) |
| `./gradlew :core:fixtures:test` | 통과. 208개(003: 측정값 golden 10, 자동 일시정지 무관 3, 추천 golden 9, 표본 결정성 4) |
| `./gradlew :core:data:testFakeDebugUnitTest :core:data:testServerDebugUnitTest` | 통과. 177개·143개(003 Room in-memory: 첫 측정 11, 재측정 7, 선택 전 목표 변경 4, 이전 기록 보존 1, golden 출력 1) |
| `./gradlew :feature:assessment:testDebugUnitTest` | 통과. 29개(Robolectric 화면·ViewModel·graph) |
| `./gradlew :app:testFakeDebugUnitTest :app:testServerDebugUnitTest` | 통과. 17개씩(실력 재기 진입 3, 재선택 안내 2, 001 navigation 10 포함) |
| `./gradlew :feature:foundation:testDebugUnitTest` | 통과. 60개(001, 003 변경 영향 확인) |
| `./gradlew checkCoachPhrases` | 통과. 측정 문구 9개, 실패 0건, 경고 1건(시작 문구 22자, TTS 실측 필요) |
| `./gradlew ktlintCheck`, `./gradlew :feature:assessment:lintDebug` | 통과. lint "No issues found" |
| `./gradlew :feature:assessment:connectedFakeDebugAndroidTest` | 보류. 에뮬레이터가 없다. 같은 화면 테스트를 Robolectric으로 돌렸다(협의 사항 12) |
| `cd server && ./gradlew spotlessCheck test` | 통과. 217개 중 실패 0, 건너뜀 17(001 Testcontainers 테스트, Docker 꺼짐). 003 테스트 24개는 embedded PostgreSQL 16으로 돈다 |
| 001 `FoundationSyncIntegrationTest`·`FoundationContractTest`를 embedded PostgreSQL로 잠시 바꿔 실행 | 통과. 17개. 003 hook이 001 동작을 바꾸지 않는지 보려고 로컬에서만 바꿨고 커밋하지 않았다 |

## 2. 시나리오

수동 실행(fakeDebug 앱, debug "측정 표본 재생" 메뉴)은 005 측정 모드 시작 화면·006 추적이 없어 하지 않았다. 각 행은 같은 내용을 확인한 자동 테스트로 적는다.

### US1 측정 진행

| # | 결과 | 근거 |
| --- | --- | --- |
| 1-1 | 통과 | `AssessmentEntryUiTest` 안내 카드(처음 달려요·목표 없음 / 지금도 달려요·5km), `AssessmentPlanFactoryTest` |
| 1-2 | 일부 | 워치 단독 거절·체크인 없음·`kind=ASSESSMENT`는 `AssessmentPlanFactoryTest`. 005 화면에서 워치만 잠기는지는 T062 보류 |
| 1-3 | 일부 | 출발 0ms `assessment.start` cue는 `AssessmentPlanFactoryTest`. 006 재생은 T063 보류 |
| 1-4 | 통과 | `AssessmentPlanFactoryTest` 구간·cue 일정 |
| 1-5 | 통과 | `AssessmentEndPolicyTest` HUD 남은 값, `AssessmentEntryUiTest` HUD |
| 1-6 | 통과 | `MeasurementCalculatorTest` USER_8MIN, `AssessmentEndPolicyTest` |
| 1-7 | 통과 | GOAL_5KM·SAFETY_90MIN 표본, 종료 cue |
| 1-8 | 통과 | `AssessmentStopWithoutAutoPauseTest` 켜짐·꺼짐 같은 결과 |
| 1-9 | 통과 | SHORT_STOP_10S 버틴 시간 15분-10초 |
| 1-10 | 통과 | APP_GAP_15S 이어 측정, APP_GAP_40S 공백 시작에서 `APP_EXIT`·유효 판정 |
| 1-11 | 통과 | WALK_RUN_STOP_IN_WALK, 편한 페이스는 달리기 구간만 |
| 1-12 | 일부 | 잠금 문구·측정 시작 버튼은 `AssessmentEntryUiTest`·app `NavigationShellTest`. 004 홈 안에서의 표시는 T065 보류 |
| 1-13 | 통과 | `AssessmentGoalSnapshotSyncTest`(서버) |

### US2 체감 강도와 첫 사다리

| # | 결과 | 근거 |
| --- | --- | --- |
| 2-1 | 통과 | `FirstLadderFlowTest` 측정값 셋·5단계·고르기 전 다음 불가. 토끼 표정 그림은 자산이 없어 글자로 보여 준다(협의 사항 20) |
| 2-2~2-5 | 통과 | `LadderRecommenderTest` golden(16분, 14분, 100m, 31:30), 예상 기록 저장은 `AssessmentRepositoryFirstTest` |
| 2-6 | 변경 후 통과 | 당시 WEIGHT 거리 추천 1.92km는 계산됐지만 저장에 실패했다. 2026-10-20 계약 변경으로 신규 WEIGHT 측정 시작과 기존 run의 사다리 추천을 거절하고 결과 재개 후보에서 제외했다. `AssessmentPlanFactoryTest`, `LadderRecommenderTest`, `AssessmentRepositoryFirstTest`, `PendingProposalRefresherTest`를 통과했다 |
| 2-7·2-8 | 통과 | `AssessmentRepositoryFirstTest` 기본으로 시작·조금 쉽게(004 엔진 대역) |
| 2-9 | 보류 | 004 홈이 없다. StageState 저장은 2-7에서 확인 |
| 2-10 | 통과 | `AssessmentRepositoryFirstTest` 체감 강도 대기 복구·재계산 같은 값 |
| 2-11 | 통과 | `PendingProposalRefresherTest`(004 `checkReservation` 대역) |

### US3 무효·재측정

| # | 결과 | 근거 |
| --- | --- | --- |
| 3-1~3-3 | 통과 | `MeasurementCalculatorTest` US3 무효 표본, `AssessmentRepositoryReassessTest` 무효 저장, `InvalidAndReassessFlowTest` |
| 3-4 | 통과 | `InvalidStreakAdvisorTest`, `InvalidAndReassessFlowTest` 강조 |
| 3-5 | 통과 | app `ReassessEntryNavigationTest`(설정·나의 기록 → 측정 시작), 재측정 `type=REASSESSMENT`는 `AssessmentRepositoryReassessTest` |
| 3-6 | 통과 | `InvalidAndReassessFlowTest` 재측정 제안, 선택 전 StageState 그대로 |
| 3-7 | 일부 | 004 `prepareStart` 대역으로 스테이지 9 적용·이력 보존 확인(`ReassessmentPreservesHistoryTest`). 004 실제 구현은 T064 보류, 012 XP·연속 기록은 협의 사항 27 |
| 3-8·3-9·3-12 | 통과 | `ReservationPolicyReassessTest`, `AssessmentRepositoryReassessTest` |
| 3-10 | 일부 | 취소 뒤 재선택 안내·"다시 고르기" → 새 제안은 `StageReselectionNavigationTest`·`AssessmentRepositoryReassessTest`. 004 `prepareStart`의 실제 취소는 T064 보류 |
| 3-11 | 통과 | `ReservationPolicyFirstTest` Keep 유지 |

### 서버 검증

| # | 결과 | 근거 |
| --- | --- | --- |
| 4-1 | 통과 | 422. 코드는 001 `MEASUREMENT_VALIDITY`(협의 사항 1) |
| 4-2 | 통과 | 422 `FIRST_AFTER_STAGE`(003 hook) |
| 4-3 | 통과 | 422 `KEEP_NOT_ALLOWED`(001) |
| 4-4·4-5 | 통과 | `GoldenSyncAcceptanceTest` golden 출력 21개 변경 모두 수용, `GET /me/foundation` 값 일치 |

## 3. 지표

| 지표 | 결과 |
| --- | --- |
| SC-001 SQL | 통과(`AssessmentMetricsQueryTest`). `onboarding_progress`(002)가 없어 CTE로 대신했다(협의 사항 26) |
| SC-003 SQL | 통과(`AssessmentMetricsQueryTest`) |
| SC-002 | golden 테스트로 확인(같은 run·같은 입력 → 같은 측정값·같은 추천) |
| SC-004·SC-005·SC-006 | 보류. 004 홈·운영 데이터가 있어야 한다 |
