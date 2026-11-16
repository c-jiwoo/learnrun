# Quickstart: 003 첫 측정 검증

준비물·서버 실행·variant 설치는 [001 quickstart](../001-foundation/quickstart.md) §1~2와 같다. 규칙은 [research.md](research.md), 저장 규칙은 [data-model.md](data-model.md), 다른 spec과의 계약은 [contracts/](contracts/)를 따른다. 006 추적 없이 001 `SampleRunGenerator`와 `AssessmentFixtures`의 표본 run으로 모든 계산을 검증한다.

## 1. 자동 테스트

```bash
cd android
# 측정 계획·종료 판정·측정값·유효성·추천·예약 전이 golden fixture
./gradlew :core:domain:test --tests 'com.learnrun.core.domain.assessment.*'

# 저장·체감 강도 대기 복구·첫 StageState 생성 (Room in-memory)
./gradlew :core:data:testFakeDebugUnitTest --tests '*Assessment*'

# 결과·제안·잠금·안내 카드 화면 (에뮬레이터 필요)
./gradlew :feature:assessment:connectedFakeDebugAndroidTest

# 측정 음성 문구 코치 규칙 검사
./gradlew checkCoachPhrases

cd ../server
# foundation:sync 측정 결과·예약 구조 검증, golden 출력 sync 수용
./gradlew test --tests 'com.learnrun.assessment.*'
```

golden fixture는 같은 seed·clock이면 같은 run을 만든다. 같은 run을 두 번 계산해 결과가 같은지와 기대값 표가 일치하는지를 함께 검사한다(FR-010, SC-002).

## 2. 시나리오와 기대 결과

수동 확인은 `fakeDebug`에서 002 온보딩을 마친 계정으로 시작한다. 표본 run은 debug 메뉴의 "측정 표본 재생"으로 넣는다.

### US1 측정 진행

| # | 대상 | 입력 | 기대 결과 |
| --- | --- | --- | --- |
| 1-1 | AS1, FR-001·002 | NEW·DURATION 목표 없음 / CURRENT·DISTANCE 5km로 005 측정 모드 진입 | 둘 다 안내 카드 "편한 속도로 쉬지 않고 달려요", NEW는 목표 도달 조건 없이 90분, CURRENT는 5km 도달 또는 90분. 둘 다 "실력 측정을 해야 스테이지가 만들어져요" |
| 1-2 | FR-007 | 측정 모드 진입(이전에 저장한 기본 러닝 방식이 워치만인 계정 포함) | 러닝 방식은 휴대폰만·휴대폰+워치 둘만 보이고 워치만 선택지·잠금 문구가 없다(2026-11-16 워치만 폐기). 체크인 없음. run `kind=ASSESSMENT`, `checkIn=null` |
| 1-3 | AS2, FR-003 | 출발 | `assessment.start` cue 한 번 |
| 1-4 | AS3·AS6, FR-002 | NEW 계획, DISTANCE 1km 목표를 6분에 도달 | `segments` 빈 목록·구간 cue 없음, 목표에 닿아도 이동 10분 전이라 끝나지 않고 이동 10분이 지나면 `GOAL`로 끝남 |
| 1-5 | AS4, FR-004 | `AssessmentEndPolicy`에 진행 상태 주입 | HUD에 경과·거리·페이스·남은 값(목표까지 남은 거리나 시간, 목표 없으면 안전 상한까지 남은 시간) |
| 1-6 | AS5, FR-005 | 8분 지점 "더 이상 못 뛰겠어요" | `endReason=USER`, 세 측정값 표시 |
| 1-7 | AS6 | 5km 도달 표본 / 90분 경과 표본 | 확인 없이 자동 종료, `GOAL` / `SAFETY_LIMIT`, 해당 cue |
| 1-8 | AS7, FR-006 | 12분 지점부터 25초 정지 표본 | 정지 20초 시점에 종료, `endReason=STOP`, `sustainedMs`는 12분 지점까지의 이동 시간(2026-11-06 자동 일시정지 제거로 켜짐·꺼짐 비교는 삭제) |
| 1-9 | research R4 | 5분 지점 10초 정지 후 재개, 15분에 USER 종료 | 측정 계속, `sustainedMs`=15분−10초 |
| 1-10 | Edge, FR-009 | 앱 종료 공백(`APP_GAP`) 15초 후 재개 / 40초 후 재실행 | 이어서 측정, 버틴 시간 연속 유지·공백 15초는 더하지 않음 / 마지막 중간 저장 시각에 `APP_EXIT` 종료 후 유효 기준 판정 |
| 1-11 | Edge | NEW 측정 중 걷다가 25초 정지 | 정지 시점까지 버틴 시간, 걷기 자체는 멈춤 아님. 이동 10분 전이라 무효 `SHORT_MOVING_TIME` |
| 1-12 | AS8, FR-016, SC-004 | 첫 유효 측정 전 004 홈 | 잠금 화면 문구와 측정 시작 버튼, 나의 기록·설정 탭 사용 가능, 자유 러닝 진입점 없음 |
| 1-13 | FR-002, research R3 | DURATION 목표 없음 / 과거 WEIGHT / RECORD 목표 기록 없음 측정 run을 `POST /me/runs:sync` | 모두 수용. `goalSnapshot.goal`은 null / 시작 당시 WEIGHT 목표 복사(없으면 null) / `{RECORD, distanceMeters}` (001 계약 1.1.0). WEIGHT 프로필의 새 측정은 DURATION·`goal` null로 시작 |

