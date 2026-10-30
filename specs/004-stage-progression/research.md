# 004 기술 결정

기준일: 2026-10-19. 공통 스택·동기화·시간 규칙은 [001 research](../001-foundation/research.md)를 따르고 여기서는 004 고유 결정과 spec의 초안 값만 다룬다. 초안 값은 모두 `StageRuleConfig`에 모으고 `ruleVersion = "stage-1.0.0"`으로 묶는다.

## 1. 사다리 저장 방식

- **Decision**: `StageLadder`에는 축, 목표 거리(기록 줄이기), 시작 스테이지 번호·목표·페이스 범위, 출발 근거, `ruleVersion`, 최고 스테이지 번호만 저장한다. 스테이지 n 목표는 `LadderCalculator.stepAt(ladder, n)`이 계산한다.
- **Rationale**: 증가분이 일정해서 스테이지 목록을 행으로 펼칠 필요가 없다. 사다리마다 `ruleVersion`을 고정하면 초안 증가분이 나중에 바뀌어도 기존 사다리의 목표가 변하지 않는다(FR-026, SC-005). 출발 후 목표는 001 시작 조건에 복사되므로 과거 기록 표시에도 지장이 없다.
- **Alternatives considered**: 스테이지별 행 저장(`stage_ladder_steps`)도 가능하지만 사다리별 최대 30개 행이 생기고, 증가분을 바꿀 때 기존 사다리 복원 규칙을 따로 관리해야 한다. StageState에서 매번 역산하는 방식은 교체된 이전 사다리를 복원할 수 없다.

## 2. 사다리 식별자

- **Decision**: 사다리 id는 UUIDv5(`namespace = learnrun-stage-ladder`, name = `userId + 근거 id`)로 만든다. 근거 id는 첫 측정·재측정이면 `LadderReservation.id`, 기존 예약의 목표 변경이면 `GoalChangeReservation.id`, 즉시 프로필 변경이면 `profileChangeId`다. 후자는 이전 사다리 id와 새 프로필의 축·목표·목표 거리로 결정적으로 만든다. 같은 사다리에서 재시도하면 같고, A→B→A처럼 다시 돌아오면 이전 사다리가 달라 구분된다. 실제 예약 id를 만들거나 다른 의미로 재사용하지 않는다.
- **Rationale**: 같은 예약을 두 기기가 오프라인에서 각각 적용해도 같은 id가 나와 중복 사다리가 생기지 않는다. 내용이 다르면(한 기기에 최근 도전 기록이 아직 없는 경우) 서버가 409를 주고 늦은 쪽이 서버 값을 받는다.
- **Alternatives considered**: UUIDv4는 기기별로 다른 id가 생겨 병합 규칙이 따로 필요하다. 서버만 사다리를 만들게 하면 오프라인 출발이 막힌다.

## 3. 조회·출발 준비와 월요일 경계 처리

- **Decision**: 예약 작업 없이 늦게 평가한다. `WeekCalendar.weekOf(instant, zoneId)`는 사용자 현재 시간대의 월요일 0시 기준 날짜를 돌려준다. 스테이지 화면 진입, 005 시작 화면, 출발과 워치만 전달(`prepareStart`), 판정 반영 때 `StageRuleEngine.prepare(state, reservations, clock)`이 (1) 현재 프로필과 기존 만기 예약, (2) 재측정 예약 유지 여부와 축·목표 변경 사다리, (3) 주 전환과 주간 빈도를 평가하고 결과를 한 트랜잭션으로 저장한다. 화면이 열려 있으면 core/data `ClockTicker.observeNow()`가 자정·시간 변경 broadcast에 다시 방출해 다시 계산한다. `WeekCalendar`는 순수 함수로 둔다.
- **Rationale**: 같은 이벤트 목록과 시각이면 어느 기기·서버에서도 같은 결과가 나온다(FR-026). Doze·앱 종료와 무관하다. 001 research §5의 "UI와 offline rule engine이 같은 effectiveOn 사용" 원칙과 맞는다.
- **Alternatives considered**: 월요일 0시 WorkManager/AlarmManager는 정확한 실행을 보장하지 못하고(Doze, 정확 알람 권한), 실행 전후로 화면이 다른 값을 보일 수 있다. 서버 cron 적용은 오프라인 기기와 충돌한다.

