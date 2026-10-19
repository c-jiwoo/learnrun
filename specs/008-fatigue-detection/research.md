# 008 기술 결정

기준일: 2026-10-19. 공통 스택·저장·동기화는 001 [research.md](../001-foundation/research.md)를 따르고 여기서는 008 판정·코칭에 필요한 결정만 적는다. 초안 값은 모두 `shared/rules/fatigue-rules.json` 1.0.0에 넣고, 팀 확정 전 임시 값이다.

## 1. 판정 위치와 실행 방식

- **Decision**: 휴대폰 `core/domain/fatigue`의 `FatigueEngine`이 판정한다. 006 foreground service 안의 `FatigueSession`이 5초마다 `step(LiveRunFrame)`을 호출한다. 엔진은 입력 프레임만으로 상태를 바꾸는 결정적 상태 기계이고, 저장된 기록을 시간순 프레임으로 바꿔 넣으면(`replay`) 달리는 중과 같은 신호가 나온다.
- **Rationale**: 10초 안 안내(SC-002)와 오프라인 동작에는 기기 판정이 필요하다. 같은 엔진으로 재생하면 006 없이 샘플로 검증할 수 있고(US1 Independent Test), "워치만" 기록도 휴대폰으로 넘어온 뒤 같은 규칙으로 판정한다(013 FR-026). 5초 주기는 10초 예산 안에서 판정 지연 최대 5초 + 006 재생 대기를 감당한다.
- **Alternatives considered**: 서버 판정은 달리는 중 쓸 수 없다. watch 판정은 "휴대폰+워치"에서 휴대폰 데이터(GPS·체크인)를 다시 모아야 하고 "워치만"은 안내를 하지 않으므로 이점이 없다. 매초 평가는 1분 창 기준에서 정확도 이득 없이 호출만 늘어난다.

## 2. 1분 창과 제외 구간

- **Decision**: 이동 시간 축으로 1분 창을 만든다. 자동 일시정지, 수동 일시정지, 006 FR-031의 "멈춤(판정 제외)" 구간은 창에서 빼고 시계를 멈춘다. 시작 후 처음 3분(이동 시간)은 판정하지 않는다. 페이스는 GAP 1분 페이스(창 안 GAP 거리 ÷ 이동 시간)를 쓰고, 케이던스는 창 안 샘플 평균이다. 케이던스는 같은 출처(`PHONE`/`WATCH`) 샘플만 쓴다.
- **Rationale**: 일시정지 직후 케이던스 0·페이스 급변(US1-3)이 창에 들어가지 않는다. 이동 시간 축이면 신호 대기로 멈춘 시간이 "지속 시간"을 늘리지 않는다.
- **Alternatives considered**: 경과 시간 축은 멈춘 시간이 지속 시간에 섞인다. 1km 구간 페이스만 쓰면 2분 지속 판정에 해상도가 모자란다.

## 3. 초반 기준

- **Decision**: 이동 시간 3:00~8:00의 1분 창 5개로 평균 케이던스·평균 GAP 페이스·GAP 페이스 변동 폭(최고 − 최저)을 잡는다. 기준이 다 잡히기 전(8분 전)에는 신호를 만들지 않는다. 판정 가능 최소 길이는 이동 시간 10분이며, 끝난 뒤 10분 미만이면 `TOO_SHORT`로 미판정을 남긴다.
- **Rationale**: FR-003·FR-004 그대로다. 기준이 없는 상태에서 비교하면 거짓 신호가 생긴다.
- **Alternatives considered**: 개인별 과거 기록 기준(AF-08)은 범위 밖이다.

## 4. 지속·급변 처리와 신호 종료

- **Decision**: `PersistenceGate`가 조건별로 "참이 이어진 이동 시간"을 센다. 30초 이하로 거짓이 끼었다가 다시 참이면 이어진 것으로 보고, 30초 이하로만 참이었던 구간은 버린다. 지속 시간(기본 2분, 민감 1분, GAP 없음 ×2)을 채우면 신호를 열고 `startedAt`은 참이 시작된 시각이다. 조건이 60초(초안) 이상 거짓이면 신호를 닫고 `endedAt`을 거짓이 시작된 시각으로 쓴다.
- **Rationale**: FR-007의 30초 급변 무시와 US1-5 GPS 튐을 같은 규칙으로 처리한다. `startedAt`을 참 시작 시각으로 두어야 "15분부터"가 US1-1과 맞는다.
- **Alternatives considered**: 중앙값 필터만 쓰면 지속 시간과 급변 기준이 섞여 초안 값 조정이 어렵다. 신호 종료 기준은 spec에 없어 60초를 초안으로 둔다.