### US2 체감 강도와 첫 여정

2026-11-06 규칙 개편: 첫 여정은 004 `JourneyRules.firstJourney`(VDOT, × 0.9)가 정하고 003은 이유 한 줄만 붙인다. 체감 강도는 결과를 바꾸지 않고 "시작" 하나로 정한다.

| # | 대상 | 입력 | 기대 결과 |
| --- | --- | --- | --- |
| 2-1 | AS1, FR-011 | 유효 측정 종료 | 측정값 셋 + 토끼 표정 5단계. 고르기 전 다음 불가 |
| 2-2 | AS2, FR-012·013 | 시간 고정 30분, 3km를 20분 | 늘리기 여정, 1단계 "30분 동안 3.97km", 이유 "3km를 20분에 달렸으니 30분 동안 3.97km부터 시작해요", 페이스 1km당 7분 33초 ±15초 |
| 2-3 | AS2, FR-012 | 거리 고정 10km, 4km를 26분 | 줄이기 여정, 1단계 "10km 75분 59초" |
| 2-4 | AS2, FR-012 | 시간 고정 30분, 10분에 1.1km(1km당 9분 5초) | 1단계 페이스가 1km당 8분 30초보다 느려 버티기 여정, 1단계 "쉬지 않고 9분" |
| 2-5 | AS7, FR-012 | 2-2와 같은 측정에 체감 1 / 5 | 두 경우 모두 같은 여정·1단계·이유 |
| 2-6 | FR-002, FR-012 | WEIGHT 프로필 목표로 새 측정 시작·추천 저장, 과거 `start.axis=WEIGHT` 측정 run의 추천·재제안 시도 | WEIGHT 프로필은 목표 없는 DURATION 측정(`goal` null, 종료 목표 없이 안전 상한)으로 시작하고 시간 고정 30분 여정을 제안. 과거 WEIGHT run은 추천을 `NOT_ALLOWED(axis)`로 거절하고 run과 시작 당시 목표 snapshot은 유지, 결과 재개 후보에서 제외 |
| 2-7 | AS8, FR-015 | 2-2에서 "시작" | `LadderReservation` `APPLIED`·`INITIAL_SELECTION`, `StageState` 현재 1·1단계 목표·페이스·여정 종류·`assessmentId` 저장. "조금 쉽게"·확인 화면 없음 |
| 2-8 | AS10, FR-024 | 시간 고정 30분 동안 8km, 3km를 20분 | 30단계로 최종 목표에 못 닿아 중간 목표 후보를 보이고 가장 큰 값이 기본. 고른 값이 여정 목표(`intermediateGoal=true`)로 저장 |
| 2-9 | AS6 | 저장 후 004 홈 | 현재 스테이지 1과 저장한 목표, 여정 종류 |
| 2-10 | Edge, R11 | 체감 강도 고르기 전 앱 종료 → 재실행 | 체감 강도 입력부터, 값은 run으로 다시 계산해 같음 |
| 2-11 | Edge, 002 FR-019 | 결과 저장 후 "시작" 전 설정에서 축 변경 | 기존 제안 `CANCELLED`, 같은 측정값으로 새 축 제안 표시. 측정 run이 없어도 축이 바뀌면 "시작"을 오래된 제안으로 거절 |
| 2-12 | Edge | 004가 지금 목표로 첫 여정을 풀지 못하는 측정 | 측정 결과는 남기고 "여정을 정할 수 없어요. 다시 재 주세요"와 "다시 재기" |

