# 003 기술 결정

기준일: 2026-10-19. 공통 스택·동기화·시간 규칙은 [001 research](../001-foundation/research.md)를 따르고, 여기에는 003에만 해당하는 결정과 spec의 초안 값·clarify 후보의 임시 기본값을 적는다.

## R1. 측정 진행의 역할 분담

- **Decision**: 005 측정 모드 시작 화면이 GPS 대기·러닝 방식 선택을 하고 `RunRepository.start`로 `kind=ASSESSMENT` run을 만든다. 006이 추적·중간 저장·멈춤 감지·TTS를 맡는다. 003은 `AssessmentPlanFactory.create(profile, type, clock)`로 만든 `AssessmentPlan`을 005에 넘기고, 006은 위치 갱신마다 `AssessmentEndPolicy.evaluate(plan, liveState)`를 호출해 종료·음성 이벤트를 받는다. 종료 뒤 003이 `MeasurementCalculator`로 결과를 계산한다.
- **Rationale**: 추적 로직을 003에 복제하지 않으면서 측정 규칙은 한 곳에 둔다. 순수 함수라 006 없이 fixture로 검증한다.
- **Alternatives considered**: 측정 전용 추적 서비스는 006 FR-005·007·029와 중복된다. 006 안에 측정 규칙을 넣으면 003 변경이 006 배포에 묶인다.

## R2. 측정 구성과 걷기·달리기 일정

- **Decision**: `experience=NEW`면 `WALK_RUN`, 그 외 `COMFORTABLE`(FR-001). `WALK_RUN`은 달리기 1분으로 시작해 걷기 1분과 번갈아 하며, 구간 경계는 출발부터의 경과 시간으로 정한다. 구간이 바뀔 때마다 음성 이벤트를 낸다. 일정은 `AssessmentPlan.segments`로 미리 만들어 재현 가능하게 한다.
- **Rationale**: 일정이 경과 시간에만 의존하면 같은 샘플에서 같은 구간이 나온다(FR-010). 걷기는 멈춤이 아니므로 이동 시간으로 경계를 정할 이유가 없다.
- **Alternatives considered**: 속도로 달리기·걷기를 감지하는 방식은 결과가 기기 센서에 따라 달라진다.

## R3. 종료 목표·안전 상한 확정과 `GoalSnapshot`

- **Decision**: 측정 시작 시 다음을 확정해 run `goalSnapshot`(`kind=ASSESSMENT`)과 `MeasurementResult.axis`·`goal`에 복사한다.

  | 축 | 종료 목표 | `goalSnapshot.goal` |
  | --- | --- | --- |
  | DURATION | `goal.durationMs`가 있으면 그 시간, 없으면 없음 | 값이 있으면 `{DURATION, durationMs}`, 없으면 null |
  | DISTANCE | `goal.distanceMeters`가 있으면 그 거리, 없으면 없음 | 값이 있으면 `{DISTANCE, distanceMeters}`, 없으면 null |
  | RECORD | `targetDistanceMeters` | `{RECORD, distanceMeters, targetTimeMs?}` |
  | WEIGHT | 없음 | 과거 측정 run의 snapshot에 프로필 `goal`을 그대로 보존(`{WEIGHT, targetWeightKg?, periodWeeks?}` 또는 null). 새 측정은 `ProfileStageTarget`으로 DURATION·목표 없음으로 시작한다(2026-10-29) |

  안전 상한은 NEW 30분, 그 외 90분이고 `safetyLimitMs`에 넣는다. 시간 목표는 쉬지 않고 버틴 시간(R4)으로, 거리 목표는 누적 거리로, 안전 상한은 경과 시간으로 판단한다.
- **Rationale**: FR-002는 시작 때 축·목표·상한을 고정한다. 재측정도 시작 시점에 적용 중인 값을 쓴다.
- **001 계약 1.1.0**: `GoalSnapshot.goal`은 nullable이고 `Goal` 하위 필드(RECORD `targetTimeMs`, WEIGHT `targetWeightKg`·`periodWeeks`)는 선택이다. 목표가 없거나 일부만 있는 러닝 기록과 과거 WEIGHT 측정 run·결과도 서버 `POST /me/runs:sync`·`foundation:sync`에서 받아야 한다. 신규 측정 계획은 러닝 스테이지 세 축만 쓰고 WEIGHT 프로필은 목표 없는 DURATION으로 해석한다. 과거 WEIGHT run의 사다리 제안은 만들지 않는다.
- **Alternatives considered**: 목표가 없을 때 안전 상한을 시간 목표로 넣는 방식은 목표 도달과 안전 상한 종료 사유를 구분하지 못한다.

