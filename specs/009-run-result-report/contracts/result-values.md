# 009 결과 값 계약 1.0.0

004(판정·승급), 010(AI 피드백 입력), 011(기록 상세·학습 데이터), 012(XP)가 읽는 009 결과다. 저장 원본은 001 `RunRecord` report 영역과 [../data-model.md](../data-model.md)의 `ReportDetail`이다. 아래 signature는 `core/domain/report`의 공개 계약이며 구현 코드가 아니다.

## 계산 진입점

`ReportJudgementEngine.evaluate(start: RunStartSnapshot, tracking: TrackingResult, fatigue: FatigueEvaluation?, elevation: ElevationProfile?, rules: ReportRuleSet): ReportResult` — 001 `JudgementEngine`의 구현. 순수 함수이고 같은 입력이면 같은 결과다.

`FinalizeRunResultUseCase(runId)`(feature/report)가 종료 처리 순서를 지킨다.

1. 013 수신 완료 확인("워치만"). 미완료면 report를 쓰지 않고 5로 건너뛴다(004가 `PENDING`).
2. `ElevationRepository.lookup`(1.5초) → GAP 확정([gap-elevation.md](gap-elevation.md)).
3. 008 `FatigueFinalizer.finish` → `FatigueEvaluation`.
4. `evaluate` → `RunRepository.supplementReport(runId, ReportResult)`(한 트랜잭션: report 영역·칼로리·실측 기록·ReportDetail·outbox).
5. `StageRepository.finalizeJudgement(runId, result)` 호출. 004가 judgement 영역을 쓴다.

재열람(011·알림)은 이 순서를 실행하지 않는다.

## ReportResult (004가 읽는 값)

| 필드 | 타입 | 004 사용 |
| --- | --- | --- |
| `passed` | Boolean? | 기록 도전 통과 판정의 유일한 근거(004 FR-011). 004는 다시 계산하지 않는다. |
| `inRangeTimeRatio` | Double? | 표시·학습용. 004는 승급 조건으로 쓰지 않는다. |
| `targetDistanceMeasurement` | TargetDistanceMeasurement? | RECORD 기록 도전에서 null이면 미통과(FR-035). |
| `durationGoalAchieved` | Boolean? | 006 값 복사. 004는 006 FR-039 완료 조건과 함께 본다. 통과와 섞지 않는다. |
| `judgementSkippedReason` | enum? | `TOO_SHORT`면 004는 그 기록을 판정 대상에서 뺀다. 004가 배치한 목표를 채운 짧은 기록은 이 값이 null이다(FR-006). |
| `ruleVersion` | String | |

004 판정 상태와 화면 표시:

| 001 `judgement.status` | 결과 화면 통과 자리 | 실측 기록 자리 |
| --- | --- | --- |
| 없음 / `PENDING` | "판정 중" | "계산 중"(RECORD만) |
| `PASSED` | 통과 | 값 |
| `FAILED` | 미통과(불이익 표현 없음) | 값 또는 "목표 거리 미완주" |
| `NOT_APPLICABLE` | 측정·짧은 기록: 비움 / 기록 유지: report `passed` 기준 통과·미통과 | 값 또는 비움 |

화면의 통과 표시는 기록 도전이면 004 `judgement.status`, 그 외에는 report `passed`를 쓴다.

## 010이 읽는 값

`ReportForFeedback`: `inRangeTimeRatio?`, `passed?`, `improvement.kind`, `improvement.phraseKey`, `improvement.numbers`, `recommendation.kind`, `recommendation.reason`. 010은 이 값과 어긋나는 다음 행동을 권하는 문장을 버린다(010 FR-012).

## 011이 읽는 값

- 상세: 001 report 영역 + `ReportDetail` 그대로. 화면 문구는 "목표 페이스로 달린 시간 N%"(내림 정수)로 결과 화면과 같다.
- 그래프: `ChartSeriesBuilder.build(run, elevationProfile, fatigue, intervals)`와 `SyncedMetricCharts`(core/designsystem)를 그대로 쓴다.
- 칼로리: 저장된 `CalorieEstimate`만 쓰고 `MetCalorieEstimator`를 다시 부르지 않는다. 새 기록의 칼로리 계산은 009 종료 처리 한 곳에서만 한다.
- 체감 강도 수정: `RunRepository.supplementReport`로 `perceivedExertion`만 바꾼다. 추천은 다시 계산하지 않는다.

## 012가 쓰는 값

012는 XP 적립 결과를 [screen-slots.md](screen-slots.md)의 `XP` 자리에 넘긴다. 009 값은 읽지 않는다.

## 호환 규칙

필드 추가는 minor, 의미 변경·삭제는 major. 001 Report 1.1.0 개정(변동계수 개명, `ReportDetail`·`ElevationProfile` 선택 필드)이 이 계약의 선행 조건이다.
