# 004 기술 결정

기준일: 2026-10-19, 2026-11-06 스테이지 규칙 개편 반영. 공통 스택·동기화·시간 규칙은 [001 research](../001-foundation/research.md)를 따르고 여기서는 004 고유 결정과 spec의 초안 값만 다룬다. 초안 값은 모두 `StageRuleConfig`에 모으고 `ruleVersion = "stage-2.0.0"`으로 묶는다. 이전 규칙(`stage-1.0.0`)으로 만든 사다리는 그 버전 규칙으로만 계산한다.

## 1. 여정 저장 방식

- **Decision**: `StageLadder`(spec의 여정)에는 축, 종류, 고정값, 최종 목표, 여정 목표·중간 목표 여부, 1단계 목표·VDOT·페이스 범위, 첫 칸 크기, 단계 수, 출발 근거, `ruleVersion`만 저장한다. 단계 n 목표는 `LadderCalculator.stepAt(ladder, n)`이 계산한다.
- **Rationale**: 칸 크기는 첫 칸과 고정 감쇠 비로 정해져 단계 목록을 행으로 펼칠 필요가 없다. 여정마다 `ruleVersion`과 첫 칸을 고정하면 초안 값이 나중에 바뀌어도 기존 여정의 목표가 변하지 않는다(FR-026, SC-005). 첫 칸을 저장해 두면 서버가 같은 값으로 다시 풀어 일치를 확인하기 쉽다. 출발 후 목표는 001 시작 조건에 복사되므로 과거 기록 표시에도 지장이 없다.
- **Alternatives considered**: 단계별 행 저장(`stage_ladder_steps`)도 가능하지만 여정별 최대 30개 행이 생기고, 초안 값을 바꿀 때 기존 여정 복원 규칙을 따로 관리해야 한다. 첫 칸을 저장하지 않고 매번 이분법으로 다시 푸는 방식은 부동소수 차이로 기기·서버 결과가 갈릴 수 있다.

## 2. 여정 식별자

- **Decision**: 여정 id는 UUIDv5(`namespace = learnrun-stage-ladder`, name = `userId + 근거 id`)로 만든다. 근거 id는 첫 측정·재측정이면 `LadderReservation.id`, 기존 예약의 목표 변경이면 `GoalChangeReservation.id`, 즉시 프로필 변경(목표 변경·다음 목표 정하기)이면 `profileChangeId`, 기존 계정 처리면 `"legacy-reset:" + 적용 측정 id`다. `profileChangeId`는 이전 여정 id와 새 프로필의 축·고정값·최종 목표로 결정적으로 만든다. 같은 여정에서 재시도하면 같고, A→B→A처럼 다시 돌아오면 이전 여정이 달라 구분된다.
- **Rationale**: 같은 근거를 두 기기가 오프라인에서 각각 적용해도 같은 id가 나와 중복 여정이 생기지 않는다. 내용이 다르면(한 기기에 최근 도전 기록이 아직 없는 경우) 서버가 409를 주고 늦은 쪽이 서버 값을 받는다. `journeyIndex`도 이전 여정 + 1로 정해지므로 같은 id면 같은 번호다.
- **Alternatives considered**: UUIDv4는 기기별로 다른 id가 생겨 병합 규칙이 따로 필요하다. 서버만 여정을 만들게 하면 오프라인 출발이 막힌다.

## 3. 조회·출발 준비와 월요일 경계 처리

- **Decision**: 예약 작업 없이 늦게 평가한다. `WeekCalendar.weekOf(instant, zoneId)`는 사용자 현재 시간대의 월요일 0시 기준 날짜를 돌려준다. 스테이지 화면 진입, 005 시작 화면, 출발과 워치만 전달(`prepareStart`, 워치만은 2026-11-16 폐기), 판정 반영 때 `StageRuleEngine.prepare(state, reservations, clock)`이 (1) 현재 프로필과 기존 만기 예약, (2) 목표 변경 여정, (3) 주 전환과 주간 빈도를 평가하고 결과를 한 트랜잭션으로 저장한다. 화면이 열려 있으면 core/data `ClockTicker.observeNow()`가 자정·시간 변경 broadcast에 다시 방출해 다시 계산한다. `WeekCalendar`는 순수 함수로 둔다.
- **Rationale**: 같은 이벤트 목록과 시각이면 어느 기기·서버에서도 같은 결과가 나온다(FR-026). Doze·앱 종료와 무관하다. 001 research §5의 "UI와 offline rule engine이 같은 effectiveOn 사용" 원칙과 맞는다.
- **Alternatives considered**: 월요일 0시 WorkManager/AlarmManager는 정확한 실행을 보장하지 못하고(Doze, 정확 알람 권한), 실행 전후로 화면이 다른 값을 보일 수 있다. 서버 cron 적용은 오프라인 기기와 충돌한다.

