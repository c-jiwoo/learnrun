# 008 → 009 피로 구간 섹션 계약 1.0.0

009 결과 화면의 피로 구간 섹션(RP-09)과 "다음에 고칠 점"(009 FR-017·FR-018)에 넘기는 값이다. 009는 [../../009-run-result-report/contracts/screen-slots.md](../../009-run-result-report/contracts/screen-slots.md)의 `FATIGUE` 자리에 이 모델을 그린다. 008은 화면 배치를 정하지 않는다.

## 제공 함수

`FatigueSectionMapper.map(run: RunRecord, evaluation: FatigueEvaluation?): FatigueSectionModel` (`core/domain/fatigue/report`). 순수 함수이며 저장된 값(`fatigueSignals`, 001 1.1.0 `Tracking.fatigueEvaluation`)만 읽고 다시 판정하지 않는다. 결과 화면과 011 상세가 같은 함수를 쓴다.

## FatigueSectionModel

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `state` | `NOT_EVALUATED` / `NO_SIGNAL` / `HAS_SIGNAL` / `PENDING` | `PENDING`은 "워치만" 기록이 넘어왔지만 판정 전인 짧은 순간. |
| `notEvaluatedText?` | String | `TOO_SHORT` → "판정할 만큼 길지 않았어요". `NOT_EVALUATED`일 때만. |
| `noSignalText?` | String | "이번엔 피로 신호가 없었어요". `NO_SIGNAL`일 때만. |
| `firstSignal?` | `FirstSignalLine` | 첫 `FATIGUE` 신호. 없으면 첫 `OVERLOAD`. |
| `heartRate?` | `HeartRateLine` | 심박 시계열이 있는 기록만. 없으면 null이고 화면에서 숨긴다(FR-028, SC-005). |
| `improvementHint?` | `ImprovementHint` | 009 고칠 점 1순위 입력. 첫 `FATIGUE` 신호가 있을 때만. |
| `ruleVersion` | String | |

`FirstSignalLine`

| 필드 | 타입 | 예 |
| --- | --- | --- |
| `startedMinute` | Int | 이동 시간 기준 분, 내림. 15 |
| `causes` | List<String> | 001 원인 코드 |
| `text` | String | "15분부터 케이던스가 떨어졌어요(초반 172 → 후반 160 SPM)" |
| `numbers` | Map<String, Double> | `baselineCadenceSpm=172`, `laterCadenceSpm=160` 등 `evidence`에서 그대로 복사 |

문구 템플릿(코치 규칙 checker 대상, 숫자는 반올림 정수):

| 대표 원인(우선순위 순) | 템플릿 |
| --- | --- |
| `CADENCE_DROP` | "{m}분부터 케이던스가 떨어졌어요(초반 {b} → 후반 {l} SPM)" |
| `PACE_SLOWDOWN` | "{m}분부터 페이스가 느려졌어요(초반 {b} → 후반 {l} /km)" |
| `PACE_UNSTABLE` | "{m}분부터 페이스가 흔들렸어요" |
| `HR_OVER_LIMIT` | "{m}분부터 심박이 올라갔어요" |

`HeartRateLine`: `decouplingPct?: Double`, `overloadTotalMs: Long`, `text: String`. 문구는 "심박이 올라갔어요" 수준만 쓰고(US4-2), 드리프트가 없으면 "심박이 안정적이었어요". 질환명·원인 단정·의료 판단은 쓰지 않는다(SC-003).

`ImprovementHint`: `kind = FATIGUE`, `startedMinute: Int`, `primaryCause: String`, `text: String`(US3-1의 "15분부터 케이던스가 떨어졌어요", 괄호 숫자 없이), `numbers`(FirstSignalLine과 같은 값). 009는 이 문구를 고칠 점에 그대로 쓰고, 010에는 `startedMinute`·`primaryCause`만 넘긴다.

## 숫자 일치

`text` 안 숫자와 `numbers`는 같은 `evidence` 값에서 만든다. SC-004 검증은 저장된 케이던스·GAP 시계열로 `baseline*`·`later*`를 다시 계산해 `numbers`와 비교한다(허용 오차: 표시 단위 반올림 ±1).
