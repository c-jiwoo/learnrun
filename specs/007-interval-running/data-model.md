> 폐기(2026-11-05): 007 인터벌 러닝은 앱·워치·서버에서 제거한다. 아래 내용은 이전 설계 참고용이며 구현 기준으로 쓰지 않는다. 현재 기준은 [폐기 결정](spec.md)을 따른다.

# 007 데이터 모델

001 [data-model.md](../001-foundation/data-model.md)의 `RunRecord.intervals`(`Interval`)를 구간 저장소로 쓰고 다시 정의하지 않는다. 여기서는 그 필드를 007이 어떻게 채우는지, 달리는 중 상태, 001에 더할 인터벌 요약만 적는다. 001 계약 1.1.0 필드(`tracking.segments`, `completed`, `intervalSummary` 등)는 [006 run-record-output.md](../006-run-tracking-coach/contracts/run-record-output.md)와 001 data-model을 따른다.

## 1. 인터벌 구성 — IntervalPlan

시작 전 `IntervalPlanner`가 만들고, 시작할 때 `IntervalPolicy.initialRecord`가 `intervals`(계획 값)와 `intervalSummary`(구성 정보)로 나눠 돌려주면 006이 run 생성과 같은 트랜잭션에 저장한다. 시작 전에는 저장하지 않는다(005 준비 상태가 버려지면 같이 사라진다).

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| variant | `DEFAULT` / `WALK_RUN` | `experience=NEW`면 WALK_RUN(FR-003). |
| source | `PLACEMENT` / `USER_SELECTED` | 004 배치로 인터벌인 러닝 / 기록 유지 자리에서 사용자가 고름. |
| stageTargetPace | PaceRange | 이번 러닝 선택 스테이지의 범위. `RunStartSnapshot.targetPace`와 같다. |
| heartRateBasis | `{maxHeartRate:Int, estimated:Boolean}`? | 휴대폰+워치만. 013 FR-031 값. |
| segments | List<IntervalSegmentPlan> | 순서대로 1개 이상. 기본 14개. |
| ruleVersion | String | `interval-1`. |

`IntervalSegmentPlan` → 001 `Interval`의 계획 필드에 들어간다.

| 001 필드 | 값 |
| --- | --- |
| index | 0부터 순서. 워밍업 0, 쿨다운 마지막. |
| kind | `WARMUP` / `FAST` / `RECOVERY` / `COOLDOWN` |
| plannedMs | 300,000 / 60,000 / 120,000 / 180,000(초안) |
| targetPace | FAST만 PaceRange. DEFAULT는 스테이지 −30초/km, WALK_RUN은 스테이지 범위 그대로. 나머지 null. |
| targetHeartRateMin/Max | 휴대폰+워치의 FAST(Z4)·RECOVERY(Z2). 그 외 null. |
| adjusted, originalTargetPace | 시작 때 false, null. |

검증: FAST 1개 이상, FAST·RECOVERY 수 같음, `0 < fast ≤ slow`, `targetHeartRateMin ≤ Max`. 모드가 `WATCH`이거나 종류가 측정·기록 도전이면 만들지 않는다.

## 2. 달리는 중 상태 — IntervalPolicyState

006 `run_sessions.policyState`에 JSON으로 저장한다. 별도 표 없음. 복구 뒤 이 값으로 구간 위치를 되살린다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| currentIndex | Int | 진행 중 구간. 모든 구간이 끝나면 `segments.size`. |
| segmentStartMovingMs | Long | 현재 구간이 시작된 엔진 이동 시간. |
| plannedMsOverride | Long? | 과강도로 끝낸 빠른 구간 뒤 회복 구간은 계획 길이 그대로라 보통 null. |
| preAnnounced | Boolean | 현재 구간에 대해 10초 전 예고를 했는지. |
| paceOffsetSecPerKm | Int | 피로 조정 누적(0, 20, 40). 다음 빠른 구간부터 적용. |
| adjustmentCount | Int | 0 이상. |
| handledSignalIds | Set<Id> | 008 신호 중복 반영 방지. |
| finishSuggested | Boolean | 종료 제안을 보였는지. |
| segmentStatus | List<`PLANNED / ACTIVE / DONE / CUT / UNFINISHED`> | 구간별 상태. |

### 구간 상태 전이

```text
PLANNED ──이전 구간 종료──▶ ACTIVE
ACTIVE ──이동 시간이 계획 길이에 닿음──▶ DONE ──▶ 다음 구간 ACTIVE
ACTIVE(FAST) ──008 과강도──▶ CUT ──▶ RECOVERY ACTIVE
ACTIVE ──러닝 종료──▶ UNFINISHED
PLANNED ──러닝 종료──▶ PLANNED (실제 값 null로 저장)
COOLDOWN DONE ──▶ 인터벌 끝, 기록은 사용자가 끝낼 때까지 계속(판정 밖)
```

일시정지는 상태를 바꾸지 않는다. 엔진이 이동 시간을 멈추므로 남은 시간도 멈춘다.

## 3. 구간 결과 — SegmentResult

종료 시 `SegmentJudge`가 계산해 001 `Interval`의 실제 필드에 쓴다.