시간대 변경: 현재 주는 바뀐 시간대로 계산하고, 이미 저장된 run의 `belongingWeek`는 옮기지 않는다(FR-027). 서버는 client가 적용한 예약의 `effectiveOn ≤ 서버 기준 그 zoneId의 오늘`인지만 검증하고 스스로 적용하지 않는다.

## 4. 판정 반영 시점과 판정 상태

- **Decision**: `JudgementApplier`가 Room에서 종료됐고(`endedAt != null`) `judgementStatus = PENDING`인 run을 관찰한다. 규칙은 아래와 같다.

| run 종류 | 반영 조건 | judgementStatus | stageRunRecognized | 승급 |
| --- | --- | --- | --- | --- |
| ASSESSMENT | 종료 즉시 | NOT_APPLICABLE | false | 없음 |
| MAINTENANCE·INTERVAL | 종료 즉시(완료 판단에 report 불필요) | NOT_APPLICABLE | 완료 여부 | 없음 |
| CHALLENGE | `report != null`(009 보충 완료) | 완료 && `report.passed == true`면 PASSED, 아니면 FAILED | 완료 여부 | PASSED이고 같은 사다리이며 `challengeStageNumber > current`일 때만 |

- **Rationale**: 001은 측정·비대상을 NOT_APPLICABLE로 두고 승급 판정만 PASSED/FAILED로 둔다. 기록 유지·인터벌의 통과 여부는 009 `report.passed`에 그대로 남는다. 도전은 009가 기록 줄이기의 목표 거리 실측 기록까지 넣어 `report`를 쓰므로 `report` 존재가 "실측 계산 완료"를 뜻한다(009 FR-034·035).
- **"판정 중" 표시**: `kind = CHALLENGE && axis = RECORD && endedAt != null && judgementStatus = PENDING`일 때만 보여 준다. 다른 축 도전도 report가 오기 전 잠깐 PENDING이지만 화면에는 "판정 중"을 쓰지 않는다(spec Edge Cases). "워치만" 기록은 휴대폰에 넘어오기 전에는 행이 없어 표시도 없다.
- **Alternatives considered**: 009가 004를 직접 호출하는 방식은 009 재열람·재전송 때 중복 호출을 막기 어렵다. 기록 유지에도 PASSED/FAILED를 쓰면 012가 통과 보너스 조건을 혼동한다(012 FR-002는 승급 반영 여부만 본다).

## 5. 완료 판단

- **Decision**: 완료 여부의 원본은 006이 쓰는 001 계약 1.1.0 `Tracking.completed`(006 FR-039)다. `CompletionRule.isCompleted(start, tracking, intervals)`는 `core/domain`에서 이 값을 먼저 읽고, 값이 없는 기록(1.1.0 이전 기록)만 006 FR-039를 그대로 옮긴 규칙으로 계산한다. 이어 달리는 시간은 `durationGoalAchieved == true`, 거리·기록 줄이기는 `distanceMeters ≥ goalSnapshot.goal.distanceMeters`, 인터벌은 007이 저장한 `intervalSummary.completed`를 읽는다. 현재 007에는 `IntervalCompletion` port가 없으며 `IntervalPolicy.finalize`가 완료 여부를 요약과 `Tracking.completed`에 함께 저장한다. 둘 다 없는 과거 기록은 `PENDING`을 유지한다. 종료 중이던 구간도 `endedAt`이 기록되므로 구간 목록만으로 완료를 추정하지 않는다(2026-10-21 실제 구현·007 결과 계약 대조).
- **Rationale**: 완료 여부를 한 곳(006)에서 저장하면 004 인정, 012 XP, 011 기록 표시가 같은 값을 본다. 계산 규칙을 남겨 두면 옛 기록도 같은 결과로 재현된다(FR-026).
- **Alternatives considered**: 004가 매번 계산만 하는 방식은 006·012와 판단이 갈릴 수 있다. 004가 `completed`를 쓰는 방식은 tracking 영역의 작성자가 둘이 된다.

