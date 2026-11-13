# 009 결과 값 계약 1.1.0

004(판정·승급), 010(AI 피드백 입력), 011(기록 상세·학습 데이터), 012(XP)가 읽는 009 결과다. 저장 원본은 001 `RunRecord` report 영역과 [../data-model.md](../data-model.md)의 `ReportDetail`이다. 아래 signature는 `core/domain/report`의 공개 계약이며 구현 코드가 아니다.

## 계산 진입점

### 시간·목표 표시 (S15P31E104-543)

- 결과 요약의 주 지표는 `tracking.movingMs`인 **이동 시간**이다. 보조 줄의 **총 소요 시간**은 `tracking.elapsedMs`이며 멈춤·일시정지를 포함한다. 러닝 화면·워치·공유 카드에서 elapsed를 표시하는 이름도 총 소요 시간으로 맞춘다.
- **멈춤·일시정지**는 기록 시작·종료 범위 안의 `pauses`와 `STOPPED_EXCLUDED` 구간의 합집합이다. 겹친 시간은 한 번만 센다. 근거가 없거나 열린 구간이 있으면 숨기며, elapsed에서 moving을 빼거나 `APP_GAP`을 휴식으로 추정하지 않는다.
- **목표 시간/거리 · 달성/미달/정보 없음**과 **목표에 인정된 시간/거리**를 함께 보인다. 시간 목표의 인정값은 저장된 `maxContinuousMovingMs`, 거리 버티기는 `maxContinuousDistanceMeters`, 다른 거리 목표는 `distanceMeters`다. 인정값이 없는 옛 기록은 그 줄을 숨긴다.
- 목표 달성 여부는 저장된 `completed`(시간 목표의 옛 기록은 `durationGoalAchieved`)를 읽는다. 목표량과 현재 수치를 비교해서 재판정하지 않는다. 늘리기의 고정 시간 안 거리·줄이기의 목표 거리 실측 기록·스테이지 통과 판정은 각각 기존 줄을 유지한다.
- 종료 사유는 저장된 `trackingEndReason`만 안내한다. 값이 없으면 추정하지 않는다. 011 상세는 같은 `RunResultSummary`를 읽으며 DB·서버 응답·판정 계약은 바꾸지 않는다.

`ReportJudgementEngine.evaluate(start: RunStartSnapshot, tracking: TrackingResult, fatigue: FatigueEvaluation?, elevation: ElevationProfile?, rules: ReportRuleSet): ReportResult` — 001 `JudgementEngine`의 구현. 순수 함수이고 같은 입력이면 같은 결과다.

`FinalizeRunResultUseCase(runId)`(feature/report)가 종료 처리 순서를 지킨다.

1. 013 수신 완료 확인("워치만"). 미완료면 report를 쓰지 않고 6으로 건너뛴다(004가 `PENDING`).
2. `ElevationRepository.lookup`(1.5초).
3. `FinalGapResolver.resolve` → 006 `GapCalculator`로 DEM `gapSplits`를 계산하고 `gapSource`(`DEM`/`DEVICE`/`NONE`)를 정해 001 `RunRepository.supplementTracking(runId, TrackingSupplement.Gap(...))`으로 한 번 쓴다. 이 단계가 확정 `gapSplits`의 유일한 writer다([gap-elevation.md](gap-elevation.md)).
4. 008 `FatigueFinalizer.finish(runId)`를 한 번 부른다 → `FatigueEvaluation`(008이 `fatigueSignals`·`tracking.fatigueEvaluation`을 쓴다. 008 [live-coaching.md](../../008-fatigue-detection/contracts/live-coaching.md)).
5. `evaluate` → `RunRepository.supplementReport(runId, ReportResult)`(한 트랜잭션: report 영역(001 1.1.0 `splitPaceCv`·`improvement`·`gapSource`·`elevationProfile`, 1.6.0 `fixedTimeDistanceMeasurement` 포함)·칼로리·실측 기록·고정 시간 안 거리·`ReportDetail`·outbox). 짧은 기록은 006 종료 저장 때 `run_upload_holds` 행이 생겨 이 outbox 행도 사용자가 답할 때까지 나가지 않는다([../data-model.md](../data-model.md) 5절).
6. `StageRepository.finalizeJudgement(runId, result)` 호출. 004가 judgement 영역을 쓴다.
7. (1.1.0) 6이 끝난 뒤 004 `ResultLevelRule.evaluate(ladder, state, run)`를 불러 받은 `ResultLevelGuide`에 FR-019 억제 조건만 적용하고, `recommendation.levelGuidance`와 `ReportDetail.levelBasis`(004 `basisValue` 복사)를 report에 보충한다. 승급이 반영된 새 현재 스테이지를 봐야 해서 5에서 쓰지 않는다. 판정이 `PENDING`이면 비워 둔다. 009는 스테이지 목표와 비교해 결과 수준을 다시 계산하지 않는다(FR-044).