## 5. 민감 기준과 GAP 없음

- **Decision**: 출발 시 `FatigueContext`를 한 번 고정한다. 체크인 통증 있음 또는 피로도 4~5, 직전 종료 기록의 체감 강도 4~5, 직전 스테이지 달리기(`MAINTENANCE`·`CHALLENGE`)의 `passed == false` 중 하나면 `sensitive=true`로 지속 시간을 절반으로 줄인다. GAP 값이 없는 창(고도 없음)이 있으면 원 페이스로 판정하고 지속 시간을 2배로 늘린다. 둘이 겹치면 1분 × 2 = 2분이다.
- **Rationale**: FR-008, Edge Cases의 GAP 없음 규칙. 달리는 중 입력이 바뀌지 않아야 재생 결과가 같다.
- **Alternatives considered**: 달리는 중 체감 강도를 다시 묻는 방식은 범위 밖이다. 직전 기록의 체감이 비어 있으면 민감 조건에서 뺀다(없는 값을 4~5로 보지 않는다).

## 6. 휴대폰 피로 조건

- **Decision**: 
  - 케이던스 하락·페이스 저하: 최근 1분 평균 케이던스 ≤ 기준 × 0.95 **그리고** 최근 1분 GAP 페이스 ≥ 기준 × 1.10. 원인 `CADENCE_DROP`, `PACE_SLOWDOWN`.
  - 케이던스 없음(FR-009): 60초 이상 케이던스 샘플이 없거나 권한 거절이면 케이던스 조건을 빼고 `PACE_SLOWDOWN` 단독 조건으로 판정한다. 원인에 `CADENCE_DROP`을 넣지 않는다.
  - 페이스 흔들림: 최근 3분(1분 창 3개) GAP 페이스 변동 폭 ≥ 초반 기준 변동 폭 × 2. 원인 `PACE_UNSTABLE`. 기준 변동 폭이 5초/km보다 작으면 5초/km로 바닥을 둔다(초안).
- **Rationale**: FR-005·FR-006·FR-009. 기준 변동 폭이 거의 0이면 2배 조건이 아주 작은 흔들림에도 걸려 거짓 신호가 생긴다.
- **Alternatives considered**: 변동계수·표준편차는 spec Assumptions에서 AF-08과 함께 미뤘다.

## 7. 심박 판정

- **Decision**: 
  - 상한 = `round((220 − 나이) × 0.9)`, 나이 = 출발 연도 − `UserProfile.birthYear`. 생년이 없으면 171bpm.
  - `trusted=true`이고 `WATCH_LIVE` 출처인 샘플만 달리는 중 판정에 쓴다. 1분 창에 샘플이 3개 미만이면 그 창은 심박 판정에서 뺀다. 마지막 샘플 뒤 30초가 지나면 심박 없음으로 보고 휴대폰 규칙만 쓴다.
  - 과강도: 1분 평균 심박 > 상한이 2분 이상(지속 규칙은 4절). 페이스가 목표 범위 안이어도 만든다. 원인 `HR_OVER_LIMIT`.
  - 멈춤 안내 조건: 상한 초과가 5분 이상 이어지거나 "불규칙"(1분 안에 5초 간격 샘플 사이 30bpm 이상 급변이 3회 이상, 또는 `trusted=false`가 1분 중 절반 이상, 초안).
  - 끝난 뒤 계산(FR-014·FR-015·FR-017): 이동 시간 기준 앞·뒤 절반의 평균 심박 ÷ 평균 GAP 속도(m/s)로 비율을 구하고 디커플링 = (뒤 − 앞) ÷ 앞 × 100(%). 앞·뒤 GAP 페이스 차이 ≤ 5%이고 뒤 평균 심박이 앞보다 5% 이상 높으면 `DRIFT` 신호를 만든다. 이 계산과 과강도 누적 시간에는 013이 나중에 채운 `WATCH_RETRY`·`HEALTH_CONNECT` 샘플도 쓴다.