## 6. 주간 러닝 안내 저장과 동기화

- **Decision**: `WeeklyRunGuide`를 주(월요일 날짜)마다 한 행 저장하고 인정된 runId 목록을 하위 표로 둔다. 주간 빈도 N과 러닝별 기본 종류는 그 주 첫 평가 때 고정한다. 서버 동기화는 runId 집합의 합집합으로 병합하고, N·기본 종류는 처음 쓴 값을 유지한다.
- **Rationale**: 012는 과거 주의 "완료 수 ≥ 그 주 N"으로 연속 기록을 판정하고, 7일 안에 늦게 온 기록으로 다시 판정한다(012 FR-006·FR-024). 그 주의 N이 나중의 빈도 변경에 흔들리면 안 된다. 인정된 run은 취소되지 않으므로 합집합 병합이 안전하다.
- **Alternatives considered**: StageState의 `weeklyCompletedRuns`만 쓰면 과거 주를 알 수 없다. 서버가 run에서 매번 다시 세는 방식은 그 주의 N을 별도로 알아야 해 결국 같은 표가 필요하다.

001 StageState의 `weeklyCompletedRuns`·`belongingWeek`는 이번 주 guide의 캐시로 같은 트랜잭션에서 갱신한다.

## 7. 선택 표현과 출발 시 재해석

- **Decision**: 사용자의 선택은 `RunSelection(kind, stage = Current | Lower(n))`으로 의도만 저장하고 목표는 출발 직전 `prepareStart`에서 다시 해석한다. 기록 도전은 항상 "현재 +1"이다.
- **Rationale**: 선택 화면을 연 뒤 늦은 승급이 도착하면 아직 시작하지 않은 러닝은 새 스테이지 기준이어야 한다(FR-030, FR-031). 낮은 스테이지 n이 교체된 새 사다리의 시작 스테이지보다 낮아지면 `SelectionStale`로 돌려주고 005가 현재 스테이지로 되돌려 보여 준다.
- **Alternatives considered**: 화면에서 계산한 목표를 그대로 넘기면 늦은 승급·사다리 교체 직후 잘못된 목표로 출발할 수 있다.

## 8. 사다리 교체 경계의 처리 순서

- **Decision**: `LadderReplacementRule`은 아래 순서를 고정한다.
  1. 조회·출발 준비: 프로필의 현재 축·목표 값을 읽는다. 이전 버전의 대기 예약은 `effectiveOn`과 예약 당시 시간대로 적용 여부를 판단한다. 주간 빈도는 월요일 예약 적용을 유지한다.
  2. RESERVED 상태 재측정 예약의 추천 당시 축·목표 값이 1의 값과 같으면 유지, 다르면 CANCELLED + 재선택 안내(FR-033). 주간 빈도만 바뀐 경우는 유지한다. 이 판단은 `LadderReplacementRule.checkReservation`으로 공개해 003도 같은 함수를 호출한다(FR-033 판단 소유자는 004). 예약 생성, "지금 스테이지 유지" 취소, 무효 측정 무시는 003이 하고, 취소 뒤 재선택 안내 UI는 003 US3이 맡는다.
  3. 목표 변경이 있었고 유지된 재측정 예약이 없으면 FR-008 규칙으로 새 사다리를 만든다. 유지된 예약이 있으면 목표 변경용 사다리를 만들지 않는다(FR-003 우선순위).
  4. 출발(`prepareStart`): 스테이지 러닝 출발이고 RESERVED 예약이 있으면 그 사다리를 적용하고 이력을 남긴 뒤 선택을 다시 해석한다(001 `StageRepository.prepareStart`의 한 트랜잭션). 005가 "워치만"으로 넘길 때도 `prepareStart`(`mode = WATCH`, 휴대폰 run 없음)를 불러 같은 교체를 적용하고, 교체가 반영된 목표를 워치로 보낸다(§12).