시간대 변경: 현재 주는 바뀐 시간대로 계산하고, 이미 저장된 run의 `belongingWeek`는 옮기지 않는다(FR-027). 서버는 client가 적용한 예약의 `effectiveOn ≤ 서버 기준 그 zoneId의 오늘`인지만 검증하고 스스로 적용하지 않는다.

## 4. 판정 반영 시점과 판정 상태

- **Decision**: `JudgementApplier`가 Room에서 종료됐고(`endedAt != null`) `judgementStatus = PENDING`인 run을 관찰한다. 규칙은 아래와 같다.

| run 종류 | 반영 조건 | judgementStatus | stageRunRecognized | 승급 |
| --- | --- | --- | --- | --- |
| ASSESSMENT | 종료 즉시 | NOT_APPLICABLE | false | 없음 |
| MAINTENANCE | 종료 즉시(완료 판단에 report 불필요) | NOT_APPLICABLE | 완료 여부 | 없음 |
| CHALLENGE | `report != null`(009 보충 완료) | 완료 && `report.passed == true`면 PASSED, 아니면 FAILED | 완료 여부 | PASSED이고 같은 여정이며 `challengeStageNumber > current`일 때만 |

- **Rationale**: 001은 측정·비대상을 NOT_APPLICABLE로 두고 승급 판정만 PASSED/FAILED로 둔다. 결과 화면은 기록 유지·기록 도전 모두 009 `report.passed`로 성공·실패를 보여 준다. 기록 유지는 승급하지 않는다는 점만 다르며, 주간 완료 수·기본 XP는 둘 다 통과가 아닌 완료 기준이다(승급 보너스는 별도). 유지·도전 모두 009가 줄이기의 목표 거리 실측 기록과 늘리기의 판정 거리까지 넣어 같은 기준으로 `report`를 쓰므로 `report` 존재가 "판정 재료 계산 완료"를 뜻한다(009 FR-003·034·035·043, spec FR-037). 늘리기 판정 거리는 `Report.fixedTimeDistanceMeasurement.gapDistanceMeters ?: distanceMeters`다(001 1.7.0 선택 필드, 경사 보정 우선). 통과 거리 조건은 판정 거리 ≥ 그 러닝 목표 거리 × 0.99(초안, GPS 편향 여유)이며 단계 목표 거리는 깎지 않는다. (2026-11-16 개정: 판정 거리는 `distanceMeters`만 쓰고 경사 보정 거리 우선과 0.99 여유는 없앴다. 009 FR-043)
- **"판정 중" 표시**: `kind = CHALLENGE && journeyKind = REDUCE && endedAt != null && judgementStatus = PENDING`일 때만 보여 준다. 줄이기 여정만 목표 거리 실측 기록을 나중에 보충할 수 있다. 늘리기의 고정 시간 안 거리는 기록 종료 때 바로 계산되므로 "판정 중"이 없다. 다른 도전도 report가 오기 전 잠깐 PENDING이지만 화면에는 "판정 중"을 쓰지 않는다(spec Edge Cases). "워치만" 기록은 휴대폰에 넘어오기 전에는 행이 없어 표시도 없다(워치만은 2026-11-16 폐기). `stage-1.x` RECORD 사다리 기록은 REDUCE와 같이 다룬다.
- **Alternatives considered**: 009가 004를 직접 호출하는 방식은 009 재열람·재전송 때 중복 호출을 막기 어렵다. 기록 유지에도 PASSED/FAILED를 쓰면 012가 통과 보너스 조건을 혼동한다(012 FR-002는 승급 반영 여부만 본다).

## 5. 완료 판단

