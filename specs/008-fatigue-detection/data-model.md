# 008 데이터 모델

001 [data-model.md](../001-foundation/data-model.md)의 `RunRecord.fatigueSignals`(`FatigueSignal`)와 `voiceLogs`(`VoiceLog`)를 다시 정의하지 않고, 008이 채우는 값의 범위·코드·규칙만 정한다. `?`는 null 허용이다. 타입 이름은 001 공통 타입을 쓴다.

## 1. 피로·과강도 신호 — 001 `FatigueSignal`

저장: 001 그대로(Room `run_signals`, 서버 `tracking.fatigueSignals`). 008이 만들고 006이 tracking 영역에 담아 동기화한다.

| 필드 | 008 규칙 |
| --- | --- |
| `id` | 신호를 열 때 `IdGenerator`로 발급. 재생 판정은 `runId + kind + startedAt` 기반 UUIDv5로 만들어 같은 기록을 다시 재생해도 같은 id다. |
| `kind` | `FATIGUE`, `OVERLOAD`, `DRIFT`. |
| `startedAt`, `endedAt?` | 조건이 참이 된 시각, 60초 이상 거짓이 된 시각(research 4절). 달리기 종료 때 열려 있으면 `endedAt = run.endedAt`. `DRIFT`는 뒤 절반 시작 시각·`run.endedAt`. |
| `causes` | `CADENCE_DROP`, `PACE_SLOWDOWN`, `PACE_UNSTABLE`, `HR_OVER_LIMIT`, `HR_DRIFT` 중 1개 이상, 중복 없음, 위 순서로 정렬. `FATIGUE`는 앞 세 개만, `OVERLOAD`는 `HR_OVER_LIMIT`, `DRIFT`는 `HR_DRIFT`. 케이던스가 없는 기록에는 `CADENCE_DROP`이 없다(FR-009). |
| `evidence` | 아래 키 표. 값은 유한한 Double, 단위는 키 접미사로 나타낸다. 비율은 0~∞의 배수(1.10 = 10% 느림). |
| `sensitive` | 민감 기준 적용 여부(FR-008). 같은 기록의 모든 신호에 같은 값. |
| `spoken` | 이 신호로 발화한 안내가 하나라도 있으면 true. 3회 상한·"워치만"이면 false. |
| `ruleVersion` | `fatigue-1.0.0` 형식. 기록 안에서 모두 같다. |

`evidence` 키:

| kind / cause | 키 |
| --- | --- |
| `CADENCE_DROP` | `baselineCadenceSpm`, `cadenceAtDetectSpm`, `laterCadenceSpm`, `cadenceRatio` |
| `PACE_SLOWDOWN` | `baselineGapPaceSecPerKm`, `gapPaceAtDetectSecPerKm`, `laterGapPaceSecPerKm`, `paceRatio`, `gapAvailable`(1/0) |
| `PACE_UNSTABLE` | `baselinePaceRangeSecPerKm`, `recentPaceRangeSecPerKm`, `rangeRatio` |
| `HR_OVER_LIMIT` | `hrLimitBpm`, `hrAtDetectBpm`, `overloadMs` |
| `HR_DRIFT` | `firstHalfHrPerSpeed`, `secondHalfHrPerSpeed`, `decouplingPct`, `paceDiffPct`, `hrRisePct` |

`later*`는 `startedAt`부터 `endedAt`까지 이동 시간 평균이며 달리기가 끝날 때 확정한다. 009의 "초반 172 → 후반 160 SPM"은 `baselineCadenceSpm` → `laterCadenceSpm`이다(SC-004 재계산 기준).

검증: `startedAt` ≥ 시작 후 3분 지점(이동 시간 기준), 일시정지·멈춤 구간 안에서 시작하지 않는다(SC-007). `endedAt` ≥ `startedAt`.

상태 전이: `OPEN(endedAt=null) → CLOSED`. 닫힌 신호는 다시 열지 않고 새 신호를 만든다. 달리기가 끝나면 모든 신호가 CLOSED다.

## 2. 코칭 발화 — 001 `VoiceLog`

저장: 001 그대로. 008이 요청하고 006이 재생한 뒤 `spokenAt`을 돌려주면 008이 로그 한 줄을 만든다.

