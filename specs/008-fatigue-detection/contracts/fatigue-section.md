# 008 → 009 피로도 카드 계약 1.0.0

009 결과 화면의 피로도 카드(RP-09, 이전 이름 피로 구간 섹션)와 "다음에 고칠 점"(009 FR-017·FR-018)에 넘기는 값이다. 009는 [../../009-run-result-report/contracts/screen-slots.md](../../009-run-result-report/contracts/screen-slots.md)의 `FATIGUE` 자리에 이 모델을 그린다. 008은 화면 배치를 정하지 않는다.

(2026-11-16, S15P31E104-622) 워치 없이 달린 기록은 009가 이 모델의 신호 문구 대신 "워치를 차고 달리면 피로도를 볼 수 있어요"만 그린다(009 FR-049). 이 모델의 `firstSignal`·`improvementHint`는 워치 여부와 상관없이 만들어 고칠 점에 쓴다. 화면은 `HeartRateLine`의 `decouplingPct`·`overloadTotalMs` 숫자를 표시하지 않는다(008 FR-028).

## 제공 함수

`FatigueSectionMapper.map(run: RunRecord, evaluation: FatigueEvaluation?): FatigueSectionModel` (`core/domain/fatigue/report`). 순수 함수이며 저장된 값(`fatigueSignals`, 001 1.1.0 `Tracking.fatigueEvaluation`)만 읽고 다시 판정하지 않는다. 결과 화면과 011 상세가 같은 함수를 쓴다.

## FatigueSectionModel

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `state` | `NOT_EVALUATED` / `NO_SIGNAL` / `HAS_SIGNAL` / `PENDING` | `PENDING`은 판정 요약이 아직 없는 상태다("워치만" 기록 수신 직후 경우는 2026-11-16 삭제). |
| `notEvaluatedText?` | String | `TOO_SHORT` → "판정할 만큼 길지 않았어요", `NO_PACE_DATA` → "페이스 정보가 부족해 판정하지 못했어요". `NOT_EVALUATED`일 때만. |
| `noSignalText?` | String | "이번엔 피로 신호가 없었어요". `NO_SIGNAL`일 때만. |
| `firstSignal?` | `FirstSignalLine` | 첫 `FATIGUE` 신호. 없으면 첫 `OVERLOAD`. |
| `heartRate?` | `HeartRateLine` | 판정 완료했고 심박 시계열이 있는 기록만. 미판정·대기 또는 시계열이 없으면 null이다. 숫자는 화면에 표시하지 않는다(FR-028, 2026-11-16). |
| `improvementHint?` | `ImprovementHint` | 009 고칠 점 1순위 입력. 첫 `FATIGUE` 신호가 있을 때만. |
| `ruleVersion` | String | |

`FirstSignalLine`

| 필드 | 타입 | 예 |
| --- | --- | --- |
| `startedMinute` | Int | 이동 시간 기준 분, 내림. 15 |
| `causes` | List<String> | 001 원인 코드 |
| `text` | String | "15분부터 케이던스가 떨어졌어요(초반 172 → 후반 160 SPM)" |
| `numbers` | Map<String, Double> | `baselineCadenceSpm=172`, `laterCadenceSpm=160` 등 `evidence`에서 그대로 복사 |

문구 템플릿(코치 규칙 checker 대상, 표시 숫자는 반올림 정수이며 페이스는 `분:초 /km`):

| 대표 원인(우선순위 순) | 템플릿 |
| --- | --- |
| `CADENCE_DROP` | "{m}분부터 케이던스가 떨어졌어요(초반 {b} → 후반 {l} SPM)" |
| `PACE_SLOWDOWN` | "{m}분부터 페이스가 느려졌어요(초반 {b} → 후반 {l} /km)" |
| `PACE_UNSTABLE` | "{m}분부터 페이스가 흔들렸어요" |
| `HR_OVER_LIMIT` | "{m}분부터 심박이 올라갔어요" |

`HeartRateLine`: `decouplingPct?: Double`, `overloadTotalMs: Long`, `text: String`. 문구는 "심박이 올라갔어요" 수준만 쓰고(US4-2), 드리프트가 없고 과강도 누적이 0이면 "심박이 안정적이었어요". 앞뒤 심박을 비교할 수 없어 `driftDetected=null`이면 "심박을 충분히 비교하지 못했어요"로 표시한다. 과강도 누적이 있으면 드리프트 여부와 관계없이 "심박이 올라갔어요"로 표시한다. 질환명·원인 단정·의료 판단은 쓰지 않는다(SC-003).

`ImprovementHint`: `kind = FATIGUE`, `startedMinute: Int`, `primaryCause: String`, `text: String`(US3-1의 "15분부터 케이던스가 떨어졌어요", 괄호 숫자 없이), `numbers`(FirstSignalLine과 같은 값). 009는 이 문구를 고칠 점에 그대로 쓰고, 010에는 `startedMinute`·`primaryCause`만 넘긴다.

## 숫자 일치

`text` 안 숫자와 `numbers`는 같은 `evidence` 값에서 만든다. SC-004 검증은 저장된 케이던스·GAP 시계열로 `baseline*`·`later*`를 다시 계산해 `numbers`와 비교한다(허용 오차: 표시 단위 반올림 ±1).

## 구현 연결

모델 원본은 `core/domain/fatigue/report/FatigueSectionModel.kt`다. 기존 009의 `report.slot`·`report.coaching` 타입 이름은 typealias로 같은 모델을 가리킨다. 009 `ResultScreenModule`은 실제 섹션 매퍼를 제공하고 `ReportModule`은 같은 매퍼의 고칠 점 힌트를 판정 엔진에 연결한다. `ImprovementHintProvider.hintFor(tracking, evaluation, startedAt)`의 시작 시각은 필수이며, `RunRecord`로 판정할 때 그 기록의 실제 `startedAt`을 전달한다. 고칠 점 매퍼에서 `endedAt - elapsedMs`로 역산하지 않는다. 화면 배치는 바꾸지 않는다.

`startedMinute`는 신호 시작까지의 경과 시간에서 일시정지·`STOPPED_EXCLUDED` 구간의 합집합을 빼고 분 단위로 내린다. `numbers`는 evidence 정밀도를 유지하며 표시할 때만 반올림한다. 후반 근거가 없는 과거 신호는 괄호 숫자를 생략한다. 미판정·대기 상태에는 신호와 고칠 점을 만들지 않는다.

수치 비교 괄호가 붙은 SCREEN 문구는 본문 말투와 숫자 표기를 구분해 검사한다. 금지 표현 검사는 괄호를 포함한 원문 전체에 적용하며, VOICE 문구의 말투 검사 규칙은 유지한다.

SC-004 재계산 테스트는 표본별 기대 원인을 고정한다. 케이던스 하락 표본은 `baselineCadenceSpm`·`laterCadenceSpm` 존재를 먼저 확인하고 각각 비교한다. 케이던스가 없는 페이스 저하 표본은 두 키가 없는지 확인한 뒤 페이스 쌍을 비교한다. 키 존재 여부를 이유로 비교를 건너뛰지 않는다.