- **Decision**: 완료 여부의 원본은 006이 쓰는 001 계약 1.1.0 `Tracking.completed`(006 FR-039)다. `CompletionRule.isCompleted(start, tracking)`는 `core/domain`에서 이 값을 먼저 읽고, 값이 없는 기록(1.1.0 이전 기록)만 006 FR-039를 그대로 옮긴 규칙으로 계산한다. 시간 고정(늘리기·시간 버티기)은 `durationGoalAchieved == true`(최대 연속 이동 시간 ≥ 고정 시간), 거리 고정 줄이기는 `distanceMeters ≥ 고정 거리`, 거리 버티기는 최대 연속 이동 구간의 거리 ≥ 목표 거리다. 완료 근거가 없으면 `PENDING`을 유지한다. 완료 근거 없이 구간 목록만으로 완료를 추정하지 않는다.
- **Rationale**: 완료 여부를 한 곳(006)에서 저장하면 004 인정, 012 XP, 011 기록 표시가 같은 값을 본다. 계산 규칙을 남겨 두면 옛 기록도 같은 결과로 재현된다(FR-026). 거리 버티기의 연속 거리는 001 1.6.0 `Tracking.maxContinuousDistanceMeters`를 쓰고, 006 완료 규칙 개정이 필요하다(spec 정합성 확인).
- **Alternatives considered**: 004가 매번 계산만 하는 방식은 006·012와 판단이 갈릴 수 있다. 004가 `completed`를 쓰는 방식은 tracking 영역의 작성자가 둘이 된다.

## 6. 주간 러닝 안내 저장과 동기화

- **Decision**: `WeeklyRunGuide`를 주(월요일 날짜)마다 한 행 저장하고 인정된 runId 목록을 하위 표로 둔다. 주간 빈도 N과 러닝별 기본 종류는 그 주 첫 평가 때 고정한다. 서버 동기화는 runId 집합의 합집합으로 병합하고, N·기본 종류는 처음 쓴 값을 유지한다.
- **Rationale**: 012는 과거 주의 "완료 수 ≥ 그 주 N"으로 연속 기록을 판정하고, 7일 안에 늦게 온 기록으로 다시 판정한다(012 FR-006·FR-024). 그 주의 N이 나중의 빈도 변경에 흔들리면 안 된다. 인정된 run은 취소되지 않으므로 합집합 병합이 안전하다.
- **Alternatives considered**: StageState의 `weeklyCompletedRuns`만 쓰면 과거 주를 알 수 없다. 서버가 run에서 매번 다시 세는 방식은 그 주의 N을 별도로 알아야 해 결국 같은 표가 필요하다.

001 StageState의 `weeklyCompletedRuns`·`belongingWeek`는 이번 주 guide의 캐시로 같은 트랜잭션에서 갱신한다. 다음 목표 대기 중의 도전 차례는 slotKinds를 바꾸지 않고 화면에서만 다음 목표 정하기 안내로 바꾼다(spec FR-044).

## 7. 선택 표현과 출발 시 재해석

- **Decision**: 사용자의 선택은 `RunSelection(kind, stage = Current | Lower(n))`으로 의도만 저장하고 목표는 출발 직전 `prepareStart`에서 다시 해석한다. 기록 도전 대상은 홈에서 고른 단계(현재보다 높고 여정 마지막 단계 이하)이며, 주간 기본 배치의 도전 안내만 바로 다음 단계를 쓴다(spec FR-019·FR-020).
- **Rationale**: 선택 화면을 연 뒤 늦은 승급이 도착하면 아직 시작하지 않은 러닝은 새 스테이지 기준이어야 한다(FR-030, FR-031). 낮은 스테이지 n이 새 여정에서 범위를 벗어나면 `SelectionStale`로 돌려주고 005가 현재 스테이지로 되돌려 보여 준다. 도전 대상이 판정 시점의 현재 이하가 되면 출발 전에는 `SelectionStale`, 출발 뒤에는 승급 없이 판정만 남긴다.
- **Alternatives considered**: 화면에서 계산한 목표를 그대로 넘기면 늦은 승급·새 여정 적용 직후 잘못된 목표로 출발할 수 있다.

## 8. 새 여정을 만드는 경계의 처리 순서

