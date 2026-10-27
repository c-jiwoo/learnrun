# 008 기술 결정

기준일: 2026-10-19. 공통 스택·저장·동기화는 001 [research.md](../001-foundation/research.md)를 따르고 여기서는 008 판정·코칭에 필요한 결정만 적는다. 초안 값은 모두 `shared/rules/fatigue-rules.json` 1.0.0에 넣고, 팀 확정 전 임시 값이다.

## 1. 판정 위치와 실행 방식

- **Decision**: 휴대폰 `core/domain/fatigue`의 `FatigueEngine`이 판정한다. `feature/fatigue`의 `FatigueSession`이 006 `RunSessionReader.samples`(1Hz)와 `events`·`snapshot`을 구독하고, `LiveFrameAssembler`가 샘플 5개를 5초 `LiveRunFrame` 하나로 묶어 `step(frame)`에 넣는다. 006은 008용 프레임을 따로 만들지 않는다. 엔진은 입력 프레임만으로 상태를 바꾸는 결정적 상태 기계이고, 저장된 기록을 같은 모양의 5초 프레임으로 바꿔 넣으면(`replay`, `RecordFrameSource`) 달리는 중과 같은 신호가 나온다.
- **Rationale**: 10초 안 안내(SC-002)와 오프라인 동작에는 기기 판정이 필요하다. 같은 엔진으로 재생하면 006 없이 샘플로 검증할 수 있고(US1 Independent Test), "워치만" 기록도 휴대폰으로 넘어온 뒤 같은 규칙으로 판정한다(013 FR-026). 5초 주기는 10초 예산 안에서 판정 지연 최대 5초 + 006 재생 대기를 감당한다. 006 계약(1Hz 샘플)을 바꾸지 않고 008 안에서 묶으면 006·008이 각자 주기를 바꿀 수 있다.
- **Alternatives considered**: 서버 판정은 달리는 중 쓸 수 없다. watch 판정은 "휴대폰+워치"에서 휴대폰 데이터(GPS·체크인)를 다시 모아야 하고 "워치만"은 안내를 하지 않으므로 이점이 없다. 매초 평가는 1분 창 기준에서 정확도 이득 없이 호출만 늘어난다.

## 2. 1분 창과 제외 구간

- **Decision**: 1분 창 페이스는 009 `MinutePaceSeries`(`core/domain/report`)를 그대로 쓴다. 이동 시간 축 1분 창이고, 자동·수동 일시정지와 001 `Tracking.segments`의 `STOPPED_EXCLUDED`(006이 감지해 기록한 멈춤)는 창에서 빼고 시계를 멈추며, `SIGNAL_LOST`·`APP_GAP`에서는 창을 끊는다. 달리는 중에는 최근 10분 프레임을 이 함수에 넣고, GAP 거리는 006 `RunSample.liveGap`의 GAP 페이스를 초당 거리로 바꿔 넘긴다. 저장 기록 재생은 001 기록의 기기 고도로 006 `GapCalculator`를 불러 같은 GAP 거리를 만든다. 008은 이 창 경계에 케이던스(같은 출처 `PHONE`/`WATCH`만)·심박 평균을 붙이는 `MinuteMetricWindows`만 둔다. 시작 후 처음 3분(이동 시간)은 판정하지 않는다.
- **Rationale**: 일시정지 직후 케이던스 0·페이스 급변(US1-3)이 창에 들어가지 않는다. 이동 시간 축이면 신호 대기로 멈춘 시간이 "지속 시간"을 늘리지 않는다. 009 범위 안 시간 비율과 같은 창을 써야 리포트 숫자와 피로 판정이 어긋나지 않는다. 멈춤 구간은 006이 기록하므로 008·009는 읽기만 한다.
- **Alternatives considered**: 008 전용 `MinuteWindows`는 009와 같은 계산을 두 벌 유지하게 된다. 경과 시간 축은 멈춘 시간이 지속 시간에 섞인다. 1km 구간 페이스만 쓰면 2분 지속 판정에 해상도가 모자란다. 008 판정에는 DEM GAP을 쓰지 않는다. 달리는 중에는 DEM이 없고, 끝난 뒤 DEM으로 다시 판정하면 달리는 중 안내와 기록이 어긋난다.