- 시작 번호는 적용 직전 `currentStageNumber + 1`이다. 현재 스테이지는 내려가지 않으므로 "도달한 가장 높은 현재 스테이지"와 같다(FR-034).
- **Rationale**: spec Edge Cases와 FR-003·FR-033·FR-034를 한 함수로 모아 경계마다 같은 결과를 낸다.

## 9. 목표 변경 사다리의 첫 목표(FR-008)

- **Decision**: 근거 기록은 `judgementStatus = PASSED`인 가장 최근 CHALLENGE run(사다리 무관), 없으면 마지막으로 적용한 유효 측정의 run이다. 최근 순서는 판정 도착 시각이 아니라 `tracking.endedAt`(동률이면 id)로 정한다. 마지막 적용 측정은 `StageState.assessmentId`가 가리킨다. 해당 측정·run이 없거나 유효하지 않으면 더 오래된 적용 측정으로 대신하지 않고 근거 부족으로 처리한다. 새 축 값은 이어 달리는 시간 = `movingMs`, 달리는 거리 = `distanceMeters`, 기록 줄이기 = 같은 목표 거리의 `TargetDistanceMeasurement.movingMs`가 있으면 그 값, 없으면 `averagePaceSecPerKm × 새 목표 거리`다. 목표 페이스 범위는 세 스테이지 축 모두 근거 기록의 평균 페이스 ±15초/km로 둔다. 평균 페이스가 없는 측정이면 `MeasurementResult.comfortablePaceSecPerKm`을 쓴다. 마지막으로 FR-010 범위로 자른다.
- **Rationale**: spec FR-008이 세 스테이지 축의 목표 페이스 범위를 정했다. 다른 축에도 새 페이스 근거가 필요하고 003과 같은 폭을 쓴다.

## 10. 초안 값과 기본값

| 항목 | spec 근거 | 임시 기본값 |
| --- | --- | --- |
| 스테이지 증가분 | FR-007 | 이어 달리는 시간 +2분, 달리는 거리 +0.3km, 기록 줄이기 −1분 |
| 목표 범위 | FR-010 | 시간 1~120분, 거리 100m~42.195km, 기록 줄이기 최저 1초 |
| 최고 스테이지 | FR-010 | 한 사다리는 최대 스테이지 30. 그전에 다음 목표를 범위로 자른 결과가 현재 스테이지보다 어렵지 않으면 종료한다. 예: 119분 → 120분(존재) → 다음 없음. 기록 줄이기는 1초에 닿으면 종료한다. 생성 시 두 조건 중 먼저 닿는 스테이지를 `maxStageNumber`로 저장한다. 스테이지 30 상한은 사용자 제품 결정이며 의학적 근거가 아니다. |
| 기록 줄이기 스테이지별 페이스 | FR-007 | 중심 = 목표 기록 ÷ 목표 거리, 폭 = 시작 스테이지 `slow − fast` 유지. fast가 0 이하가 되면 1초/km로 자른다. |
| 그 외 축 페이스 | FR-007 | 사다리 시작 스테이지 범위를 모든 스테이지에 그대로 쓴다. |
| 교체 페이스 폭 | FR-008 | 평균 페이스 ±15초/km(003과 같은 초안 값) |
| 인터벌 선택 | FR-022 | 자동 배치하지 않는다. 기록 유지 선택 뒤 사용자가 해당 러닝에 직접 적용한다. |
| 주간 빈도를 넘긴 추가 러닝 기본 종류 | FR-002 | 기록 유지. 선택 제한 없음(FR-015). |
| 낮은 스테이지 제안 | FR-014 | `current > firstStageNumber`이고 `weekOf(reachedAt)`부터 만 3주가 지나 네 번째 주가 시작되면 그 주에 한 번. 노출 여부는 그 주 guide의 `lowerStageSuggestedAt`에 저장 |
| 완료 수 시작 주 | FR-005, Edge Cases | 첫 사다리 적용 시각(`LadderReservation.appliedAt`)의 주부터 guide를 만든다. |
| 목표 변경 적용 시점 | FR-003 | 축·목표는 다음 조회·출발 준비(2026-10-22 사용자 결정), 주간 빈도는 다음 주 월요일. 기존 AXIS·GOAL 대기 예약은 effectiveOn에 적용 |
| 일반 러닝 통과 기준 | 009 FR-003 | 70%(009 소유). 004는 `report.passed`만 읽고 다시 계산하지 않는다(FR-011). |
| 4주 승급률 | SC-006 | 60% 이상, 40% 미만이면 증가분 검토. 측정은 서버 집계 쿼리로 하며 앱 동작에는 영향 없음. |