- **Decision**: `JourneyTransitionRule`(이전 `LadderReplacementRule`)은 아래 순서를 고정한다.
  1. 조회·출발 준비: 프로필의 현재 축·고정값·최종 목표를 읽는다. 이전 버전의 대기 예약은 `effectiveOn`과 예약 당시 시간대로 적용 여부를 판단한다. 주간 빈도는 월요일 예약 적용을 유지한다.
  2. 프로필 값이 지금 여정의 `appliedProfileGoal`과 다르면 §9 규칙으로 목표 변경 여정을 만든다(spec FR-042). 주간 빈도만 바뀐 경우는 만들지 않는다.
  3. 다음 목표 정하기(spec FR-039)와 재측정 새 여정 수락(spec FR-041)은 사용자가 "시작"·수락을 누른 트랜잭션에서 바로 만든다. 첫 측정은 측정 결과 화면의 "시작"에서 001 `selectLadder`로 만든다.
  4. 출발(`prepareStart`)은 1~2만 평가하고 선택을 다시 해석한다. 재측정 교체 예약(RESERVED)을 출발 때 적용하던 단계는 없앴다.
- 새 여정의 시작 번호는 항상 1이고 `journeyIndex`는 직전 여정 + 1이다(spec FR-034).
- **Rationale**: 여정을 만드는 경로를 한 함수로 모아 경계마다 같은 결과를 낸다. 예약을 출발까지 들고 있지 않으므로 워치만 출발과 예약 적용 시점이 어긋나는 문제도 사라진다(워치만은 2026-11-16 폐기).

## 9. 새 여정의 1단계(FR-008·FR-039·FR-040·FR-041·FR-042)

- **Decision**: 1단계는 근거 기록 하나에서 계산한다.

| 경우 | 근거 기록 | 1단계 |
| --- | --- | --- |
| 첫 여정, 재측정 새 여정, 긴 휴식 뒤 다시 잰 다음 여정 | 유효 측정(쉬지 않고 달린 거리·시간) | VDOT 환산 × 0.9(시간 고정 거리 10m 내림) 또는 ÷ 0.9(거리 고정 기록 1초 올림). 목표 페이스가 1km당 8분 30초보다 느리면 버티기(§12. 2026-11-09부터 처음 달려요 예외 없음) |
| 다음 여정(같은 고정값) | 직전 여정 마지막 단계를 깬 run | 그 run의 실제 값(늘리기 = 고정 시간 안 실제 거리 `distanceMeters`(2026-11-16 변경), 줄이기 = 목표 거리 실측 기록, 버티기 = 고정값을 쉬지 않고 달린 거리·기록). 0.9 없음 |
| 다음 여정(다른 고정값) | 같은 run | 그 run의 VDOT로 새 고정값 환산(늘리기 거리는 위와 같은 실제 거리). 0.9 없음 |
| 목표 변경 | 가장 최근 PASSED CHALLENGE run(여정 무관), 없으면 마지막 적용 측정 | 새 고정값 이상을 쉬지 않고 달린 기록이 있으면 VDOT 환산값 그대로, 없으면 × 0.9 / ÷ 0.9와 버티기 조건 |
| 기존 계정 처리 | 마지막 적용 측정(`StageState.assessmentId`) | 첫 여정과 같다 |

- 최근 순서는 판정 도착 시각이 아니라 `tracking.endedAt`(동률이면 id)로 정한다. 근거 run의 VDOT는 그 run의 최대 연속 이동 구간의 이동 시간·거리로 계산한다. 근거가 없거나 유효하지 않으면 더 오래된 측정으로 대신하지 않고 근거 부족으로 처리한다.
- "해 본 적 있는 고정값" 판단: 시간 고정 T분이면 최대 연속 이동 시간 ≥ T인 run, 거리 고정 Dkm면 연속 이동 거리 ≥ D인 run이 사용자 기록에 하나라도 있으면 해 본 것으로 본다.
- 1단계 페이스 범위는 §10 규칙(중심 ± 15초/km)이다. 마지막으로 FR-010 범위로 자른다.
- **Rationale**: 측정은 짧은 노력이라 고정값 전체를 바로 버티기 어렵다고 보고 0.9를 곱한다. 여정을 이어 갈 때는 이미 깬 실제 값이 있으므로 다시 깎지 않는다(spec Assumptions).

## 10. 초안 값과 기본값