재열람(011·알림)은 이 순서를 실행하지 않는다. deprecated `splitPaceVariationSecPerKm`는 쓰지 않는다.

## ReportResult (004가 읽는 값)

| 필드 | 타입 | 004 사용 |
| --- | --- | --- |
| `paceCollapsed` | Boolean? | (001 계약 1.7.0) 깊이 가드 결과. true는 처짐, false는 가드 통과, 미판정은 null. |
| `passed` | Boolean? | 기록 도전 통과 판정의 유일한 근거(004 FR-011). 004는 다시 계산하지 않는다. |
| `inRangeTimeRatio` | Double? | 표시·학습용. 004는 승급 조건으로 쓰지 않는다. |
| `targetDistanceMeasurement` | TargetDistanceMeasurement? | 줄이기 여정(1.6.0 전 `RECORD` 축)의 기록 유지·기록 도전에서 null이면 실패(FR-035). |
| `fixedTimeDistanceMeasurement` | FixedTimeDistanceMeasurement? | (1.1.0, 001 계약 1.6.0) 늘리기 여정의 기록 유지·기록 도전에서 null이거나 판정 거리(`gapDistanceMeters ?: distanceMeters`)가 목표 거리 × 0.99보다 짧으면 실패(report-1.4.0부터)(FR-042, FR-043). 004는 다시 계산하지 않는다. |
| `levelGuidance` | `{kind: CAN_CLEAR_HIGHER / TRY_AGAIN, stageNumber: Int?}`? | (1.1.0) 결과 수준 안내(FR-044). 004 `ResultLevelRule`이 계산한 `ResultLevelGuide`를 009가 억제 조건을 거쳐 report에 남긴 값이다. 004는 이 값으로 스테이지·도전 대상을 바꾸지 않는다. 표시용이다. |
| `durationGoalAchieved` | Boolean? | 006 값 복사. 004는 006 FR-039 완료 조건과 함께 본다. 통과와 섞지 않는다. |
| `judgementSkippedReason` | enum? | `TOO_SHORT`면 004는 그 기록을 판정 대상에서 뺀다. 004가 배치한 목표를 채운 짧은 기록은 이 값이 null이다(FR-006). 짧은 기록은 사용자가 답할 때까지 서버 전송을 보류하고, "버리기"면 기록이 로컬에서 지워져 이 값을 읽을 기록 자체가 없다([../research.md](../research.md) 15절). |
| `ruleVersion` | String | |

004 판정 상태와 화면 표시:

| 001 `judgement.status` | 결과 화면 통과 자리 | 실측 기록 자리 |
| --- | --- | --- |
| 없음 / `PENDING` | "판정 중" | "계산 중"(줄이기 여정은 목표 거리 실측 기록, 늘리기 여정은 고정 시간 안 거리) |
| `PASSED` | 통과 | 값 |
| `FAILED` | 실패(불이익 표현 없음) | 값 또는 "목표 거리 미완주"(줄이기)·"고정 시간 미달"(늘리기) |
| `NOT_APPLICABLE` | 측정·짧은 기록: 비움 / 기록 유지: report `passed` 기준 통과·실패 | 값 또는 비움 |