## R4. 멈춤 판정과 쉬지 않고 버틴 시간

- **Decision**: 멈춤은 006 멈춤(판정 제외) 감지와 같은 기준(1.5km/h 미만 5초, 초안)으로 감지한다(FR-006. 2026-11-06 자동 일시정지 제거로 "설정과 무관하게"라는 조건은 지웠다). 멈춘 상태가 20초 이어지면 그 멈춤이 시작된 시각에 측정을 끝낸다(`endReason=STOP`). `sustainedMs`는 출발부터 종료 기준 시각(20초 멈춤의 시작 또는 다른 종료 시각)까지의 이동 시간이다. 20초 미만의 짧은 멈춤은 측정을 끊지 않고, 그 구간 시간만 `sustainedMs`에서 뺀다.
- **Rationale**: spec FR-008의 "첫 멈춤"을 20초 미만 멈춤까지 포함해 읽으면 신호 대기 한 번에 버틴 시간이 끊기면서 측정은 계속되는 모순이 생긴다. 측정을 끝내는 멈춤만 "첫 멈춤"으로 본다.
- **확인 필요(후속: 003 clarify)**: 20초 미만 멈춤을 버틴 시간에서 빼는지, 버틴 시간을 그 멈춤에서 끊는지. 확정 전까지 위 기본값을 쓴다.
- **Alternatives considered**: 경과 시간을 그대로 쓰면 멈춘 시간이 버틴 시간에 들어간다.

## R5. 앱 종료 공백과 권한 회수

- **Decision**: 006 FR-005의 10초 중간 저장을 그대로 쓴다. 앱이 꺼진 공백은 006이 001 계약 1.1.0 `Tracking.segments`에 `APP_GAP` 구간으로 남기고 003은 이 구간을 읽는다. 다시 열었을 때 공백이 20초 이하이면 이어서 재고, 쉬지 않고 버틴 시간의 연속은 끊지 않되 공백 시간 자체는 이동 시간·버틴 시간에 더하지 않는다(일반 러닝의 FR-038 연속 구간을 끊는 006 규칙과 다른 측정 전용 규칙). 20초를 넘으면 마지막 중간 저장 시각에 끝내고 `endReason=APP_EXIT`로 남긴 뒤 유효 기준으로 판정한다. 위치 권한 회수는 `endReason=PERMISSION_REVOKED`, 무조건 무효다.
- **Rationale**: 003 FR-009·Edge Case와 006 FR-005의 문구가 같다.
- **Alternatives considered**: 공백 동안 거리를 보간하는 방식은 006 FR-007(임의로 메우지 않음)과 어긋난다.

## R6. 유효성 판정과 무효 사유 코드

- **Decision**: 001 `MeasurementResult.invalidReason`에 다음 코드 중 하나를 넣는다. 여러 개면 위 순서로 첫 번째를 쓴다.

  | 코드 | 조건(초안) | 안내 |
  | --- | --- | --- |
  | `PERMISSION_REVOKED` | 권한 회수 중단 | 위치 권한을 켜고 다시 재요 |
  | `POOR_GPS` | 신호 불량 구간이 이동 시간의 50% 이상 | "신호가 좋은 곳에서 다시 재 봐요" |
  | `SHORT_MOVING_TIME` | 이동 시간 3분 미만 | 3분 이상 달려요 |
  | `SHORT_DISTANCE` | 거리 300m 미만 | 300m 이상 달려요 |

  신호 불량은 006 FR-007의 판정을 그대로 쓴다. 006이 수치를 정하기 전 임시 기준은 경로 점 `accuracyMeters > 20m`(005 GPS 잡힘 기준과 같음)이고, 비율은 이동 시간 가중으로 계산한다.
- **Rationale**: 001 계약이 단일 String이라 우선순위가 필요하다. 사용자가 먼저 해결해야 하는 원인을 앞에 둔다.
- **Alternatives considered**: 사유 목록 저장은 001 개정이 필요하다.

## R7. 편한 페이스