| 항목 | spec 근거 | 임시 기본값 |
| --- | --- | --- |
| 1단계 비율 | FR-008 | 시간 고정 예상 거리 × 0.9, 거리 고정 예상 기록 ÷ 0.9 |
| 걷기 기준 | FR-036 | 1단계 목표 페이스 1km당 8분 30초(약 7km/h)보다 느리면 버티기 |
| 감쇠 비 | FR-007 | q = (1/3)^(1/29) ≈ 0.9628. 30단계면 첫 칸 = 마지막 칸 × 3 |
| 버티기 칸 | FR-007 | 첫 칸 비율 ≤ 10%, 모든 칸 ≥ 1%, 그리고 15초·30m 이상 |
| 늘리기·줄이기 칸 | FR-007 | 첫 칸 ≤ 1.0점, 모든 칸 ≥ 0.3점. 최종 목표가 없으면 첫 칸 = 1.0점 |
| 반올림 | FR-007 | 늘리기 거리 10m 내림, 줄이기 기록 1초 올림, 버티기 시간 1초·거리 10m 내림. 마지막 단계는 여정 목표 그대로 |
| 목표 범위 | FR-010 | 고정 시간 1~240분(2026-11-16 120분에서 올림), 고정 거리 100m~42.195km, 목표 기록·목표 거리는 세계 기록 기준 안 |
| 세계 기록 기준 | FR-010 | `StageRuleConfig.worldRecords`(남자 세계 기록 6종목, §17). 그 사이 거리는 양옆 표준 거리 기록의 VDOT를 log(거리)로 선형 보간한 점수의 예상 기록. 1500m 미만은 1500m, 마라톤 초과는 마라톤 기록의 VDOT |
| 중간 목표 이정표 | FR-010 | 5·10·20·30·45·60·90·120분 / 2·3·5·10·15·21.0975·30·42.195km. 버티기는 범위 안 이정표, 늘리기·줄이기는 닿을 수 있는 최대값과 그보다 한두 칸 작은 값(10m·1초 단위). 기본 선택은 가장 큰 값 |
| 목표 페이스 폭 | FR-007 | 중심 ± 15초/km(003과 같은 초안 값). fast가 0 이하가 되면 1초/km로 자른다 |
| 긴 휴식 | FR-040 | 다음 목표를 정할 때 마지막 러닝 종료로부터 14일 초과(14일 정각은 아님). 마지막 러닝 = 완료한 러닝(기록 도전·기록 유지·인터벌은 `Tracking.completed = true`, 측정·재측정은 유효 측정) 중 가장 늦은 `tracking.endedAt`. 중단한 러닝과 무효 측정은 뺀다 |
| 주간 빈도를 넘긴 추가 러닝 기본 종류 | FR-002 | 기록 유지. 선택 제한 없음(FR-015). |
| 낮은 스테이지 제안 | FR-014 | `current > 1`이고 `weekOf(reachedAt)`부터 만 3주가 지나 네 번째 주가 시작되면 그 주에 한 번. 노출 여부는 그 주 guide의 `lowerStageSuggestedAt`에 저장 |
| 완료 수 시작 주 | FR-005, Edge Cases | 첫 여정 적용 시각(`LadderReservation.appliedAt`)의 주부터 guide를 만든다. |
| 목표 변경 적용 시점 | FR-003 | 축·고정값·최종 목표는 다음 조회·출발 준비(2026-10-22 사용자 결정), 주간 빈도는 다음 주 월요일. 기존 AXIS·GOAL 대기 예약은 effectiveOn에 적용 |
| 일반 러닝 통과 기준 | 009 FR-003 | 70% + 깊이 가드(009 소유). 004는 `report.passed`만 읽고 다시 계산하지 않는다(FR-011). |
| 4주 승급률 | SC-006 | 60% 이상, 40% 미만이면 1단계 비율·첫 칸 상한·감쇠 비 검토. 측정은 서버 집계 쿼리로 하며 앱 동작에는 영향 없음. |

## 11. 서버 검증 범위