| 001 필드 | 규칙 |
| --- | --- |
| startedAt, endedAt | ACTIVE 진입·종료 시각. PLANNED로 남은 구간은 null. |
| movingMs | 구간 안 엔진 이동 시간. CUT은 실제 길이. |
| averagePaceSecPerKm | 구간 이동 거리 / 이동 시간. 거리 0이면 null. |
| inRangeTimeRatio | 분모는 이동 초(일시정지·`APP_GAP` 제외)에서 `SIGNAL_LOST`·`STOPPED_EXCLUDED` 초를 뺀 판정 초. FAST: 목표 범위 안 초 / 판정 초. RECOVERY: 스테이지 범위 빠른 쪽보다 느리거나 같은 초 / 판정 초. WARMUP·COOLDOWN·제외 구간은 null. 0~1. |
| inHeartRateRangeRatio | 휴대폰+워치의 FAST·RECOVERY. 분모는 페이스 판정 초가 아니라 구간 이동 시간이다(GPS 끊김과 심박은 무관). 심박이 이동 시간의 50% 미만을 덮으면 null. 013 보충 뒤 다시 계산. |
| excluded, excludedReason | 판정 초가 이동 초의 50%(초안) 미만이거나, 이동 초가 0이거나, `UNFINISHED`면 excluded=true. 사유는 실제로 제외를 일으킨 사유다(`UNFINISHED`는 항상 `UNFINISHED`, 이동 초 0은 `PAUSED`·`APP_GAP` 중, 판정 초 부족은 `SIGNAL_LOST`·`STOPPED_EXCLUDED` 중). 여러 개면 `PAUSED` / `SIGNAL_LOST` / `STOPPED_EXCLUDED` / `APP_GAP` / `UNFINISHED` 순서의 첫 번째(001 계약 1.1.0 코드). 일부 시간만 뺀 구간은 excluded=false, 사유 null. 제외면 inRangeTimeRatio는 null. WARMUP·COOLDOWN은 판정 대상이 아니므로 excluded=false, 비율 null. |
| adjusted, originalTargetPace | 피로 조정이 적용된 FAST, 과강도로 CUT된 FAST. 원래 목표를 남긴다. |

## 4. 인터벌 요약 — IntervalSummary (001 계약 1.1.0)

저장: 001 1.1.0 `tracking.intervalSummary`(Room `run_interval_summaries`·`run_interval_adjustments`, 서버 tracking JSONB). 인터벌 러닝에만 있고 다른 종류는 null이다. 작성자는 휴대폰 tracking(종료 시 007 정책 `finalize`)이다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| variant, source | 1절 값 | 시작 때 저장, 이후 불변. |
| stageTargetPace | PaceRange | 회복 달성률 기준. |
| maxHeartRate, maxHeartRateEstimated | Int?, Boolean? | 휴대폰+워치만. |
| plannedWorkSegments, finishedWorkSegments | Int, Int | 계획된 FAST+RECOVERY 전체 수(완료 분모) / DONE·CUT 수. |
| completed | Boolean? | 시작 때 null, 종료 때 `finished ≥ planned × 0.5`. 006 `tracking.completed`에도 같은 값. |
| fastAverageRatio, recoveryAverageRatio | Double?, Double? | 판정 가능한 구간이 없으면 null. 0~1. |
| judgeable | Boolean? | 끝난 FAST 중 제외가 절반 미만이고 판정 가능한 FAST가 1개 이상. PLANNED로 남은 구간은 세지 않는다. |
| passed | Boolean? | `completed && judgeable && fastAverageRatio ≥ 0.70`. 미완료·판정 불가면 null. |
| adjustmentCount | Int | ≥ 0. |
| adjustments | List<IntervalAdjustment> | 아래. 시각 순. |
| finishSuggestedAt | Instant? | 종료 제안 시각. |
| ruleVersion | String | `interval-1`. |

`IntervalAdjustment`: `{at:Instant, reason:FATIGUE/OVERLOAD, signalId:Id, segmentIndex:Int, fromPace:PaceRange?, toPace:PaceRange?}`. OVERLOAD는 `segmentIndex`가 CUT된 구간이고 페이스 값은 null이다.

### 001 다른 필드와의 관계

| 001 필드 | 인터벌에서 |
| --- | --- |
| `report.inRangeTimeRatio` | null(001 규칙). 구간 달성률을 넣지 않는다. |
| `report.passed` | 009가 `intervalSummary.passed`를 복사한다. |
| `report.splitPaceCv` | 0~1. 009 규칙대로 계산하되 인터벌 섹션에는 쓰지 않는다. |
| `tracking.completed` | `intervalSummary.completed`와 같은 값(006 FR-039). |
| `judgement.stageRunRecognized` | 004가 `completed`로 기록 유지 1회 인정 여부를 정한다. `passed`로 승급하지 않는다. 012 XP·연속 기록은 이 값이 아니라 `tracking.completed`로 센다. |
| `tracking.maxContinuousMovingMs`, `durationGoalAchieved` | null(006 FR-038 적용 안 함). |
| `recommendation` | 인터벌 조정을 넣지 않는다(research 9절). |

## 5. 심박 구간 표 참조

| 구간 kind | zone | 최대 심박 대비 |
| --- | --- | --- |
| FAST | Z4 | 80~90% |
| RECOVERY | Z2 | 60~70% |

경계와 최대 심박 추정은 013 FR-031 소유다. 013이 표를 바꾸면 `interval-1` 다음 버전에서 따라간다. 이미 시작한 기록의 bpm 값은 바꾸지 않는다.
