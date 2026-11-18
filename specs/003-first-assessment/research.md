# 003 기술 결정

기준일: 2026-10-19. 공통 스택·동기화·시간 규칙은 [001 research](../001-foundation/research.md)를 따르고, 여기에는 003에만 해당하는 결정과 spec의 초안 값·clarify 후보의 임시 기본값을 적는다.

## R1. 측정 진행의 역할 분담

- **Decision**: 005 측정 모드 시작 화면이 GPS 대기·러닝 방식 선택을 하고 `RunRepository.start`로 `kind=ASSESSMENT` run을 만든다. 006이 추적·중간 저장·멈춤 감지·TTS를 맡는다. 003은 `AssessmentPlanFactory.create(profile, type, clock)`로 만든 `AssessmentPlan`을 005에 넘기고, 006은 위치 갱신마다 `AssessmentEndPolicy.evaluate(plan, liveState)`를 호출해 종료·음성 이벤트를 받는다. 종료 뒤 003이 `MeasurementCalculator`로 결과를 계산한다.
- **Rationale**: 추적 로직을 003에 복제하지 않으면서 측정 규칙은 한 곳에 둔다. 순수 함수라 006 없이 fixture로 검증한다.
- **Alternatives considered**: 측정 전용 추적 서비스는 006 FR-005·007·029와 중복된다. 006 안에 측정 규칙을 넣으면 003 변경이 006 배포에 묶인다.

## R2. 측정 구성 (2026-11-09 개정)

- **Decision**: 새 측정은 경험과 관계없이 `configuration=COMFORTABLE`로 시작한다. `experience=NEW`(처음 달려요)도 다른 경험과 같은 종료 목표와 안전 상한 90분을 쓰고, 경험으로 나누는 값은 없다(R3). 걷기·달리기 구간 일정(`AssessmentPlan.segments`)과 구간 전환 음성은 만들지 않는다(빈 목록). `WALK_RUN`은 2026-11-09 전에 저장된 측정 결과·run을 읽기 위해 001 enum에 그대로 남기고 새로 쓰지 않는다. 그 측정은 R7·R8에서 `COMFORTABLE`과 같이 계산한다.
- **Rationale**: spec FR-001·FR-013(2026-11-09)으로 처음 달려요도 쉬지 않고 달리고 여정 규칙도 같아져서, 구성 값으로 계산을 나눌 이유가 없다. 새 enum 값을 만들면 001 계약·서버·Room·011 계열 키를 함께 바꿔야 하고, 안전 상한도 이미 계약에 있는 `RunStart.safetyLimitMs`에 같은 90분을 넣으면 된다.
- **Alternatives considered**: 처음 달려요용 새 구성 값(예: `TEN_MINUTES`)은 001 계약 개정이 필요하고 계산이 같아 얻는 것이 없다. `WALK_RUN`을 지우면 이전 측정 행을 읽지 못한다.
- **이전 결정(2026-10-19~11-08)**: `experience=NEW`면 `WALK_RUN`(달리기 1분·걷기 1분을 출발부터의 경과 시간으로 번갈아 하고 구간마다 음성 이벤트), 그 외 `COMFORTABLE`이었다.

## R3. 종료 목표·안전 상한 확정과 `GoalSnapshot`