## 3. 초반 기준

- **Decision**: 이동 시간 3:00~8:00의 1분 창 5개로 평균 케이던스·평균 GAP 페이스·GAP 페이스 변동 폭(최고 − 최저)을 잡는다. 기준이 다 잡히기 전(8분 전)에는 신호를 만들지 않는다. 신호 끊김·앱 공백·위치를 잃은 창이 빠져 페이스가 있는 창이 `baselineMinWindows`(초안 3개)보다 적으면, 8분 뒤에 오는 창을 차례로 더해 3개가 찼을 때 기준을 잡는다. 그 전까지는 기준이 없어 신호를 만들지 않는다. 판정 가능 최소 길이는 이동 시간 10분이며, 끝난 뒤 10분 미만이면 `TOO_SHORT`로 미판정을 남긴다.
- **Rationale**: FR-003·FR-004 그대로다. 기준이 없는 상태에서 비교하면 거짓 신호가 생긴다. 창 1~2개로 잡은 기준은 그 1~2분 값에 고정되고 변동 폭이 0에 가까워, 이후 판정이 신호를 놓치거나 거짓 신호를 낸다.
- **Alternatives considered**: 개인별 과거 기록 기준(AF-08)은 범위 밖이다. 창이 모자라면 그 달리기를 판정하지 않는 방식은 터널 한 번으로 기록 전체가 빠져 택하지 않았다.

## 4. 지속·급변 처리와 신호 종료

- **Decision**: `PersistenceGate`가 조건별로 "참이 이어진 이동 시간"을 센다. 30초 이하로 거짓이 끼었다가 다시 참이면 이어진 것으로 보고, 30초 이하로만 참이었던 구간은 버린다. 지속 시간(기본 2분, 민감 1분, GAP 없음 ×2)을 채우면 신호를 열고 `startedAt`은 참이 시작된 시각이다. 조건이 60초(spec FR-010 초안 값) 이상 거짓이면 신호를 닫고 `endedAt`을 거짓이 시작된 시각으로 쓴다.
- **Decision(2026-10-22 추가)**: 조건은 1분 창이 끝날 때마다 그 창 단위로 본다. 창이 참이면 창 시작~끝 동안 참으로 보고, `startedAt`·`endedAt`은 창 시작 시각이다. 30초(`spikeIgnoreMs`) 이하 급변은 1분 창을 만들기 전에 5초 프레임 페이스를 앞뒤 30초 중앙값으로 바꿔 지운다. 중앙값은 30초 넘게 이어진 변화(추세)는 그대로 둔다. 같은 종류 신호가 열려 있는 동안 다른 원인이 참이 되면 새 신호를 만들지 않고 그 신호에 원인을 더하며, 원인이 모두 풀렸을 때 닫는다. 한 창에서는 열기를 닫기보다 먼저 처리해 막 닫히는 신호에 이어 붙인다(피로 한 번에 신호 하나, US1-6).
- **Rationale**: FR-007의 30초 급변 무시와 US1-5 GPS 튐을 같은 규칙으로 처리한다. `startedAt`을 참 시작 시각으로 두어야 "15분부터"가 US1-1과 맞는다.
- **Alternatives considered**: 중앙값 필터만 쓰면 지속 시간과 급변 기준이 섞여 초안 값 조정이 어렵다. 다만 판정이 1분 창 단위라 지속 판정만으로는 10초 GPS 튐이 창 평균에 섞여 걸러지지 않아(US1-5) 창을 만들기 전 중앙값 필터를 함께 쓴다.

## 5. 민감 기준과 GAP 없음

