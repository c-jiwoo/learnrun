# 008 검증 시나리오

006 없이 001 `SampleRunGenerator` 기록을 `FatigueEngine.replay`에 넣어 검증한다. 001 시나리오(`FATIGUE`, `HIGH_HEART_RATE`, `NO_CADENCE`, `WATCH_ONLY`, `INTERVAL`)에 008 전용 `FatigueScenarios`를 조합한다. 모든 시나리오는 seed `8008`, clock `2026-10-20T06:00:00Z`, `Asia/Seoul`로 고정한다.

## 준비

```bash
cd android
./gradlew :core:domain:test --tests "com.learnrun.core.domain.fatigue.*"
./gradlew :feature:fatigue:testDebugUnitTest
./gradlew :core:fixtures:test --tests "*FatigueScenarios*"
```

기대: 모든 테스트 통과. 재생 결과는 같은 seed로 두 번 돌려도 신호 id·시각·evidence가 같다. 같은 1Hz 샘플을 `LiveFrameAssembler`(달리는 중)와 `RecordFrameSource`(저장 기록)에 넣으면 같은 5초 프레임이 나온다.

실행 결과는 `specs/008-fatigue-detection/verification.md`에 명령, 실행 일시, 통과·실패 수, 표와 다른 항목을 남긴다.

## US1 휴대폰 피로 신호

| 시나리오 | fixture | 기대 결과 | 대응 |
| --- | --- | --- | --- |
| 15분부터 케이던스 −7%, GAP 페이스 +12%가 3분 | `CADENCE_DROP_15MIN`(001 `FATIGUE` 기반) | `FATIGUE` 1개, `startedAt` = 이동 15:00, causes `[CADENCE_DROP, PACE_SLOWDOWN]` | US1-1 |
| 케이던스 유지, 1분 GAP 페이스 변동 폭 2.3배가 2분 30초 | `PACE_UNSTABLE` | `FATIGUE` 1개, causes `[PACE_UNSTABLE]` | US1-2 |
| 12분에 30초 자동 일시정지 | `AUTO_PAUSE_30S` | 신호 0개 | US1-3, SC-007 |
| 자동 일시정지 끔, 14분에 40초 `STOPPED_EXCLUDED` 구간 | `STOPPED_40S` | 신호 0개, 그 구간은 1분 창에서 빠짐 | FR-002, SC-007 |
| 시작 2분 안 큰 흔들림 | `EARLY_SPIKE` | 신호 0개 | US1-4, SC-007 |
| 18분에 10초 GPS 튐 | `GPS_SPIKE_10S` | 신호 0개 | US1-5 |
| 체크인 피로도 4, 케이던스 하락 1분 10초 | `SENSITIVE_CHECKIN` | `FATIGUE` 1개, `sensitive=true` | US1-6 |
| 동작 권한 거절, 페이스 저하 2분 | 001 `NO_CADENCE` + 저하 구간 | causes `[PACE_SLOWDOWN]`, `CADENCE_DROP` 없음 | US1-7 |
| 고도 없음, 페이스 저하 3분 | `NO_ELEVATION` | 신호 0개(지속 4분 필요), 5분이면 1개 | Edge(GAP 없음) |
| 인터벌 빠른 구간·회복 구간 교대 | 001 `INTERVAL` | 의도한 페이스 변화로 신호 0개 | FR-011 |
| 이동 9분 기록 | `SHORT_9MIN` | `evaluated=false`, `TOO_SHORT` | FR-004 |

## US2 코칭

`CoachingPolicyTest`에 신호 이벤트 목록을 넣고 안내 결정을, `FatigueSessionTest`로 006에 보낸 `GuidanceRequest`·`MetronomeRequests.requestOn` 호출을 확인한다. 006은 `FakeVoiceGuidance`(재생 지연을 정해 `Spoken(at)`·`Skipped`를 돌려줌)와 `FakeMetronomeRequests`로 대신한다.