- **Decision**: 측정 시작 시 다음을 확정해 run `goalSnapshot`(`kind=ASSESSMENT`)과 `MeasurementResult.axis`·`goal`에 복사한다.

  | 축 | 종료 목표 | `goalSnapshot.goal` |
  | --- | --- | --- |
  | DURATION | `goal.durationMs`가 있으면 그 시간, 없으면 없음 | 값이 있으면 `{DURATION, durationMs}`, 없으면 null |
  | DISTANCE | `goal.distanceMeters`가 있으면 그 거리, 없으면 없음 | 값이 있으면 `{DISTANCE, distanceMeters}`, 없으면 null |
  | RECORD | `targetDistanceMeters` | `{RECORD, distanceMeters, targetTimeMs?}` |
  | WEIGHT | 없음 | 과거 측정 run의 snapshot에 프로필 `goal`을 그대로 보존(`{WEIGHT, targetWeightKg?, periodWeeks?}` 또는 null). 새 측정은 `ProfileStageTarget`으로 DURATION·목표 없음으로 시작한다(2026-10-29) |

  안전 상한은 경험과 관계없이 90분(2026-11-09 변경, 이전 NEW 30분)이고 `safetyLimitMs`에 넣는다. 축·목표는 위 표대로 `goalSnapshot`과 `MeasurementResult.axis`·`goal`에 기록하고 `AssessmentEndPolicy`가 종료 목표로 쓴다. 다만 목표 도달은 이동 시간(R4의 20초 미만 짧은 멈춤과 R5의 앱 공백을 뺀 시간)이 10분 이상일 때만 끝낸다. 목표 거리가 1km처럼 짧아 10분 전에 닿아도 바로 끝내면 무효 기준(이동 10분)에 걸리기 때문이다(spec FR-002). 시간 목표는 쉬지 않고 버틴 시간(R4)으로, 거리 목표는 누적 거리로, 안전 상한은 경과 시간으로 판단한다. 종료 판정은 경험·축과 관계없이 "목표 도달 AND 이동 시간 ≥ 10분"이다. 예: 거리 1km 목표를 이동 6분에 채우면 이동 10분에 `GOAL`로 끝나고, 시간 5분 목표는 버틴 시간 5분에 닿아도 이동 10분에 끝난다. 시간 20분 목표처럼 목표가 10분보다 길면 목표 도달 시점에 끝난다. 목표에 닿은 순간에는 음성을 내지 않고, "목표 도달" 음성은 실제로 끝나는 시점에 한 번만 낸다(새 cue 종류를 만들지 않는다). 그사이 HUD의 남은 값은 이동 10분까지 남은 시간을 보여 준다(FR-004).
- **Rationale**: FR-002는 시작 때 축·목표·상한을 고정한다. 재측정도 시작 시점에 적용 중인 값을 쓴다.
- **001 계약 1.1.0**: `GoalSnapshot.goal`은 nullable이고 `Goal` 하위 필드(RECORD `targetTimeMs`, WEIGHT `targetWeightKg`·`periodWeeks`)는 선택이다. 목표가 없거나 일부만 있는 러닝 기록과 과거 WEIGHT 측정 run·결과도 서버 `POST /me/runs:sync`·`foundation:sync`에서 받아야 한다. 신규 측정 계획은 러닝 목표 종류 세 가지(DURATION·DISTANCE·RECORD)만 종료 목표로 쓰고 WEIGHT 프로필은 목표 없는 DURATION 측정으로 해석한다. 스테이지 축은 이와 별개로 시간 고정·거리 고정 둘이다(002 FR-027·FR-028). 과거 WEIGHT run의 사다리 제안은 만들지 않는다.
- **Alternatives considered**: 목표가 없을 때 안전 상한을 시간 목표로 넣는 방식은 목표 도달과 안전 상한 종료 사유를 구분하지 못한다.

## R4. 멈춤 판정과 쉬지 않고 버틴 시간

- **Decision**: 멈춤은 006 멈춤(판정 제외) 감지와 같은 기준(1.5km/h 미만 5초, 초안)으로 감지한다(FR-006. 2026-11-06 자동 일시정지 제거로 "설정과 무관하게"라는 조건은 지웠다). 멈춘 상태가 20초 이어지면 그 멈춤이 시작된 시각에 측정을 끝낸다(`endReason=STOP`). `sustainedMs`는 출발부터 종료 기준 시각(20초 멈춤의 시작 또는 다른 종료 시각)까지의 이동 시간이다. 20초 미만의 짧은 멈춤은 측정을 끊지 않고, 그 구간 시간만 `sustainedMs`에서 뺀다. (2026-11-13) 직접 일시정지는 멈춤으로 보지 않는다. `MeasurementCalculator`는 `Pause`를 `sustainedMs`에서 빼기만 하고 자르는 기준에는 `STOPPED_EXCLUDED`만 쓴다. 019 FR-008로 엔진이 일시정지 중 멈춤 시간을 세지 않게 되면서 화면과 결과가 어긋나지 않게 맞췄다.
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
  | `SHORT_MOVING_TIME` | 이동 시간 10분 미만(2026-11-06 변경) | 10분 이상 달려요 |
  | `SHORT_DISTANCE` | 거리 300m 미만 | 300m 이상 달려요 |

  신호 불량은 006 FR-007의 판정을 그대로 쓴다. 006이 수치를 정하기 전 임시 기준은 경로 점 `accuracyMeters > 20m`(005 GPS 잡힘 기준과 같음)이고, 비율은 이동 시간 가중으로 계산한다.