- **Decision**: 출발 시 `FatigueContextLoader.load(runId)`가 001 기록에서 `FatigueContext`(이번 체크인, 직전 종료 기록의 체감 강도, 직전 스테이지 달리기 통과, `experience`, `birthYear`)를 읽어 한 번 고정한다. 체크인 통증 있음 또는 피로도 4~5, 직전 종료 기록의 체감 강도 4~5, 직전 스테이지 달리기(`MAINTENANCE`·`CHALLENGE`)의 `passed == false` 중 하나면 `sensitive=true`로 지속 시간을 절반으로 줄인다. GAP 값이 없는 창(고도 없음)이 있으면 원 페이스로 판정하고 지속 시간을 2배로 늘린다. 둘이 겹치면 1분 × 2 = 2분이다.
- **Rationale**: FR-008, Edge Cases의 GAP 없음 규칙. 달리는 중 입력이 바뀌지 않아야 재생 결과가 같다.
- **Alternatives considered**: 달리는 중 체감 강도를 다시 묻는 방식은 범위 밖이다. 직전 기록의 체감이 비어 있으면 민감 조건에서 뺀다(없는 값을 4~5로 보지 않는다).

## 6. 휴대폰 피로 조건

- **Decision**:
  - 케이던스 하락·페이스 저하: 최근 1분 평균 케이던스 ≤ 기준 × 0.95 **그리고** 최근 1분 GAP 페이스 ≥ 기준 × 1.10. 원인 `CADENCE_DROP`, `PACE_SLOWDOWN`.
  - 케이던스 없음(FR-009): 60초 이상 케이던스 샘플이 없거나 권한 거절이면 케이던스 조건을 빼고 `PACE_SLOWDOWN` 단독 조건으로 판정한다. 원인에 `CADENCE_DROP`을 넣지 않는다.
  - 페이스 흔들림: 최근 3분(1분 창 3개) GAP 페이스 변동 폭 ≥ 초반 기준 변동 폭 × 2. 원인 `PACE_UNSTABLE`. 기준 변동 폭이 5초/km보다 작으면 5초/km로 바닥을 둔다(초안). 창 사이 두 번의 변화가 모두 바닥값(5초/km)보다 크고 방향이 반대일 때만 흔들림으로 본다. 한 방향으로만 바뀐 3분은 페이스 저하이지 흔들림이 아니다(2026-10-22).
- **Rationale**: FR-005·FR-006·FR-009. 기준 변동 폭이 거의 0이면 2배 조건이 아주 작은 흔들림에도 걸려 거짓 신호가 생긴다. 최고 − 최저만 보면 15분부터 한 번 느려진 달리기(US1-1)도 그 3분에 폭이 커져 흔들림으로 잡힌다.
- **Alternatives considered**: 변동계수·표준편차는 spec Assumptions에서 AF-08과 함께 미뤘다.

## 7. 심박 판정

- **Decision**:
  - 상한 = `round((220 − 나이) × 0.9)`, 나이 = 출발 연도 − `UserProfile.birthYear`. 생년이 없으면 171bpm.
  - `trusted=true`이고 `WATCH_LIVE` 출처인 샘플만 달리는 중 판정에 쓴다. 1분 창에 샘플이 3개 미만이면 그 창은 심박 판정에서 뺀다. 마지막 샘플 뒤 30초가 지나면 심박 없음으로 보고 휴대폰 규칙만 쓴다.
  - 과강도: 1분 평균 심박 > 상한이 2분 이상(지속 규칙은 4절). 페이스가 목표 범위 안이어도 만든다. 원인 `HR_OVER_LIMIT`.
  - 멈춤 안내 조건: 상한 초과가 5분 이상 이어지거나 "불규칙"(1분 안에 5초 간격 샘플 사이 30bpm 이상 급변이 3회 이상, 또는 `trusted=false`가 1분 중 절반 이상, 초안).
  - 끝난 뒤 계산(FR-014·FR-015·FR-017): `FatigueFinalizer.finish`가 이동 시간 기준 앞·뒤 절반의 평균 심박 ÷ 평균 GAP 속도(m/s)로 비율을 구하고 디커플링 = (뒤 − 앞) ÷ 앞 × 100(%). 앞·뒤 GAP 페이스 차이 ≤ 5%이고 뒤 평균 심박이 앞보다 5% 이상 높으면 `DRIFT` 신호를 만든다. 이 계산과 과강도 누적 시간에는 013이 나중에 채운 `WATCH_RETRY`·`HEALTH_CONNECT` 샘플도 쓴다.