- **Decision**: 서버 `com.learnrun.stage.rule`은 (1) 여정 생성 입력과 `ruleVersion`, `firstStageNumber = 1`, `journeyIndex = 직전 여정 + 1`, 단계 수·첫 칸을 같은 규칙으로 다시 풀어 일치하는지, (2) `promotionApplied = true` judgement가 같은 여정이고 `challengeStageNumber > 판정 직전 current`이며 `challengeStageNumber ≤ maxStageNumber`인지, (3) 늘리기 유지·도전 통과의 고정 시간 안 실제 거리 ≥ 그 러닝 목표 거리(2026-11-16 변경, 0.99 여유 폐기)와 저장된 거리 근거가 맞는지(009 FR-043과 같은 일관성 검사), (4) guide에 넣는 run이 같은 계정·같은 `belongingWeek`·`stageRunRecognized = true`인지 검사한다. `intermediateGoal = true`인 여정은 사용자가 고른 `journeyGoal`이 30단계 안에 닿는 범위 안인지 확인하고 그 값으로 첫 칸·단계 수를 다시 푼다. 목표 기록·목표 거리는 §17 기준으로 검사한다. 위반은 422 `STAGE_RULE_VIOLATION`.
- 1.6.0 서버와 앱은 같이 배포한다. 서버만 먼저 올려 두는 기간이 없으므로 배포 첫날부터 `stage-1.x` 여정 생성과 RECORD 스테이지 축을 422로 거절한다. 이미 저장된 `stage-1.x` 사다리는 조회용으로만 돌려주고, 테스트 계정은 앱이 §15로 처리한다.
- **Rationale**: 001 `foundation:sync`의 "임의 승급은 거절"을 실제로 수행하려면 서버에도 규칙이 필요하다. 계산은 client가 하고 서버는 검증만 해 오프라인 출발과 충돌하지 않는다.
- **Alternatives considered**: 서버가 단독 계산하면 오프라인에서 승급이 다음 러닝에 반영되지 않는다(SC-003 위반).

## 12. 버티기 여정

- **Decision**: §9의 측정 근거 1단계 목표 페이스가 걷기 기준보다 느리면 `kind = HOLD`로 만든다. 1단계 = 측정의 쉬지 않고 달린 시간(`sustainedMs`, 시간 고정) 또는 거리(`distanceMeters`, 거리 고정) × 0.9, 여정 목표 = 고정값이다. 측정 구성(이전 `WALK_RUN` 포함)으로 버티기를 고르거나 가장 긴 달리기 구간을 따로 쓰지 않는다(2026-11-09 변경, 003 FR-001·FR-013). 그래서 `longestContinuous` 인자는 없앤다(stage-interfaces §5·§6). 이전 결정은 처음 달려요(`WALK_RUN`) 측정을 늘 버티기로 보내고 003이 측정 run에서 구한 가장 긴 달리기 구간을 넘기는 것이었다. 칸은 비율로 나누고, 비율로 정한 크기가 15초·30m보다 작으면 15초·30m를 쓴다. 10% 상한은 비율에만 적용한다. 버티기 여정 마지막 단계를 깨면 다음 목표 정하기 기본값을 프로필 고정값의 늘리기·줄이기 여정으로 채운다.
- **Rationale**: 짧은 값(예: 2분 42초)에서는 10%가 16초 남짓이라 하한과 부딪친다. 하한을 우선해야 한 칸이 측정 오차보다 커진다.
- **Alternatives considered**: 하한이 상한보다 크면 여정을 만들지 않는 방식은 처음 달려요 사용자를 막는다.

## 13. VDOT와 칸 계산

- **Decision**: VDOT는 Daniels–Gilbert 식으로 계산한다. `v = d / t`(m/min), `VO2 = −4.60 + 0.182258v + 0.000104v²`, `pct = 0.8 + 0.1894393e^(−0.012778t) + 0.2989558e^(−0.1932605t)`, `VDOT = VO2 / pct`. 역산(VDOT·시간 → 거리, VDOT·거리 → 시간)은 이분법으로 푼다. 칸 수 N과 첫 칸 x는 `Σ_{k=0}^{N−2} x·q^k = 목표 차이`(버티기는 `Π(1 + x·q^k) = 목표 ÷ 시작`)를 만족하도록 이분법으로 풀고, 마지막 칸이 하한보다 작으면 N을 하나씩 줄여 다시 푼다. N = 30에서도 x가 상한을 넘으면 중간 목표 후보를 만든다.
- 예: 3km/20분 → VDOT 26.32 → 30분 예상 4.41km → 1단계 3.97km(VDOT 22.95). 최종 목표 5km면 19단계, 첫 칸 약 0.59점. 최종 목표가 없으면 2단계 4.10km, 3단계 4.22km. 4km/26분 → 10km 예상 68:23 → 1단계 75:59, 2단계 73:31. 버티기 9분 → 30분은 30단계, 첫 칸 약 6.9%, 2단계 9분 37초.
- **Rationale**: VDOT는 거리·시간만으로 계산할 수 있고 다른 거리·시간으로 환산할 수 있어 축이 바뀌는 여정 사이를 잇는 데 맞다. 부동소수 비교는 `StageRuleConfig`에 정한 허용 오차(1e-9)와 반올림 뒤 값으로 한다.
- **Alternatives considered**: Riegel 식은 거리 환산만 되고 같은 시간 안 거리의 칸 나누기에는 맞지 않는다.