- **Rationale**: 001 계약이 단일 String이라 우선순위가 필요하다. 사용자가 먼저 해결해야 하는 원인을 앞에 둔다.
- **Alternatives considered**: 사유 목록 저장은 001 개정이 필요하다.

## R7. 편한 페이스

- **Decision**: 구성과 관계없이 이동 시간 ÷ 거리(초/km)다(2026-11-09 변경: `WALK_RUN`의 달리기 구간만 쓰던 계산 폐기). 이전 `WALK_RUN` 측정도 다시 계산하면 같은 식을 쓴다. 거리 0이면 null(유효 측정은 300m 이상이라 실제로는 값이 있다). GAP 보정은 하지 않는다. `MeasurementComputation`에 가장 긴 달리기 구간(`longestRun*`)은 두지 않는다.
- **Rationale**: FR-008과 Assumptions(GAP 미적용 초안). 처음 달려요도 쉬지 않고 달리므로 달리기 구간을 따로 고를 이유가 없다.
- **확인 필요(후속: 003 clarify, checklist 후보 3)**: 편한 페이스에 GAP를 적용할지. 확정 전까지 미적용.
- **Alternatives considered**: 달리기 구간만 쓰는 이전 방식은 일정 구간이 없는 새 측정에 적용할 수 없다.
- **예상 기록 저장**: 프로필 목표가 RECORD(거리 고정 + 목표 기록)인 유효 측정에서 측정 거리가 목표 거리보다 짧으면 `ExpectedRecord`(측정 기록의 VDOT로 환산한 목표 거리 예상 기록, 초 단위 올림, 2026-11-06 변경)를 001 계약 1.1.0 `MeasurementResult.estimatedTargetTimeMs`에 측정 때 저장한다. 목표 거리에 닿은 측정은 009 목표 거리 실측 기록을 쓰므로 null이다(spec Edge Case). 다른 축·무효 측정도 null이다. 011과 002 설정 화면은 이 값을 다시 계산하지 않고 읽는다. VDOT 식은 004 `JourneyRules.vdot` 하나만 쓰고 003에 복제하지 않는다(거리 고정 1단계 계산과 같은 구현).

## R8. 첫 여정 1단계 계산 (2026-11-06 개편)

- **Decision**: 004 `JourneyRules.firstJourney`가 아래 순서로 계산한다(2026-11-06 결정: 계산은 004 한 곳). 003 `LadderRecommender`는 그 결과(`JourneyPreview`)에 이유 한 줄을 붙여 `LadderRecommendation`으로 옮기기만 하고 VDOT·0.9 환산·걷기 판별을 다시 하지 않는다. 입력은 측정 결과와 002 `ProfileStageTarget`(스테이지 축, 고정값, 목표 기록)이다(2026-11-09: 가장 긴 달리기 구간 입력 폐기). 체감 강도는 입력으로 받지 않는다. 0.9·1km당 8분 30초·±15초/km는 004 `StageRuleConfig`에 있다.
  1. VDOT: 측정 기록(`distanceMeters`, `sustainedMs`)으로 Daniels–Gilbert 식의 VDOT를 구한다(v = d/t m/min, VO2 = −4.60 + 0.182258v + 0.000104v², pct = 0.8 + 0.1894393e^(−0.012778t) + 0.2989558e^(−0.1932605t), VDOT = VO2/pct). 식은 004의 여정 규칙과 같은 구현 하나만 쓴다.
  2. 기본 경로: 시간 고정은 고정 시간에 대한 VDOT 예상 거리 × 0.9를 10m 단위로 내려 늘리기 여정 1단계 거리로, 거리 고정은 고정 거리에 대한 VDOT 예상 기록 ÷ 0.9를 1초 단위로 올려 줄이기 여정 1단계 기록으로 정한다.
  3. 걷기 판별: 2의 1단계 목표 페이스가 1km당 8분 30초보다 느리면 버티기 여정으로 간다. 1단계는 `sustainedMs`(시간 고정) 또는 `distanceMeters`(거리 고정) × 0.9, 마지막 단계는 고정값이다. 처음 달려요 측정과 이전 `WALK_RUN` 측정도 같은 판별을 쓰고, 구성만으로 버티기 여정을 고르지 않는다(2026-11-09 변경). 버티기 1단계가 이미 고정값 이상이면 2의 기본 경로를 쓴다(spec Edge Case).
  4. 004 상한(고정 시간 240분, 고정 거리 42.195km. 2026-11-16 120분에서 올림)과 단위(거리 10m 내림, 기록 1초 올림, 버티기 시간 1초 내림)로 맞춘다.
  5. 30단계로 최종 목표(버티기는 고정값)에 닿지 못하면 `JourneyPreview.intermediateOptions`에 004 FR-010 이정표 후보를 담는다(기본 선택 = 가장 큰 값). 003 첫 여정 화면은 이 후보가 있을 때만 004 다음 목표 정하기와 같은 선택 UI로 보여 주고, 고른 값을 "시작" 때 여정 목표(`journeyGoal`)로 001 `selectLadder` → 004 `createInitialLadder`에 넘긴다(spec FR-024).

  목표 페이스 범위는 폭 ±15초/km이고 중심은 늘리기 여정이면 1단계 거리 ÷ 고정 시간, 줄이기 여정이면 1단계 기록 ÷ 고정 거리, 버티기 여정이면 편한 페이스다. 004 FR-007의 단계별 재중심과 같은 기준이라 1단계와 2단계의 중심이 어긋나지 않는다. 이유 한 줄은 템플릿(`"{측정 거리}를 {측정 시간}에 달렸으니 {1단계 목표}부터 시작해요"`, 버티기는 `"{측정값}을 쉬지 않고 달렸으니 {1단계 목표}부터 늘려 가요"`)으로 만들고 코치 규칙 검사를 통과해야 한다. VDOT 값은 화면에 보여 주지 않는다.