- **Decision**: `COMFORTABLE`은 이동 시간 ÷ 거리(초/km). `WALK_RUN`은 R2 일정의 달리기 구간에 속한 이동 시간과 거리만 쓴다. 거리 0이면 null(유효 측정은 300m 이상이라 실제로는 값이 있다). GAP 보정은 하지 않는다.
- **Rationale**: FR-008과 Assumptions(GAP 미적용 초안).
- **확인 필요(후속: 003 clarify, checklist 후보 3)**: 편한 페이스에 GAP를 적용할지. 확정 전까지 미적용.
- **Alternatives considered**: 전체 평균(걷기 포함)은 NEW 사용자의 러닝 페이스를 과소평가한다.
- **예상 기록 저장**: RECORD 축 유효 측정에서 측정 거리가 목표 거리보다 짧으면 `ExpectedRecord`(편한 페이스 × 목표 거리 km, 초 단위 올림)를 001 계약 1.1.0 `MeasurementResult.estimatedTargetTimeMs`에 측정 때 저장한다. 목표 거리에 닿은 측정은 009 목표 거리 실측 기록을 쓰므로 null이다(spec Edge Case). 다른 축·무효 측정도 null이다. 011과 002 설정 화면은 이 값을 다시 계산하지 않고 읽는다. `LadderRecommender`의 RECORD 기본값도 같은 `ExpectedRecord`를 쓴다.

## R8. 시작 스테이지 추천 계산

- **Decision**: `LadderRecommender`가 아래 순서로 계산한다. 증가분·범위는 `LadderRules`(004 FR-007·FR-010)에서 읽는다. `LadderRules`는 003이 `core/domain/stage`에 interface로 선언하고 004가 구현한다. 003 테스트는 같은 interface의 `FakeLadderRules`를 쓰고 `LadderRecommender`는 fixture에 의존하지 않는다.
  1. 기본값: DURATION은 `sustainedMs × 0.8`, DISTANCE는 `distanceMeters × 0.8`, RECORD는 `comfortablePace × 목표 거리 km × 1.05`. WEIGHT는 사다리 추천 대상이 아니다.
  2. 체감 강도 4~5면 한 칸 쉽게: DURATION −2분, DISTANCE −0.3km, RECORD +1분.
  3. "조금 쉽게"를 고르면 2의 결과에서 한 칸 더 쉽게.
  4. 각 단계 뒤 004 범위로 맞춤: 시간 1~120분, 거리 100m~42.195km, 기록 1초 이상.
  5. 표시·저장 단위로 맞춤: DURATION은 분 단위 내림, DISTANCE는 10m 단위 내림, RECORD는 초 단위 올림. 맞춘 뒤 다시 범위를 적용한다.

  목표 페이스 범위는 편한 페이스 ±15초/km. 이유 한 줄은 템플릿(`"{측정값}을 쉬지 않고 달렸으니 {목표}부터 시작해요"`, 체감 강도 조정 시 "힘들었다고 해서 한 칸 쉽게 잡았어요" 추가)으로 만들고 코치 규칙 검사를 통과해야 한다.
- **Rationale**: spec 예시(20분 → 16분, 300m → 240m → 최저 100m)를 그대로 재현하고, 쉽게 잡는 방향의 반올림으로 첫 도전 통과율(SC-006)을 지킨다. 같은 입력이면 같은 출력이다(SC-002).
- **Alternatives considered**: 반올림 없이 원값 저장은 화면 표시와 저장값이 달라진다.
- **확인 필요(후속: 004)**: 004 FR-007은 RECORD 단계의 페이스 중심을 "목표 기록 ÷ 목표 거리"로 잡는데, 003 FR-013은 첫 단계를 편한 페이스 ±15초로 잡는다. 1단계 목표 기록이 예상 기록의 105%라 두 중심이 다르다. 임시로 첫 단계는 003 규칙, 2단계부터는 004 규칙을 쓴다.

## R9. 사다리 추천·교체 예약 전이