- **Rationale**: FR-012~FR-017, Edge Cases. FR-014는 "심박 ÷ 속도"다. 페이스(초/km)로 나누면 느려질수록 값이 줄어 뜻이 반대가 된다. 디커플링 표준 계산(Pa:HR)과도 같다. 앞·뒤 절반 GAP 속도는 판정과 같은 기기 GAP을 쓴다.
- **Alternatives considered**: 심박 구간 학습·HRV 기반 판정은 범위 밖이다. "불규칙"은 의료 판단이 아니라 안전 문구를 내는 트리거일 뿐이며, 화면·음성에 불규칙이라는 말을 쓰지 않는다. 기준은 **확인 필요(후속: 013 기기 샘플 간격 실측)**, 임시 기본값은 위 값이다.

## 8. 인터벌 달리기

- **Decision**: 달리는 중에는 007 `IntervalSegmentsReader.current`를 구독해 구간 종류·시작 시각을 받고, 저장 기록 재생에서는 001 `intervals`의 `kind`·`startedAt`·`endedAt`을 쓴다. 006은 구간 경계를 전달하지 않는다. `FAST`끼리, `RECOVERY`끼리만 비교한다. 종류별 초반 기준은 시작 후 3분 이후 처음 나온 같은 종류 구간들의 첫 2분(초안)으로 잡는다. 구간 전환 앞뒤 15초(초안)는 창에서 뺀다. `WARMUP`·`COOLDOWN`은 판정하지 않는다. 지속 판정과 최근 창은 구간 하나 안에서만 보고, 같은 종류 구간이 다시 와도 앞 구간과 이어 붙이지 않는다. 다음 구간이 시작되면 앞 구간의 열린 신호를 그 구간 마지막 판정 창 끝 시각으로 닫는다(2026-10-22). 그래서 판정 창이 1~2개뿐인 짧은 반복 구간에서는 피로 신호가 나오지 않는다.
- **Rationale**: FR-011. 의도한 페이스 변화를 피로로 보지 않는다. 전환 직후 가감속은 급변이다.
- **Alternatives considered**: 목표 페이스 대비 비교는 007의 조정으로 목표가 바뀌어 기준이 흔들린다.

## 9. 코칭 정책

- **Decision**: `CoachingPolicy`는 신호 갱신을 받아 안내 결정(`CoachingDecision`)을 하나씩 내고, `FatigueSession`이 006 `VoiceGuidance.request`(`source=FATIGUE`)로 보낸다([contracts/live-coaching.md](contracts/live-coaching.md)).
  - 우선순위: 멈춤 > 과강도 > 피로 > 걷기 권유. 같은 tick에 여럿이면 가장 높은 하나만 내고 나머지는 다음 간격에 다시 평가한다(문장 이어 붙이기 없음).
  - 같은 `phraseKey`는 90초 간격, 한 달리기 3회까지. 4회째부터는 신호만 기록하고 `spoken=false`로 둔다. 멈춤은 한 번만.
  - 피로 문구: 원인에 `CADENCE_DROP` 또는 `PACE_SLOWDOWN`이 있으면(케이던스 없이 `PACE_SLOWDOWN`만 있는 경우 포함, FR-018) `fatigue.cadence`("발걸음이 느려졌어요, 박자에 맞춰요") + 006 `MetronomeRequests.requestOn(FATIGUE, signalId)`, `PACE_UNSTABLE`뿐이면 `fatigue.unstable`("호흡을 고르고 가요")이고 메트로놈 요청 없음.
  - 걷기 권유: `UserProfile.experience == NEW`이고 첫 피로 안내 뒤 신호가 2분 이상 열려 있으면 `fatigue.walk`("1분 걸어도 괜찮아요").
  - 처음 1km 안 과강도도 008은 평소처럼 `fatigue.overload`를 요청한다. 거리 1km 전이면 006이 "처음부터 너무 빨라요, 늦춰요"(`pace.first_km_overload`)로 바꿔 말한다(006 FR-019, FR-025).
  - 요청의 `expiresAfterMs`는 신호 판정 시각 + 10초까지 남은 시간이다. 006 `VoiceGuidance.results`가 `Spoken(at)`을 돌려주면 그 `at`으로 90초 간격·3회 상한을 세고, `VoiceLog`는 006이 남긴다. `Skipped`는 발화로 세지 않는다. 이어폰 없음·음악에 묻힘도 006이 재생했으면 `Spoken`이다.