화면의 통과 표시는 기록 도전이면 004 `judgement.status`, 그 외에는 report `passed`를 쓴다. 실패 이유 한 줄은 미완료 → 처짐 → 범위 70% 미달 → 거리 부족(늘리기) 또는 목표 기록 미달(줄이기) 순서다. 처짐은 저장된 `paceCollapsed`를 읽고 1.7.0 전 report의 null만 기존 소거법으로 추정한다. 거리·기록 줄은 이유와 상관없이 항상 보인다. 실제 거리로 "30분 안에 4.88km · 목표 5km"를 보이고 판정 거리가 다르면 "경사 반영 5.02km"를 함께 보인다. 거리만 부족하면 "페이스는 지켰지만 목표까지 120m 모자라요"처럼 원래 목표와 판정 거리의 차이를 보여 준다.

## 010이 읽는 값

`ReportForFeedback`: `inRangeTimeRatio?`, `passed?`, `improvement.kind`, `improvement.phraseKey`, `improvement.numbers`, `recommendation.kind`, `recommendation.reason`. 결과 수준 안내가 있으면 `recommendation.kind=CHALLENGE`라서 010은 따로 읽지 않아도 다음 행동이 어긋나지 않는다. `improvement`는 001 1.1.0 `Report.improvement`에서 읽는다. 010은 이 값과 어긋나는 다음 행동을 권하는 문장을 버린다(010 FR-012).

## 011이 읽는 값

- 상세: 001 report 영역(`splitPaceCv`, `improvement`, `gapSource`, 1.6.0 `fixedTimeDistanceMeasurement` 포함) 그대로. 늘리기 여정 성장 추이는 저장된 고정 시간 안 거리를 읽고 다시 계산하지 않는다. `ReportDetail`은 그 기기에만 있는 보조값이라 없을 수 있고, 화면은 이 값 없이도 그린다. 화면 문구는 "목표보다 느려지지 않은 시간 N%"(내림 정수)로 결과 화면과 같다.
- 그래프: `ChartSeriesBuilder.build(run, elevationProfile, fatigue)`와 `SyncedMetricCharts`(core/designsystem, 011 `LineChart` 기본형 확장)를 그대로 쓴다. `elevationProfile`은 001 1.1.0 `Report.elevationProfile`이다.
- 칼로리: 저장된 `CalorieEstimate`만 쓰고 `MetCalorieEstimator`를 다시 부르지 않는다. 새 기록의 칼로리 계산은 009 종료 처리 한 곳에서만 한다.
- 체감 강도 수정: `RunRepository.supplementReport`로 `perceivedExertion`만 바꾼다. 추천은 다시 계산하지 않는다.

## 012가 쓰는 값

012는 XP 적립 결과를 [screen-slots.md](screen-slots.md)의 `XP` 자리에 넘긴다. 009 값은 읽지 않는다.

## 호환 규칙

필드 추가는 minor, 의미 변경·삭제는 major. 1.1.0(2026-11-06)은 `fixedTimeDistanceMeasurement`·`levelGuidance`를 더하고 `passed`의 여정별 조건을 적은 minor 개정이며 001 계약 1.6.0이 선행 조건이다. 001 계약 1.1.0(`Report.splitPaceCv` 새 필드와 `splitPaceVariationSecPerKm` deprecated, `Report.improvement`, `Report.gapSource`, `Report.elevationProfile`, `Tracking.segments`, `Tracking.fatigueEvaluation`)이 이 계약의 선행 조건이다.

2026-11-09 판정 변경은 `report-1.4.0`으로 구분한다. 001 계약 1.7.0의 선택 필드 `FixedTimeDistanceMeasurement.gapDistanceMeters`·`Report.paceCollapsed`가 선행 조건이다. 009가 같은 고정 시간 구간의 GAP 거리를 페이스 판정과 같은 출처(DEM → 기기 고도 → 없음)로 계산해 5단계의 같은 트랜잭션에 저장한다. 고도 자료가 없으면 null이며 판정 거리는 실제 거리다. 서버는 EXTEND 통과의 판정 거리 ≥ 목표 × 0.99, paceCollapsed=true이면 passed=false, GAP 거리 0 이상을 검사한다. 1.4.0 전 report는 예전 규칙으로 검사하며 재판정하지 않는다. 001 필드 정의는 001에서 별도로 고친다.