- **Rationale**: FR-012~FR-017, Edge Cases. spec의 "심박 ÷ 페이스"는 페이스가 초/km라 느려질수록 값이 줄어드므로, 같은 뜻이 되도록 속도로 나눈다. 디커플링 표준 계산(Pa:HR)과도 같다.
- **Alternatives considered**: 심박 구간 학습·HRV 기반 판정은 범위 밖이다. "불규칙"은 의료 판단이 아니라 안전 문구를 내는 트리거일 뿐이며, 화면·음성에 불규칙이라는 말을 쓰지 않는다. 기준은 **확인 필요(후속: 013 기기 샘플 간격 실측)**, 임시 기본값은 위 값이다.

## 8. 인터벌 달리기

- **Decision**: 007이 넘긴 구간 경계(`Interval.kind`, 시작·끝)를 받아 `FAST`끼리, `RECOVERY`끼리만 비교한다. 종류별 초반 기준은 시작 후 3분 이후 처음 나온 같은 종류 구간들의 첫 2분(초안)으로 잡는다. 구간 전환 앞뒤 15초(초안)는 창에서 뺀다. `WARMUP`·`COOLDOWN`은 판정하지 않는다.
- **Rationale**: FR-011. 의도한 페이스 변화를 피로로 보지 않는다. 전환 직후 가감속은 급변이다.
- **Alternatives considered**: 목표 페이스 대비 비교는 007의 조정으로 목표가 바뀌어 기준이 흔들린다.

## 9. 코칭 정책

- **Decision**: `CoachingPolicy`는 신호 갱신을 받아 `CoachingRequest`를 하나씩 낸다.
  - 우선순위: 멈춤 > 과강도 > 피로 > 걷기 권유. 같은 tick에 여럿이면 가장 높은 하나만 내고 나머지는 다음 간격에 다시 평가한다(문장 이어 붙이기 없음).
  - 같은 `phraseKey`는 90초 간격, 한 달리기 3회까지. 4회째부터는 신호만 기록하고 `spoken=false`로 둔다. 멈춤은 한 번만.
  - 피로 문구: 원인에 `CADENCE_DROP` 또는 `PACE_SLOWDOWN`이 있으면 `fatigue.cadence`("발걸음이 느려졌어요, 박자에 맞춰요") + 메트로놈 켜기 요청, `PACE_UNSTABLE`뿐이면 `fatigue.unstable`("호흡을 고르고 가요")이고 메트로놈 요청 없음.
  - 걷기 권유: `UserProfile.experience == NEW`이고 첫 피로 안내 뒤 신호가 2분 이상 열려 있으면 `fatigue.walk`("1분 걸어도 괜찮아요").
  - 처음 1km 안 과강도는 008이 직접 말하지 않고 `firstKmOverload=true`를 006에 넘긴다. 006 RN-04가 "처음부터 너무 빨라요, 늦춰요"로 바꿔 말한다(006 FR-019).
  - 요청에는 `deadlineAt = 신호 시각 + 10초`를 넣고, 006이 재생한 뒤 돌려준 `spokenAt`으로 `VoiceLog`를 쓴다. 이어폰 없음·음악에 묻힘도 재생 요청이 성공하면 발화로 남긴다.
- **Rationale**: FR-018~FR-025. 우선순위는 FR-022 순서 앞에 FR-023 안전 문구를 둔다. 006·007과 겹칠 때 재생 순서(전환 → 008 → 페이스)는 006 큐가 정한다.
- **Alternatives considered**: 008이 TTS를 직접 호출하면 006의 음악 낮추기·메트로놈 낮추기와 겹친다. 원인이 `PACE_SLOWDOWN`뿐일 때 쓸 문구는 spec에 없어 피로 기본 문구를 쓴다(13절).

## 10. 판정 기준 세트와 버전