- **Rationale**: FR-018~FR-025. 우선순위는 FR-022 순서 앞에 FR-023 안전 문구를 둔다. 006·007과 겹칠 때 재생 순서(전환 → 008 → 페이스)는 006 큐가 정한다. 처음 1km 판단을 006에 두면 008이 거리 상태를 따로 들고 있지 않아도 된다.
- **Alternatives considered**: 008이 TTS를 직접 호출하면 006의 음악 낮추기·메트로놈 낮추기와 겹친다. 008 전용 출력 port(`CoachOutputPort`)는 006 `VoiceGuidance`와 같은 일을 두 번 정의한다.

2026-10-22 US2 리뷰 보완: `EXPIRED`는 다음 tick 재평가를 유지한다. 통화·오디오 포커스 거절·TTS 사용 불가·STALE은 신호·문구별 최소 90초 재시도 간격을 둔다. 요청 결과가 만료 시간 + 1초에도 오지 않으면 in-flight 상태를 풀고, 늦은 결과는 무시한다. 초기화·복원은 취소 가능한 별도 job과 세대 번호로 보호한다. 신호 feed는 버퍼가 차면 발행을 기다리며, 종료 시 snapshot을 정리한다. 상세 계약은 `contracts/live-coaching.md`를 따른다.

## 10. 판정 기준 세트와 버전

- **Decision**: `shared/rules/fatigue-rules.json`(`version: "fatigue-1.0.0"`)을 원본으로 빌드 때 `FatigueRuleSet` Kotlin 객체를 만든다. 신호·발화·판정 요약에 버전을 쓴다. 원격 설정은 쓰지 않는다. 값이 바뀌면 minor 버전을 올리고 지난 기록은 다시 판정하지 않는다.
- **Rationale**: 001 `coach-rules.json`과 같은 방식이다. 재생 테스트가 빌드에 고정된 값으로 결정적이어야 한다.
- **Alternatives considered**: Firebase Remote Config 같은 원격 값은 같은 기록을 기기마다 다르게 판정할 수 있다. 사용자별 기준(AF-08)은 범위 밖이다.

## 11. 판정 요약 저장

- **Decision**: 기록 단위 결과(`evaluated`, `notEvaluatedReason`, `ruleVersion`, `sensitive`, `hrLimitBpm`, 디커플링·과강도 누적)를 `FatigueEvaluation`으로 001 계약 1.1.0 `Tracking.fatigueEvaluation`에 저장한다. 쓰는 곳은 `FatigueFinalizer.finish(runId)` 하나이고, 009 `FinalizeRunResultUseCase`가 DEM GAP 확정 뒤 한 번 부른다. `FatigueSession.finish()`는 세션 정리만 한다.
- **Rationale**: FR-004의 "판정하지 않은 이유", FR-014 디커플링 저장, Key Entities의 "판정 기준 세트 버전"을 신호가 0개인 기록에도 남겨야 한다. 종료 처리 순서를 009 한 곳이 정해야 009 판정이 확정된 `FatigueEvaluation`을 입력으로 받는다.
- **Alternatives considered**: `DRIFT` 신호 `evidence`에만 디커플링을 넣으면 드리프트가 아닌 기록의 디커플링 값(FR-028)을 잃는다. 008 전용 Room 표는 001 tracking 영역과 따로 동기화해야 한다. `FatigueSession.finish()`에서 저장하면 "워치만" 기록과 프로세스 재시작 뒤 종료에서 저장 경로가 둘로 갈린다.