## 14. 결과 수준 안내 계산

- **Decision**: `ResultLevelRule.evaluate`는 009 report의 통과 재료(범위 안 70% + 깊이 가드)를 만족한 run에서 수준 값(버티기 = 최대 연속 이동 시간·거리, 늘리기 = 고정 시간 안 실제 거리 `distanceMeters`(2026-11-16 변경), 줄이기 = 목표 거리 실측 기록)을 읽고, 지금 여정 1~maxStageNumber 단계 중 목표를 채우는 가장 높은 단계를 고른다. 004는 이 결과를 저장하지 않는다. 009가 report 확정 마지막 단계(004 판정·승급 반영 뒤)에 이 순수 함수를 불러 승급 뒤 현재 스테이지와 견준 결과를 009 report에 저장하고, 억제 조건만 009가 적용한다.
- **Rationale**: 승급은 도전 대상까지만 하고(spec FR-012) 더 높은 수준은 안내만 하므로 저장할 상태가 없다.

## 15. 기존 계정 처리

- **Decision**: 앱이 `stage-1.x` 사다리만 있는 계정을 만나면 다음 조회에서 `source = LEGACY_RESET`, `journeyIndex = 1`인 여정을 마지막 적용 측정으로 만들고 StageState를 새 여정 1단계로 바꾼다. 이전 사다리·판정·XP는 그대로 둔다.
- **Rationale**: 배포 전 테스트 계정만 대상이라 이관 규칙을 따로 두지 않는다(spec FR-043). 서버와 앱을 같이 배포하므로 이전 앱이 새 서버에 `stage-1.x` 사다리를 올리는 경우는 거절로 끝내고 따로 받아 주지 않는다.

## 16. spec·001과 어긋나는 점

2026-10-19 분석 반영으로 spec FR-002·FR-008·FR-010·FR-016 문구와 checklist를 고쳤고, 001 계약 1.1.0에 맞춰 설계를 바꿨다. 2026-11-06 개편으로 생긴 항목을 포함해 남은 항목만 임시 처리로 둔다.

| 항목 | 내용 | 처리 |
| --- | --- | --- |
| 001 StageState.challengeGoal | 마지막 단계에서는 도전 목표가 없다(FR-010). | 001 계약 1.1.0에서 nullable. 마지막 단계면 null로 두고 도전 가능 여부는 여정 `maxStageNumber`로 판단한다. |
| 001 StageAxis의 RECORD | 새 여정은 DURATION·DISTANCE만 쓴다. | RECORD는 `stage-1.x` 기록 읽기용으로 남긴다. 001 개정 후보. |
| 001 Goal의 WEIGHT 규칙 | 프로필의 체중 목표는 여정 입력이 아니다. | `Goal{axis=WEIGHT}`의 체중·기간 필드는 유지하고 여정에서는 시간 고정 30분으로 본다. |
| 001 Journey와 StageLadder | 001 1.6.0이 여정 머리(`Journey`)를 두고 004가 단계 계산 값(`StageLadder`)을 둔다. | 1:1로 만들고 `journeyId`로 잇는다. 여정 번호(`journeyIndex`)는 StageLadder에만 있어 001 `Journey`에 두는 것이 개정 후보다. 시작 조건의 여정 종류는 001 1.6.0 RunStart `journeyKind`를 읽는다. |
| 완료 여부 저장 위치 | 006 FR-039 완료 여부. | 001 계약 1.1.0 `Tracking.completed`를 006이 쓰고 004는 읽는다(§5). 거리 버티기는 001 1.6.0 `Tracking.maxContinuousDistanceMeters`를 쓰며 006 완료 규칙 개정이 필요하다. |
| 늘리기 고정 시간 안 거리 | 009가 계산해 report에 저장한다. | 001 1.6.0 `Report.fixedTimeDistanceMeasurement`. `distanceMeters`만 읽는다(2026-11-16 변경, 001 1.7.0 `gapDistanceMeters`는 쓰지 않음). 통과는 `report.passed`를 읽고, 결과 수준 안내(§14)와 다음 여정 1단계(§9)도 같은 판정 거리를 쓴다. |
| 기록 유지의 judgementStatus | 001은 "stage 비대상은 NOT_APPLICABLE"이라고만 한다. | §4 표대로 NOT_APPLICABLE. 001 data-model에 명시하는 개정 후보로 남는다. |
| 주간 안내 동기화 | 001 FoundationMutation에 주간 안내·여정 자리가 없다. | 004 전용 endpoint를 추가했다([contracts/stage-api.yaml](contracts/stage-api.yaml)). |
| 001 LadderReservation RESERVED | 재측정 교체 예약을 쓰지 않는다. | 새로 만들지 않는다. 이전 버전이 남긴 RESERVED 예약은 다음 조회에서 CANCELLED로 정리한다. |
| 첫 여정 중간 목표 선택 | 첫 여정의 중간 목표는 003 측정 결과 화면에서 고른다(2026-11-06). | `createInitialLadder`가 `journeyGoal`을 받는다. 001 `StageRuleEngine.createInitialLadder`·`StageRepository.selectLadder` 인자에 `journeyGoal`을 더하는 001 개정이 필요하다. |