### US3 무효·재측정

1.6.0부터 재측정 새 여정은 확인 즉시 단계 1부터 시작한다. 교체 예약(`RESERVED`)·유지(`KEPT`)·번호 잇기·`ReselectionNotice`는 없다.

| # | 대상 | 입력 | 기대 결과 |
| --- | --- | --- | --- |
| 3-1 | AS1, FR-009·017 | 이동 9분 50초 / 10분 동안 280m 표본 | 무효 `SHORT_MOVING_TIME` / `SHORT_DISTANCE`, 체감 강도 질문 없음, "다시 재기"만, 잠금 유지 |
| 3-2 | AS2 | 정확도 30m 점이 이동 시간 60% | `POOR_GPS`, "신호가 좋은 곳에서 다시 재 봐요" |
| 3-3 | Edge | 측정 중 위치 권한 회수(`PERMISSION_REVOKED` fixture) | 기록 저장, 무효 `PERMISSION_REVOKED` |
| 3-4 | Edge, FR-021 | 무효 3회 연속(STOP + SHORT_DISTANCE) | "걷기는 멈춤이 아니에요"와 "걸어서라도 10분 동안 멈추지 말아요" 안내 강조, 임시 사다리 없음 |
| 3-5 | AS3, FR-018 | stage 있는 계정에서 스테이지 탭 달리기 선택 패널·설정 > 운동 목표 "실력 측정" | 첫 측정과 같은 방식, 결과 `type=REASSESSMENT`. 재측정 권유 알림 없음 |
| 3-6 | AS4, FR-019 | 늘리기 여정 중 30분에 5km 재측정 | "지금은 n단계 수준이에요" 안내만, 추천 기록 없음, 스테이지 그대로 |
| 3-7 | AS5, FR-019·020 | 같은 여정 중 10분에 1km 재측정 → "새 여정 시작" | 측정 기준 버티기 새 여정 제안. 시작하면 지금 여정은 `REASSESSMENT`로 끝나고 단계 1인 새 여정, 교체 이력 생성. 이전 run·사다리·측정 이력·XP·연속 기록 그대로 |
| 3-8 | AS5 | 3-7 제안에서 "지금 여정 계속" | 제안만 `CANCELLED`, 스테이지 그대로. 첫 측정 제안에는 이 키가 없고 닫히지 않음 |
| 3-9 | FR-019 | 3-7 제안 대기 중 다시 유효 재측정 | 앞 제안 `CANCELLED`, 마지막 제안만 대기 |
| 3-10 | 004 contracts §6 | 여정 마지막 단계에서 다음 목표 대기 중 재측정 | 수준 판단 없이 측정만 남기고 004 다음 목표 정하기로 `measurementId`를 넘김 |
| 3-11 | FR-018·022 | 마지막 러닝에서 14일 뒤 004 다음 목표 정하기 | 004 긴 휴식 안내와 "실력 다시 재기" 키(→ 003 재측정). 푸시 없음 |
| 3-12 | Edge | 004 규칙이 지금 여정과 측정값을 받지 못함 | 측정 결과는 남기고 "여정을 정할 수 없어요. 다시 재 주세요" |