- **Rationale**: spec 예시(3km/20분 → 30분 동안 3.97km, 4km/26분 → 10km 75:59)를 그대로 재현한다. 처음부터 고정값을 달리고 페이스를 줄여 가는 구조라 단계마다 같은 거리·시간을 달린다. 같은 입력이면 같은 출력이다(SC-002).
- **Alternatives considered**: 예전 규칙(측정값 비율로 1단계를 잡고 체감 강도·시작 강도 선택으로 한 칸씩 쉽게 잡기)은 2026-11-06 스테이지 규칙 개편(S15P31E104-461)에서 VDOT 환산으로 바꿨다. 고정값을 처음부터 달리는 구조에서는 측정값 비율보다 같은 고정값의 예상 기록이 기준으로 맞다.

## R9. 여정 추천 기록 전이 (2026-11-06 개편)

- **Decision**: 001 `LadderReservation`을 다음처럼 쓴다. 상태 표는 data-model §3.
  - 첫 측정: 유효 측정 + 체감 강도 저장 시 `AWAITING_SELECTION`(`boundary=INITIAL_SELECTION`). "시작"을 누르면 `selectLadder`가 고른 중간 목표(있을 때)와 함께 같은 트랜잭션에서 `StageState`(현재 스테이지 1)를 만들고 `APPLIED`.
  - 재측정: 004 `ReassessmentLevelRule.evaluate`가 수준(`AtStage(n)` / `BelowFirstStage(preview)`)을 계산하고 003 `ReassessmentEvaluator`는 그 결과를 `ReassessmentOutcome`으로 옮긴다(새 여정 미리보기에는 `LadderRecommender`로 이유 한 줄을 붙인다). 수준이 현재 여정 1단계 이상이면 추천 기록을 만들지 않고 수준만 안내한다. 1단계보다 낮으면 `AWAITING_SELECTION`을 만들고, "새 여정 시작"이면 같은 트랜잭션에서 지금 여정을 끝내고 새 여정(1단계)을 만든 뒤 `APPLIED`, "지금 여정 계속"이면 `CANCELLED`.
  - 새 유효 측정으로 새 판단이 나오면 이전 `AWAITING_SELECTION`은 `CANCELLED`. 무효 측정은 아무것도 바꾸지 않는다.
  - 답하기 전 적용 중인 축·고정값·목표 기록이 바뀌면 기존 `AWAITING_SELECTION`을 `CANCELLED`하고 같은 `measurementId`로 다시 판단한다. 비교는 003 `PendingProposalRefresher`가 `ProfileStageTarget`으로 한다.
  - `RESERVED`·`KEPT`, 다음 스테이지 러닝 경계 적용, 004 `LadderReplacementRule.checkReservation` 호출, 재선택 안내(`ReselectionNotice`)는 없앤다.