## 11. 서버 검증 범위

- **Decision**: 서버 `com.learnrun.stage.rule`은 (1) 사다리 생성 입력과 `ruleVersion`·시작 번호, (2) `promotionApplied = true` judgement가 같은 사다리·`challengeStageNumber = 이전 current + 1`인지, (3) guide에 넣는 run이 같은 계정·같은 `belongingWeek`·`stageRunRecognized = true`인지 검사한다. 위반은 422 `STAGE_RULE_VIOLATION`.
- **Rationale**: 001 `foundation:sync`의 "임의 승급은 거절"을 실제로 수행하려면 서버에도 규칙이 필요하다. 계산은 client가 하고 서버는 검증만 해 오프라인 출발과 충돌하지 않는다.
- **Alternatives considered**: 서버가 단독 계산하면 오프라인에서 승급이 다음 러닝에 반영되지 않는다(SC-003 위반).

## 12. spec·001과 어긋나는 점

2026-10-19 분석 반영으로 spec FR-002·FR-008·FR-010·FR-016 문구와 checklist를 고쳤고, 001 계약 1.1.0에 맞춰 설계를 바꿨다. 남은 항목만 임시 처리로 둔다.

| 항목 | 내용 | 처리 |
| --- | --- | --- |
| 001 StageState.challengeGoal | 최고 스테이지에서는 도전 목표가 없다(FR-010). | 001 계약 1.1.0에서 nullable. 최고 스테이지면 null로 두고 도전 가능 여부는 사다리 `maxStageNumber`로 판단한다. |
| 001 Goal의 WEIGHT 규칙 | 프로필의 체중 목표는 스테이지 사다리 입력이 아니다. | `Goal{axis=WEIGHT}`의 체중·기간 필드는 유지한다. 001 `StageAxis`와 004 사다리는 DURATION·DISTANCE·RECORD만 허용한다. |
| 완료 여부 저장 위치 | 006 FR-039 완료 여부. | 001 계약 1.1.0 `Tracking.completed`를 006이 쓰고 004는 읽는다(§5). |
| 기록 유지·인터벌의 judgementStatus | 001은 "stage 비대상은 NOT_APPLICABLE"이라고만 한다. | §4 표대로 NOT_APPLICABLE. 001 data-model에 명시하는 개정 후보로 남는다. |
| 주간 안내 동기화 | 001 FoundationMutation에 주간 안내·사다리 자리가 없다. | 004 전용 endpoint를 추가했다([contracts/stage-api.yaml](contracts/stage-api.yaml)). |
| 워치만 출발과 재측정 교체 | 워치만은 휴대폰이 출발 시점을 모른다. | 005가 워치로 넘길 때 `prepareStart`(`mode = WATCH`)를 불러 RESERVED 교체를 그 시점에 적용한다. 워치 전달 성공을 출발로 본다. 전달 뒤 워치에서 시작하지 않으면 "준비만 하고 취소하면 교체하지 않는다"(005 FR-001)와 어긋날 수 있어 013과 확인이 필요하다. |