### 서버 검증

| # | 요청 | 기대 결과 |
| --- | --- | --- |
| 4-1 | 유효 결과에 `perceivedExertion=null`로 `foundation:sync` | 422 `EXERTION_MISMATCH` |
| 4-2 | stage 있는 계정에 `type=FIRST` | 422 `FIRST_AFTER_STAGE` |
| 4-3 | 첫 측정 예약에 `choice=KEEP` | 422 `KEEP_NOT_ALLOWED` |
| 4-4 | golden fixture 출력 전체 sync 후 `GET /me/foundation` | 모두 수용, Room 값과 일치 |
| 4-5 | `goal=null`인 측정 결과·`estimatedTargetTimeMs`가 있는 RECORD 결과 `foundation:sync` | 모두 수용(001 계약 1.1.0) |
| 4-6 | 재측정 예약을 `RESERVED`로 보내거나 `choice=KEEP`·`KEPT` | 422 `RESERVATION_TRANSITION_INVALID`(1.6.0) |

## 3. 지표 확인

```sql
-- SC-001: 온보딩 완료 후 7일 안에 유효한 첫 측정을 끝낸 비율
SELECT avg((EXISTS (
  SELECT 1 FROM measurement_results m
  WHERE m.user_id = o.user_id AND m.valid AND m.type = 'FIRST'
    AND m.measured_at <= o.completed_at + interval '7 days'))::int)
FROM onboarding_progress o WHERE o.completed_at IS NOT NULL;

-- SC-003: 유효 측정 후 1분 안에 제안에 답한 비율(첫 측정 "시작" APPLIED, 재측정 "새 여정 시작"·"지금 여정 계속")
SELECT avg((r.selected_at - m.measured_at <= interval '1 minute')::int)
FROM ladder_reservations r JOIN measurement_results m ON m.id = r.measurement_id
WHERE m.valid AND r.selected_at IS NOT NULL;
```

SC-005(무효 후 3일 안 유효)·SC-006(첫 도전 통과율 60~85%)은 같은 표와 004·009가 저장한 판정으로 집계한다.

## 4. T062~T065 자동 통합 검증

004·005·006 구현이 반영된 뒤 실행하는 선택 테스트다. UI는 Robolectric으로 실행하므로 기기가 없어도 된다. 아래 명령은 bash 기준이며 PowerShell에서는 `./gradlew`를 `./gradlew.bat`로 바꾸고 줄 연결 없이 실행한다.

```bash
cd android
./gradlew :feature:prerun:testDebugUnitTest --tests '*PreRunStartRequestFactoryTest' --tests '*ObservePreRunStateTest' --tests '*RunModeSectionTest.측정*'
./gradlew :feature:tracking:testDebugUnitTest --tests '*AssessmentTrackingIntegrationTest' --tests '*RunRecoveryTest' --tests '*RunScreenTest'
./gradlew :core:data:testFakeDebugUnitTest --tests '*ReservationApplyIntegrationTest' --tests '*StageReplacementStartTest' --tests '*ObserveStageReplacementTest' --tests '*ObserveTodayRunPlanTest'
./gradlew :core:data:testServerDebugUnitTest --tests '*ReservationApplyIntegrationTest'
./gradlew :app:testFakeDebugUnitTest --tests '*PreRunAssessmentNavigationTest' --tests '*AssessmentStartIntegrationTest' --tests '*AssessmentFinishNavigationTest' --tests '*AssessmentRunSlotTest' --tests '*StageHomeNavigationTest'
./gradlew :feature:assessment:testDebugUnitTest --tests '*AssessmentEntryUiTest'
./gradlew :core:domain:test --tests '*Assessment*Test' --tests '*RunModePolicyTest'
./gradlew :core:fixtures:test --tests '*LadderRecommenderTest'
```

실제 서버 왕복·실기기 센서·TTS 음성 출력과 운영 지표 집계는 별도로 확인한다. 실행 결과와 테스트 대역의 경계는 [verification.md](verification.md)에 기록한다.
