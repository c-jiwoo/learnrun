# 008 검증 시나리오

006 없이 001 `SampleRunGenerator` 기록을 `FatigueEngine.replay`에 넣어 검증한다. 001 시나리오(`FATIGUE`, `HIGH_HEART_RATE`, `NO_CADENCE`, `WATCH_ONLY`, `INTERVAL`)에 008 전용 `FatigueScenarios`를 조합한다. 모든 시나리오는 seed `8008`, clock `2026-10-20T06:00:00Z`, `Asia/Seoul`로 고정한다.

## 준비

```bash
cd android
./gradlew :core:domain:test --tests "com.learnrun.core.domain.fatigue.*"
./gradlew :feature:fatigue:testDebugUnitTest
./gradlew :core:fixtures:test --tests "*FatigueScenarios*"
```

기대: 모든 테스트 통과. 재생 결과는 같은 seed로 두 번 돌려도 신호 id·시각·evidence가 같다.

## US1 휴대폰 피로 신호

| 시나리오 | fixture | 기대 결과 | 대응 |
| --- | --- | --- | --- |
| 15분부터 케이던스 −7%, GAP 페이스 +12%가 3분 | `CADENCE_DROP_15MIN`(001 `FATIGUE` 기반) | `FATIGUE` 1개, `startedAt` = 이동 15:00, causes `[CADENCE_DROP, PACE_SLOWDOWN]` | US1-1 |
| 케이던스 유지, 1분 GAP 페이스 변동 폭 2.3배가 2분 30초 | `PACE_UNSTABLE` | `FATIGUE` 1개, causes `[PACE_UNSTABLE]` | US1-2 |
| 12분에 30초 자동 일시정지 | `AUTO_PAUSE_30S` | 신호 0개 | US1-3, SC-007 |
| 시작 2분 안 큰 흔들림 | `EARLY_SPIKE` | 신호 0개 | US1-4, SC-007 |
| 18분에 10초 GPS 튐 | `GPS_SPIKE_10S` | 신호 0개 | US1-5 |
| 체크인 피로도 4, 케이던스 하락 1분 10초 | `SENSITIVE_CHECKIN` | `FATIGUE` 1개, `sensitive=true` | US1-6 |
| 동작 권한 거절, 페이스 저하 2분 | 001 `NO_CADENCE` + 저하 구간 | causes `[PACE_SLOWDOWN]`, `CADENCE_DROP` 없음 | US1-7 |
| 고도 없음, 페이스 저하 3분 | `NO_ELEVATION` | 신호 0개(지속 4분 필요), 5분이면 1개 | Edge(GAP 없음) |
| 인터벌 빠른 구간·회복 구간 교대 | 001 `INTERVAL` | 의도한 페이스 변화로 신호 0개 | FR-011 |
| 이동 9분 기록 | `SHORT_9MIN` | `evaluated=false`, `TOO_SHORT` | FR-004 |

## US2 코칭

`CoachingPolicyTest`에 신호 이벤트 목록을 넣고 `CoachingRequest`·`VoiceLog`를 확인한다. 006은 `FakeCoachOutputPort`(요청 즉시 `onSpoken`)로 대신한다.

| 입력 | 기대 결과 | 대응 |
| --- | --- | --- |
| `CADENCE_DROP` 신호 열림 | 10초 안 `fatigue.cadence`, `turnOnMetronome=true`, VoiceLog에 trigger·metronome 기록 | US2-1, SC-002 |
| `experience=NEW`, 안내 뒤 신호 2분 지속 | `fatigue.walk` 1회 | US2-2, SC-006 |
| 60초 전 같은 안내 | 요청 없음, 90초 뒤 요청 | US2-3, SC-002 |
| 같은 종류 4번째 | 요청 없음, 신호 `spoken`은 이전 값 유지 | US2-4 |
| 피로·과강도 동시 | `fatigue.overload` 먼저, 다음 간격에 `fatigue.cadence` | US2-5 |
| 상한 초과 5분 | `fatigue.stop` 1회, 이후 없음 | US2-6, US3-5 |

## US3 심박

| 시나리오 | fixture | 기대 결과 | 대응 |
| --- | --- | --- | --- |
| birthYear 1986(2026년 40세 → 상한 162), 165bpm 2분 30초 | 001 `HIGH_HEART_RATE` | `OVERLOAD` 1개, `fatigue.overload` 발화 | US3-1 |
| 앞·뒤 페이스 차 3%, 뒤 심박 +6% | `HR_DRIFT` | `DRIFT` 1개, `decouplingPct` 저장 | US3-2 |
| 20분부터 40초 심박 끊김 | `HR_GAP_40S` | 끊긴 동안 심박 판정 없음, 복귀 후 다시 판정 | US3-3 |
| birthYear 없음 | `NO_BIRTH_YEAR` | `hrLimitBpm=171`, `hrLimitSource=DEFAULT` | US3-4 |
| 끊긴 구간을 013이 나중에 채움 | `HR_BACKFILL` | 달리는 중 신호는 그대로, `overloadTotalMs`·`decouplingPct`만 갱신 | Edge |
| "워치만" 기록 | 001 `WATCH_ONLY` | 신호는 같은 규칙으로 생성, `voiceLogs` 빈 목록, `liveEvaluated=false` | Edge |

## US4 리포트 값

`FatigueSectionMapperTest`로 확인한다.

| 기록 | 기대 결과 | 대응 |
| --- | --- | --- |
| `CADENCE_DROP_15MIN` | `text` = "15분부터 케이던스가 떨어졌어요(초반 172 → 후반 160 SPM)", `improvementHint.text` = "15분부터 케이던스가 떨어졌어요" | US4-1, SC-004 |
| `HR_DRIFT` + 과강도 3분 | `heartRate` 존재, `overloadTotalMs=180000` | US4-2, SC-005 |
| 신호 없음 | `NO_SIGNAL`, "이번엔 피로 신호가 없었어요" | US4-3 |
| `SHORT_9MIN` | `NOT_EVALUATED`, "판정할 만큼 길지 않았어요" | US4-4 |
| 심박 없는 모든 fixture | `heartRate=null` | SC-005 |

## 문구 검사

```bash
./gradlew :core:domain:test --tests "*CoachPhraseRuleCheckerTest*"
```

기대: `fatigue.*` 키와 섹션 템플릿 전부 위반 0건, 금지 표현·질환명 0건(SC-003, US4-5). 20자 초과 경고가 나온 문구는 TTS 실측 3초 이내를 기록한다.

## SC-001 정확도

팀이 라벨링한 "피로 있음" 20개·"피로 없음" 20개 기록을 `core/fixtures/src/test/resources/fatigue/labeled/`에 두고 평가 테스트를 돌린다.

```bash
./gradlew :core:domain:test --tests "*FatigueLabeledEvaluationTest*"
```

기대: 재현율 ≥ 80%, 거짓 신호율 ≤ 10%. 미달이면 테스트는 실패로 표시하고 결과 표(기록별 신호 유무)를 리포트로 남긴다. 기준 값을 바꾸면 `fatigue-rules.json` 버전을 올린다.