## 12. 초안 값 표

| 키 | 값 | 출처 |
| --- | --- | --- |
| `warmupExcludeMs` | 180000 | spec |
| `baselineWindowMs` | 300000 | spec |
| `baselineMinWindows` | 3 | plan 초안(2026-10-22) |
| `minEvaluableMovingMs` | 600000 | spec |
| `cadenceDropRatio` / `paceSlowdownRatio` | 0.05 / 0.10 | spec |
| `instabilityRangeMultiplier`, `instabilityWindowMs` | 2.0, 180000 | spec |
| `instabilityBaselineFloorSecPerKm` | 5 | plan 초안 |
| `persistMs` / `sensitivePersistMs` / `noGapPersistMultiplier` | 120000 / 60000 / 2 | spec |
| `spikeIgnoreMs` | 30000 | spec |
| `signalCloseMs` | 60000 | spec |
| `evaluationTickMs` | 5000 | plan 초안 |
| `cadenceMissingMs` | 60000 | plan 초안 |
| `hrLimitFactor`, `hrLimitDefaultBpm` | 0.9, 171 | spec |
| `overloadPersistMs`, `stopAdviceOverloadMs` | 120000, 300000 | spec |
| `hrGapMs`, `hrMinSamplesPerMinute` | 30000, 3 | spec / plan 초안 |
| `hrIrregularJumpBpm`, `hrIrregularJumpCount`, `hrUntrustedShare` | 30, 3, 0.5 | plan 초안 |
| `driftSimilarPaceRatio`, `driftHrRiseRatio` | 0.05, 0.05 | spec |
| `speechDeadlineMs`, `samePhraseIntervalMs`, `samePhraseMaxCount` | 10000, 90000, 3 | spec |
| `walkAdviceAfterMs`, `walkAdviceDurationMs` | 120000, 60000 | spec |
| `intervalBaselineMs`, `intervalTransitionExcludeMs` | 120000, 15000 | plan 초안 |
| `frameMs` | 5000 | plan 초안(1Hz 샘플 5개를 묶는 단위) |

## 13. spec·계약과 맞춘 결과 (2026-10-19 분석 반영)

1. 멈춘 구간: spec Edge Cases·FR-002를 "006이 기록한 멈춤(판정 제외) 구간"으로 고쳤다. 001 1.1.0 `Tracking.segments`의 `STOPPED_EXCLUDED`를 읽고 `Pause.kind`에 새 값을 요청하지 않는다.
2. `PACE_SLOWDOWN`만 있는 신호의 문구: FR-018에 넣었다(`fatigue.cadence` + 메트로놈 요청).
3. FR-014를 "심박 ÷ 속도"로 고쳤다.
4. 기록 단위 판정 요약: 001 1.1.0 `Tracking.fatigueEvaluation`(11절).
5. 신호 종료 기준 60초(초안): FR-010과 Assumptions에 넣었다.
6. 처음 1km 과강도: 008은 `fatigue.overload`를 요청하고 006이 바꿔 말한다(FR-025, 9절).
7. 006·007 연결: 008이 006 `RunSessionReader`·`VoiceGuidance`·`MetronomeRequests`와 007 `IntervalSegmentsReader`에 맞춘다([contracts/live-coaching.md](contracts/live-coaching.md) 2.0.0).