| 필드 | 008 규칙 |
| --- | --- |
| `at` | 006이 재생을 시작한 시각. 신호 시각 + 10초 이내(SC-002). |
| `phraseKey` | `fatigue.cadence`, `fatigue.unstable`, `fatigue.overload`, `fatigue.walk`, `fatigue.stop`. 처음 1km 과강도 안내는 006 키(`firstKm.tooFast`)로 006이 쓴다. |
| `text` | `coach-rules.json`의 해당 키 문구. 코치 checker 통과 문구만. |
| `triggerSignalId` | 해당 `FatigueSignal.id`. |
| `metronomeRequested` | `fatigue.cadence`만 true. 사용자가 직접 끈 경우에도 요청 사실은 true로 남기고 실제 켜짐은 006이 정한다. |
| `ruleVersion` | 코치 규칙 버전(001). |

## 3. 판정 요약 — FatigueEvaluation (008 추가)

저장: Room `run_fatigue_evaluations`(PK/FK `runId`). 서버 동기화는 001 1.1.0의 선택 필드 `tracking.fatigueEvaluation`이 생긴 뒤 같은 모양으로 보낸다(research 11절). 기록 하나에 하나.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `runId` | Id | 001 RunRecord FK. |
| `ruleVersion` | String | 판정 기준 세트 버전. |
| `evaluated` | Boolean | false면 `notEvaluatedReason` 필수, 신호 목록은 빈 목록. |
| `notEvaluatedReason?` | `TOO_SHORT` / `NO_PACE_DATA` | 이동 시간 10분 미만 / 유효 GPS 페이스 창 없음. |
| `sensitive` | Boolean | 출발 때 고정한 민감 기준. |
| `sensitiveReasons` | List<`CHECKIN_PAIN`/`CHECKIN_FATIGUE`/`PREV_RPE_HIGH`/`PREV_STAGE_FAILED`> | 근거. LLM 입력(010)에는 넘기지 않는다. |
| `cadenceAvailable`, `gapAvailable` | Boolean, Boolean | 판정에 케이던스·GAP을 쓸 수 있었는지. |
| `hrLimitBpm?` | Int | 심박 데이터가 있는 기록만. |
| `hrLimitSource?` | `BIRTH_YEAR` / `DEFAULT` | 나이 계산 여부. |
| `decouplingPct?` | Double | 심박이 있고 앞·뒤 절반 모두 계산 가능한 경우만. |
| `driftDetected?` | Boolean | 심박 기록만. |
| `overloadTotalMs?` | Long ≥0 | 심박 기록만. 0은 측정했는데 없었다는 뜻이다. |
| `liveEvaluated` | Boolean | 달리는 중 판정했으면 true, "워치만"은 false. |
| `evaluatedAt` | Instant | 확정 시각. |

상태 전이: `LIVE`(달리는 중, Room 메모리 상태) → `FINAL`(종료 처리에서 한 번 저장). 013이 심박을 나중에 채우면 심박 항목(`decouplingPct`, `driftDetected`, `overloadTotalMs`)만 다시 계산해 덮어쓴다. 휴대폰 규칙 신호는 다시 판정하지 않는다(013 US3-1).

## 4. 판정 기준 세트 — FatigueRuleSet

저장: `shared/rules/fatigue-rules.json`(레포 파일, DB 없음). 필드는 `version: String`과 research 12절의 키 전부. 모든 수치 > 0, 비율 키는 0~1 또는 배수 > 1. 빌드 때 스키마 검사에 실패하면 빌드를 멈춘다.

## 5. 실행 중 상태(저장 안 함)

| 타입 | 내용 |
| --- | --- |
| `FatigueContext` | 출발 때 고정: `experience`, `birthYear?`, `checkIn?`, 직전 기록 체감·직전 스테이지 통과, `mode`, `runKind`. |
| `LiveRunFrame` | 5초 tick 입력. [contracts/live-coaching.md](contracts/live-coaching.md). |
| `EngineState` | 기준값, 최근 10분 1분 창, 조건별 지속 타이머, 열린 신호, 안내 횟수·마지막 시각. 프로세스가 죽으면 006 중간 저장 이후 기록을 재생해 복원한다. |

## 6. 001과의 관계

- 체크인(`CheckIn`), 체감 강도·통과(`RunRecord.perceivedExertion`, `passed`), 프로필(`experience`, `birthYear`), 심박(`heartRateSamples`), 구간(`intervals`)은 읽기만 한다.
- `FatigueSignal`·`VoiceLog`는 006이 소유한 tracking 영역에 들어간다. 008은 `RunRepository.appendTracking` 패치에 담아 쓰고, 영역 revision은 001 규칙을 따른다.