- **Rationale**: 재측정이 단계를 깎지 않게 하고(FR-019), 새 여정은 실력이 1단계보다 떨어졌을 때만 만든다. 교체 예약이 없으니 적용 시점 충돌도 없다.
- **Alternatives considered**: 예전처럼 "다음 스테이지 러닝부터" 적용하는 예약은 여정 도중 목표 변경이 바로 새 여정을 만드는 규칙(002 FR-018)과 시점이 어긋난다.

## R10. 시작 스테이지 번호 (2026-11-06 개편)

- **Decision**: 첫 여정과 재측정·긴 휴식 뒤 새 여정 모두 1. 단계 번호는 여정마다 1부터다(FR-020).
- **Rationale**: 여정은 스테이지 최대 30개 묶음이고 번호는 여정 안에서만 뜻이 있다(004의 여정 규칙).
- **Alternatives considered**: 예전의 번호 잇기(도달한 현재 스테이지 다음 번호)는 여정 단위와 맞지 않아 버렸다.

## R10a. 긴 휴식 안내와 기존 계정

- **Decision**: 004 다음 목표 정하기 화면이 열릴 때 마지막 러닝 종료 시각에서 14일이 지났으면(마지막 러닝 = 끝까지 마친 스테이지 러닝·첫 측정·재측정 중 가장 최근 것, 중단한 러닝과 무효 측정 제외) 004가 같은 화면에 긴 휴식 안내와 "실력 다시 재기" 키를 두고 003 `assessment/reassess`로 보낸다(2026-11-09, 003 `LongRestReassessPrompt`는 만들지 않기로 했다). 다시 재면 R8 규칙(0.9 적용)으로 다음 여정 1단계를 정하고, 건너뛰면 004가 마지막으로 깬 값에서 시작한다. 푸시는 없다(FR-018, FR-022). 새 규칙 배포 전 `StageState`가 있던 테스트 계정은 마지막으로 적용한 유효 측정으로 004 `JourneyRules.firstJourney`를 다시 불러 첫 여정을 만든다. 러닝 기록·XP는 건드리지 않는다(FR-023).
- **Rationale**: 오래 쉬면 마지막으로 깬 값이 지금 실력보다 높을 수 있다. 배포 전 계정뿐이라 이관 로직을 따로 두지 않는다.

## R11. 체감 강도 입력 전 앱 종료

- **Decision**: 무효 측정은 종료 즉시 `MeasurementResult(valid=false)`를 저장한다. 유효 측정은 체감 강도를 고를 때 저장한다(001 규칙상 유효면 체감 강도 필수). 그 전까지는 "`kind=ASSESSMENT`이고 `endedAt`이 있지만 `MeasurementResult`가 없는 run"을 체감 강도 대기 상태로 본다. 앱을 다시 열면 이 run을 찾아 `MeasurementCalculator`로 값을 다시 계산하고 체감 강도 입력부터 보여 준다. 다른 기기에서도 run이 동기화돼 있으면 같은 방식으로 이어 간다.
- **Rationale**: 계산이 결정적이라 중간 결과를 따로 저장할 필요가 없고 001 계약을 바꾸지 않는다.
- **Alternatives considered**: `perceivedExertion=null`인 유효 결과 저장은 001 검증 규칙에 어긋난다. 003 전용 임시 표는 동기화 대상을 늘린다.

## R12. 3회 연속 무효 안내

- **Decision**: `InvalidStreakAdvisor`가 측정 시각 순으로 마지막 유효 측정 이후의 무효 결과를 센다. 3회 이상이면 가장 많이 나온 사유에 맞는 안내를 강조한다. `POOR_GPS`는 하늘이 트인 장소 안내, `endReason=STOP`이면서 `SHORT_MOVING_TIME`·`SHORT_DISTANCE`면 "걷기는 멈춤이 아니에요"와 "힘들면 속도를 줄이거나 걸어서라도 10분 동안 멈추지 말아요" 안내(2026-11-09 변경: 걷기·달리기 섞기 권유 폐기). 구성은 바꾸지 않으며 안내만 한다. 첫 유효 측정 전에는 임시 사다리를 만들지 않는다.
- **Rationale**: FR-021. 별도 저장 없이 측정 이력에서 계산한다. 걷기·달리기 섞기 구성이 없어져 이전 "권한다"의 뜻을 따질 필요가 없다.

## R13. 음성 문구