- **Decision**: 001 `LadderReservation`을 다음처럼 쓴다.
  - 유효 측정 + 체감 강도 저장 시 `AWAITING_SELECTION` 생성. 첫 측정은 `boundary=INITIAL_SELECTION`, 재측정은 `NEXT_STAGE_RUN`.
  - 첫 측정 선택(`DEFAULT`/`EASIER`): `selectLadder`가 같은 트랜잭션에서 `StageState`(현재 스테이지 1)을 만들고 `APPLIED`.
  - 재측정 "새로 짜기": `RESERVED`. 기존 `RESERVED`는 `CANCELLED`(마지막 선택만 적용).
  - 재측정 "지금 스테이지 유지": `choice=KEEP`, `KEPT`. 기존 `RESERVED`는 `CANCELLED`. 001 목표 변경 예약은 건드리지 않는다.
  - 새 유효 측정으로 새 `AWAITING_SELECTION`이 생기면 같은 사용자의 이전 `AWAITING_SELECTION`은 `CANCELLED`. 기존 `RESERVED`는 새 결과에서 무언가를 고를 때까지 유지한다.
  - 무효 측정은 예약을 만들거나 바꾸지 않는다.
  - 선택 전 적용 중인 축·목표 값이 바뀌면(첫 사다리 확정 전 즉시 변경, 재측정 결과 선택 전 월요일 적용) 기존 `AWAITING_SELECTION`을 `CANCELLED`하고 같은 `measurementId`로 새 제안을 만든다. 값이 바뀌었는지는 004 `LadderReplacementRule.checkReservation`으로 판단한다.
  - `RESERVED` 적용은 004가 다음 스테이지 러닝 출발 트랜잭션(`StageRepository.prepareStart`)에서 한다. 적용할 축·목표 값이 추천 당시와 다르면 취소한다(004 FR-033). 이 판단은 004 `LadderReplacementRule.checkReservation`(`Keep`/`Cancel`)이 소유하고 003은 같은 함수를 부른다. 003은 같은 판단을 따로 구현하지 않는다. 주간 빈도만 바뀐 경우는 유지한다.
  - 취소 뒤 재선택 안내는 003이 만든다. 004 `TodayRunPlan.reselectionRequired`가 true면 app 모듈이 003 `ReselectionNotice`를 스테이지 홈에 넣고, 사용자가 "다시 고르기"를 누르면 003이 취소된 예약의 측정값과 지금 적용 중인 목표로 새 `AWAITING_SELECTION`을 만들어 제안 화면으로 보낸다.
- **Rationale**: FR-019·FR-020과 001 data-model §10의 전이를 그대로 따른다.
- **Alternatives considered**: 축·목표 변경 예약이 생기는 순간 바로 취소하면, 예약 적용일 전에 시작하는 러닝에서 쓸 수 있는 교체까지 사라진다.

## R10. 시작 스테이지 번호

- **Decision**: 첫 측정은 1. 재측정은 예약 시 `startStageNumber=null`로 두고, 004가 적용 시점의 실제 도달한 현재 스테이지 +1로 확정한다(FR-020). 실패한 도전 대상 번호와 같은 경계의 기존 승급은 더하지 않는다.
- **Rationale**: 적용 전 승급이 있으면 번호가 바뀐다.
- **Alternatives considered**: 예약 시 번호 확정은 AS9(스테이지 8 실패 후 스테이지 9 시작)와 승급 후 적용의 경우를 함께 만족하지 못한다.

## R11. 체감 강도 입력 전 앱 종료

- **Decision**: 무효 측정은 종료 즉시 `MeasurementResult(valid=false)`를 저장한다. 유효 측정은 체감 강도를 고를 때 저장한다(001 규칙상 유효면 체감 강도 필수). 그 전까지는 "`kind=ASSESSMENT`이고 `endedAt`이 있지만 `MeasurementResult`가 없는 run"을 체감 강도 대기 상태로 본다. 앱을 다시 열면 이 run을 찾아 `MeasurementCalculator`로 값을 다시 계산하고 체감 강도 입력부터 보여 준다. 다른 기기에서도 run이 동기화돼 있으면 같은 방식으로 이어 간다.
- **Rationale**: 계산이 결정적이라 중간 결과를 따로 저장할 필요가 없고 001 계약을 바꾸지 않는다.
- **Alternatives considered**: `perceivedExertion=null`인 유효 결과 저장은 001 검증 규칙에 어긋난다. 003 전용 임시 표는 동기화 대상을 늘린다.

## R12. 3회 연속 무효 안내