- **Decision**: `shared/rules/fatigue-rules.json`(`version: "fatigue-1.0.0"`)을 원본으로 빌드 때 `FatigueRuleSet` Kotlin 객체를 만든다. 신호·발화·판정 요약에 버전을 쓴다. 원격 설정은 쓰지 않는다. 값이 바뀌면 minor 버전을 올리고 지난 기록은 다시 판정하지 않는다.
- **Rationale**: 001 `coach-rules.json`과 같은 방식이다. 재생 테스트가 빌드에 고정된 값으로 결정적이어야 한다.
- **Alternatives considered**: Firebase Remote Config 같은 원격 값은 같은 기록을 기기마다 다르게 판정할 수 있다. 사용자별 기준(AF-08)은 범위 밖이다.

## 11. 판정 요약 저장

- **Decision**: 기록 단위 결과(`evaluated`, `notEvaluatedReason`, `ruleVersion`, `sensitive`, `hrLimitBpm`, 디커플링·과강도 누적)를 `FatigueEvaluation`으로 저장한다. 001 1.0.0 `Tracking`에는 자리가 없으므로 001에 선택 필드 `tracking.fatigueEvaluation` 추가(minor 1.1.0)를 요청하고, 개정 전에는 Room `run_fatigue_evaluations`에만 저장한다. 같은 기록·같은 버전이면 결정적이므로 다른 기기에서는 개정 전까지 재생으로 다시 만든다.
- **Rationale**: FR-004의 "판정하지 않은 이유", FR-014 디커플링 저장, Key Entities의 "판정 기준 세트 버전"을 신호가 0개인 기록에도 남겨야 한다.
- **Alternatives considered**: `DRIFT` 신호 `evidence`에만 디커플링을 넣으면 드리프트가 아닌 기록의 디커플링 값(FR-028)을 잃는다.

## 12. 초안 값 표

| 키 | 값 | 출처 |
| --- | --- | --- |
| `warmupExcludeMs` | 180000 | spec |
| `baselineWindowMs` | 300000 | spec |
| `minEvaluableMovingMs` | 600000 | spec |
| `cadenceDropRatio` / `paceSlowdownRatio` | 0.05 / 0.10 | spec |
| `instabilityRangeMultiplier`, `instabilityWindowMs` | 2.0, 180000 | spec |
| `instabilityBaselineFloorSecPerKm` | 5 | plan 초안 |
| `persistMs` / `sensitivePersistMs` / `noGapPersistMultiplier` | 120000 / 60000 / 2 | spec |
| `spikeIgnoreMs` | 30000 | spec |
| `signalCloseMs` | 60000 | plan 초안 |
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
| `firstKmMeters` | 1000 | 006 RN-04 |

## 13. spec·계약과 맞출 점

spec은 고치지 않았다. 아래는 구현 전 해당 spec·plan 담당과 맞출 항목이며 괄호 안이 임시 동작이다.

1. 008 Edge Cases와 009 Edge Cases는 자동 일시정지가 꺼진 경우의 멈춘 구간을 "서버가 찾은" 구간이라 하지만, 006 FR-031은 기기가 "멈춤(판정 제외)"로 기록한다고 한다. 달리는 중 판정에는 기기 값이 필요하다(006이 기록한 구간 사용).
2. 001 `Pause.kind`는 `AUTO`·`MANUAL`뿐이라 006 FR-031의 "멈춤(판정 제외)"을 담을 값이 없다(001에 `STOP_DETECTED` 추가 요청, 개정 전에는 `AUTO`로 저장).
3. FR-018은 원인이 케이던스 하락인 경우와 페이스 흔들림뿐인 경우만 문구를 정한다. 케이던스 없이 `PACE_SLOWDOWN`만 있는 신호의 문구가 없다(`fatigue.cadence` 문구 + 메트로놈 기본값 요청).
4. FR-014의 "심박 ÷ 페이스"는 페이스 단위상 뜻이 반대로 읽힌다(심박 ÷ 속도로 계산).
5. 001 계약에 기록 단위 판정 요약(미판정 이유·기준 버전·디커플링)이 없다(11절, 001 1.1.0 요청).
6. 신호 종료 시각(`endedAt`) 기준이 spec에 없다(60초 초안).