| 입력 | 기대 결과 | 대응 |
| --- | --- | --- |
| `CADENCE_DROP` 신호 열림 | `requestOn(FATIGUE, signalId)` 뒤 `fatigue.cadence` 요청(`source=FATIGUE`, `metronomeRequested=true`, `triggerSignalId`), fake 재생 지연 0~8초에서 `Spoken.at` − 신호 판정 시각 ≤ 10초 | US2-1, SC-002 |
| 케이던스 없이 `PACE_SLOWDOWN`만 | `fatigue.cadence` + 메트로놈 요청 | FR-018 |
| 메트로놈을 사용자가 끔(`SuggestedOnly`) | 같은 문구를 그대로 요청 | FR-018 |
| fake 재생 지연 12초 | `Skipped(EXPIRED)`, 발화로 세지 않고 신호가 열려 있으면 다음 tick 재평가 | SC-002 |
| 이동 600m에서 과강도 | 008은 `fatigue.overload` 요청, 006 fake가 `pace.first_km_overload`로 바꿔 같은 ticket에 `Spoken` | FR-025 |
| `experience=NEW`, 안내 뒤 신호 2분 지속 | `fatigue.walk` 1회 | US2-2, SC-006 |
| 60초 전 같은 안내 | 요청 없음, 90초 뒤 요청 | US2-3, SC-002 |
| 같은 종류 4번째 | 요청 없음, 신호 `spoken`은 이전 값 유지 | US2-4 |
| 피로·과강도 동시 | `fatigue.overload` 먼저, 다음 간격에 `fatigue.cadence` | US2-5 |
| 상한 초과 5분 | `fatigue.stop` 1회, 이후 없음 | US2-6, US3-5 |
| 모든 US1·US3 fixture를 세션으로 재생 | 신호마다 `Spoken.at` − 판정 시각 ≤ 10초, 같은 `phraseKey`의 `Spoken.at` 간격 ≥ 90초 | SC-002 |

## US3 심박

| 시나리오 | fixture | 기대 결과 | 대응 |
| --- | --- | --- | --- |
| birthYear 1986(2026년 40세 → 상한 162), 165bpm 2분 30초 | 001 `HIGH_HEART_RATE` | `OVERLOAD` 1개, `fatigue.overload` 발화 | US3-1 |
| 앞·뒤 페이스 차 3%, 뒤 심박 +6% | `HR_DRIFT` | `DRIFT` 1개, `decouplingPct` 저장 | US3-2 |
| 20분부터 40초 심박 끊김 | `HR_GAP_40S` | 끊긴 동안 심박 판정 없음, 복귀 후 다시 판정 | US3-3 |
| birthYear 없음 | `NO_BIRTH_YEAR` | `hrLimitBpm=171`, `hrLimitSource=DEFAULT` | US3-4 |
| 끊긴 구간을 013이 나중에 채움 | `HR_BACKFILL` | 달리는 중 신호는 그대로, `overloadTotalMs`·`decouplingPct`만 갱신 | Edge |
| "워치만" 기록 | 001 `WATCH_ONLY` | `FatigueFinalizer.finish`가 재생으로 신호 생성, `voiceLogs` 빈 목록, `liveEvaluated=false` | Edge |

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

자료가 없으면 `SKIPPED`로 보고하며 SC-001 통과로 세지 않는다. 입력 형식은 `android/core/fixtures/src/test/resources/fatigue/labeled/README.md`를 따른다.

기대: 재현율 ≥ 80%, 거짓 신호율 ≤ 10%. 미달이면 테스트는 실패로 표시하고 결과 표(기록별 신호 유무)를 리포트로 남긴다. 기준 값을 바꾸면 `fatigue-rules.json` 버전을 올린다.


## Phase 7 문구·성능·실제 연동

```bash
./gradlew :core:domain:test --tests "*FatiguePhraseRuleTest" --tests "*FatigueEnginePerformanceTest"
./gradlew :app:testFakeDebugUnitTest --tests "com.learnrun.app.fatigue.*"
```

- 문구 검사: 음성 5개·섹션 11개를 실제 `coach-rules.json`으로 검사하고 전체 registry 등록도 확인한다.
- 성능: 일반 달리기·긴 FAST 구간 각각 2시간, 5초 프레임 1,440개를 재생한다. 준비 실행 뒤 `step` 평균 ≤ 1ms,
  `MinutePaceSeries` 호출 포함, 최근 10분의 경계 창을 포함해 레인당 최대 11개인지 검사한다.
  결과는 `core/domain/build/reports/fatigue/performance.csv`에 쓴다. JVM 측정이며 기기 배터리 실측은 아니다.
- 실제 연동 테스트는 `app/src/test/kotlin/com/learnrun/app/fatigue/`에 둔다.
  feature 모듈끼리 의존할 수 없어 006·007·008·009 구현을 모두 참조하는 app에서 연결한다.
  엔진·runner·읽기 창구·음성 큐·메트로놈 제어·인터벌 정책·결과 종료 처리는 실제 구현이며,
  센서 입력·소리 출력·저장소는 fixture다. 실제 Room 종료 저장은 `:core:data:testFakeDebugUnitTest --tests "*RunRepositoryImplTest"`로 따로 확인한다.
- 기대: 피로·과강도 신호가 종료 후에도 남고 음성 로그의 `triggerSignalId`와 일치한다.
  음성 순서는 인터벌 전환 → 피로 → 페이스다. 007은 열림·닫힘 이벤트를 같은 id당 한 번 조정에 반영한다.
  009는 DEM GAP 저장 → 008 마감 → 결과 저장 → 단계 판정 순서를 지키고, 저장 신호가 있으면 기록 도전 추천을 억제한다.