- **Decision**: `InvalidStreakAdvisor`가 측정 시각 순으로 마지막 유효 측정 이후의 무효 결과를 센다. 3회 이상이면 가장 많이 나온 사유에 맞는 안내를 강조한다. `POOR_GPS`는 하늘이 트인 장소 안내, `endReason=STOP`이면서 `SHORT_MOVING_TIME`·`SHORT_DISTANCE`면 "걷기는 멈춤이 아니에요"와 걷기·달리기 섞기(1분/1분) 권유. 구성은 사용자가 바꾸지 않으며 안내만 한다. 첫 유효 측정 전에는 임시 사다리를 만들지 않는다.
- **Rationale**: FR-021. 별도 저장 없이 측정 이력에서 계산한다.
- **확인 필요(후속: 003 clarify)**: 걷기·달리기 섞기를 "권한다"가 NEW가 아닌 사용자의 측정 구성을 바꾸는 선택지를 뜻하는지. 임시로 안내 문구만 보여 주고 구성은 FR-001대로 둔다.

## R13. 음성 문구

- **Decision**: phrase key `assessment.start`("편하게 달려요, 숨이 차면 속도를 줄여요"), `assessment.segment.run`, `assessment.segment.walk`, `assessment.goal_reached`, `assessment.safety_limit`, `assessment.stopped`와 추천 이유 문구 key를 001 `PhraseRegistry`에 등록해 `checkCoachPhrases` 검사 대상에 넣는다. `shared/coach/coach-rules.json`은 규칙 원본이라 003이 고치지 않는다. 006 TTS가 재생한다. 시작 문구는 20자를 넘어 TTS 실측 검사가 필요하다.
- **Rationale**: 001 FR-023. 측정 문구도 같은 checker를 통과해야 한다.
- **확인 필요(후속: 001 코치 규칙)**: 시작 문구가 실측 3초를 넘거나 쉼표로 이어진 두 절을 "한 문장"으로 인정하지 않으면 spec FR-003 문구를 고쳐야 한다.

## R14. 서버 검증

- **Decision**: 서버 `MeasurementValidationPolicy`는 `foundation:sync`에서 구조만 검증한다. 참조 run이 `kind=ASSESSMENT`이고 같은 사용자 소유인지, `valid`와 `perceivedExertion`·`invalidReason`의 조합, `invalidReason` 코드, `type=FIRST`가 사용자당 첫 유효 측정 이전에만 오는지, 예약의 `choice=KEEP`이 `REASSESSMENT`에만 있는지, 상태 전이(R9)를 본다. 추천 수치는 다시 계산하지 않는다.
- **Rationale**: 001 결정대로 서버는 Android 모듈을 가져오지 않는다. 계산 결과의 의미 일치는 `AssessmentFixtures`의 golden 입력·출력을 서버 테스트가 그대로 sync해 거절되지 않는지로 확인한다.
- **Alternatives considered**: 서버에 계산기를 복제하면 두 구현의 반올림 차이로 정상 결과가 거절될 수 있다.

## R15. 성공 기준 측정

- **Decision**: SC-001·SC-005는 `measurement_results.measured_at`과 002 `onboarding_progress.completed_at`으로 SQL 집계한다. SC-002는 golden fixture 테스트, SC-003은 `measuredAt`(run 종료)과 예약 `selectedAt`의 차이, SC-004는 잠금 화면 UI test, SC-006은 004·009가 저장한 첫 도전 판정으로 집계한다.
- **Rationale**: 별도 수집 없이 저장 데이터로 계산한다.

## R16. 초안 값 모음

`AssessmentRules` 한 곳에 상수로 둔다. 바뀌면 spec 개정 → 상수 → golden fixture 순으로 고친다.

| 항목 | 임시 기본값 | 근거 |
| --- | --- | --- |
| 측정 구성 | NEW 달리기 1분·걷기 1분, 그 외 편한 페이스 | FR-001 |
| 안전 상한 | NEW 30분, 그 외 90분 | FR-002 |
| 멈춤 종료 | 20초 | FR-006 |
| 무효 기준 | 이동 3분·거리 300m 미만, 신호 불량 50% 이상, 권한 회수 | FR-009 |
| 신호 불량 판정 | 006 기준, 확정 전 정확도 20m 초과 | R6 |
| 추천 비율 | 시간·거리 80%, 기록 줄이기 예상 기록 +5% | FR-012, clarify 후보 1 |
| 체감 강도 조정 | 4~5에서 한 칸 쉽게 | FR-012 |
| 목표 페이스 범위 | 편한 페이스 ±15초/km | FR-013 |
| 연속 무효 강조 | 3회 | FR-021 |
| 체크인 | 측정에서는 묻지 않음 | FR-007, clarify 후보 2 |
| 워치 단독 | 제공하지 않음 | FR-007 |
| GAP | 편한 페이스에 미적용 | Assumptions, clarify 후보 3 |