- **Decision**: phrase key `assessment.start`("편하게 달리세요, 숨이 차면 속도를 줄이세요"), `assessment.segment.run`, `assessment.segment.walk`(2026-11-09부터 새 측정에서 재생하지 않음), `assessment.goal_reached`, `assessment.safety_limit`, `assessment.stopped`와 추천 이유 문구 key를 001 `PhraseRegistry`에 등록해 `checkCoachPhrases` 검사 대상에 넣는다. `shared/coach/coach-rules.json`은 규칙 원본이라 003이 고치지 않는다. 006 TTS가 재생한다. 시작 문구는 20자를 넘어 TTS 실측 검사가 필요하다.
- **Rationale**: 001 FR-023. 측정 문구도 같은 checker를 통과해야 한다.
- **확인 필요(후속: 001 코치 규칙)**: 시작 문구가 실측 3초를 넘거나 쉼표로 이어진 두 절을 "한 문장"으로 인정하지 않으면 spec FR-003 문구를 고쳐야 한다.

## R14. 서버 검증

- **Decision**: 서버 `MeasurementValidationPolicy`는 `foundation:sync`에서 구조만 검증한다. 참조 run이 `kind=ASSESSMENT`이고 같은 사용자 소유인지, `valid`와 `perceivedExertion`·`invalidReason`의 조합, `invalidReason` 코드, `type=FIRST`가 사용자당 첫 유효 측정 이전에만 오는지, 상태 전이(R9)를 본다. `choice=KEEP`과 `RESERVED`·`KEPT`는 2026-11-06부터 받지 않는다. 추천 수치는 다시 계산하지 않는다.
- **Rationale**: 001 결정대로 서버는 Android 모듈을 가져오지 않는다. 계산 결과의 의미 일치는 `AssessmentFixtures`의 golden 입력·출력을 서버 테스트가 그대로 sync해 거절되지 않는지로 확인한다.
- **Alternatives considered**: 서버에 계산기를 복제하면 두 구현의 반올림 차이로 정상 결과가 거절될 수 있다.

## R15. 성공 기준 측정

- **Decision**: SC-001·SC-005는 `measurement_results.measured_at`과 002 `onboarding_progress.completed_at`으로 SQL 집계한다. SC-002는 golden fixture 테스트, SC-003은 `measuredAt`(run 종료)과 예약 `selectedAt`의 차이, SC-004는 잠금 화면 UI test, SC-006은 004·009가 저장한 첫 도전 판정으로 집계한다.
- **Rationale**: 별도 수집 없이 저장 데이터로 계산한다.

## R16. 초안 값 모음

측정 쪽 값은 `AssessmentRules` 한 곳에 상수로 둔다. 1단계 환산 계수·걷기 기준 페이스·목표 페이스 범위·긴 휴식 기준은 004 `StageRuleConfig`에 두고 003은 복제하지 않는다(2026-11-06). 바뀌면 spec 개정 → 상수 → golden fixture 순으로 고친다.

| 항목 | 임시 기본값 | 근거 |
| --- | --- | --- |
| 측정 구성 | 모두 쉬지 않고 달리기(`COMFORTABLE`)(2026-11-09 변경, 이전 NEW 달리기 1분·걷기 1분) | FR-001 |
| 안전 상한 | 모든 경험 90분. 목표 도달은 이동 10분 뒤에만 종료 | FR-002 |
| 멈춤 종료 | 20초 | FR-006 |
| 무효 기준 | 이동 10분·거리 300m 미만, 신호 불량 50% 이상, 권한 회수 | FR-009 |
| 신호 불량 판정 | 006 기준, 확정 전 정확도 20m 초과 | R6 |
| 1단계 환산 계수 | 시간 고정 VDOT 예상 거리 × 0.9, 거리 고정 VDOT 예상 기록 ÷ 0.9, 버티기 측정값 × 0.9 | FR-012·FR-013 |
| 걷기 기준 페이스 | 1km당 8분 30초보다 느리면 버티기 여정 | FR-013 |
| 목표 페이스 범위 | 폭 ±15초/km, 중심은 여정 종류별(R8) | FR-013 |
| 긴 휴식 안내 | 마지막 러닝에서 14일 | FR-022 |
| 연속 무효 강조 | 3회 | FR-021 |
| 체크인 | 측정에서는 묻지 않음 | FR-007, clarify 후보 2 |
| 워치 단독 | 제공하지 않음(2026-11-16 워치만 러닝 방식 자체를 없앰, S15P31E104-622) | FR-007 |
| GAP | 편한 페이스에 미적용 | Assumptions, clarify 후보 3 |