## 17. 세계 기록표

- **Decision**: `StageRuleConfig.worldRecords`는 성별을 나누지 않고 남자 세계 기록만 담는다(2026-11-06 사용자 결정). 아래 값은 설정값이며 기록이 바뀌면 `StageRuleConfig`와 서버 같은 표만 고치고 `ruleVersion`을 올린다. 출처는 World Athletics 공인 세계 기록이고, 이 문서를 쓴 2026-11-06 기준으로 알고 있는 값이다. 배포 전에 World Athletics 기록 페이지에서 한 번 더 확인한다.

| 종목 | 거리(m) | 기록 | ms | 보유자(연도) |
| --- | --- | --- | --- | --- |
| 1500m(트랙) | 1500 | 3:26.00 | 206000 | Hicham El Guerrouj(1998) |
| 3000m(트랙) | 3000 | 7:17.55 | 437550 | Jakob Ingebrigtsen(2024) |
| 5000m(트랙) | 5000 | 12:35.36 | 755360 | Joshua Cheptegei(2020) |
| 10000m(트랙) | 10000 | 26:11.00 | 1571000 | Joshua Cheptegei(2020) |
| 하프 마라톤(도로) | 21097.5 | 56:42 | 3402000 | Jacob Kiplimo(2025) |
| 마라톤(도로) | 42195 | 2:00:35 | 7235000 | Kelvin Kiptum(2023) |

- 한계 계산: 표준 거리 dᵢ의 점수 Vᵢ = VDOT(dᵢ, 기록ᵢ). 거리 d가 dᵢ < d < dᵢ₊₁이면 V(d) = Vᵢ + (Vᵢ₊₁ − Vᵢ) × (ln d − ln dᵢ) ÷ (ln dᵢ₊₁ − ln dᵢ)이고, 한계 기록은 V(d)·d로 역산한 예상 기록이다. d < 1500m면 V(1500), d > 42195m면 V(42195)를 쓴다. 표준 거리에서는 표의 기록이 그대로 한계다.
- 거리 고정: 목표 기록은 한계 기록보다 느려야 한다(같으면 범위 밖). 시간 고정: 고정 시간 T에서 한계 기록이 T가 되는 거리를 이분법으로 구하고, 목표 거리는 그보다 짧아야 한다.
- 폰(`WorldRecordLimit`)과 서버가 같은 표·같은 식을 쓰고, golden case에 표준 거리·사이 거리(예: 7.5km)·1500m 미만 표본을 둔다. 002 목표 입력 검사도 이 구현을 읽는다.
- **Rationale**: 여자 기록을 따로 두면 성별 입력이 필요하지만 프로필에는 성별이 없다. 남자 기록이 더 빠르므로 한계로 쓰면 누구에게도 실제로 닿을 수 있는 목표를 막지 않는다. log(거리) 보간은 거리에 따른 VDOT 변화를 매끄럽게 이어 주고, 이전 안(양옆 VDOT 중 낮은 값)처럼 표준 거리 바로 옆에서 한계가 갑자기 바뀌는 문제가 없다.
