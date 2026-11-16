# 시나리오 파일 계약 1.0.0

UTF-8 JSON 객체 하나다. 앱과 JVM이 같은 parser/validator를 사용한다. 이름이 `.json`이어도 지원하지 않는 schemaVersion·미지 필드·중복 키·비유한 숫자는 거절한다. 오류는 JSON 경로와 code/message 배열로 반환하며 전체 검증 성공 전 상태를 바꾸지 않는다.

## 최상위 필드

| 필드 | 필수 | 형식·의미 |
| --- | --- | --- |
| schemaVersion | Y | 문자열 `1.0.0`. 현재 정확히 이 버전만 읽음. |
| scenarioId, name | Y | 비어 있지 않은 문자열. |
| revision | Y | 1 이상 정수. |
| seed | Y | 부호 있는 64bit 정수의 십진 문자열. JS 정밀도 손실 방지. |
| generatorVersion | Y | `simulator-1`. PRNG·보간·정규화 규약 식별. |
| baseline | Y | appVersion, ruleVersions(기능→버전), initialDataHash. 사용하지 않는 기능은 capabilities에 명시. |
| initialData | Y | profile, history, checkIn, weather, startCondition, stage, externalResponses. 각 데이터는 해당 001·004·005·009·013 계약 값. 빈 배열/null도 명시. |
| clock | Y | startedAt(ISO-8601 offset 시각), zoneId(IANA), monotonicOriginNanos(십진 문자열), bootCount(0 이상 정수). |
| endAtMs | Y | 시작부터 가상 종료까지 양의 정수 ms. |
| inputIntervalMs | Y | 양의 정수 ms, 기본 1000. |
| initialSpeed | Y | 1, 10, 60 중 하나. |
| runner | Y | 아래 러너 객체. |
| course | Y | 아래 코스 객체 전체. 외부 URL 참조 금지. |
| events | Y | 아래 이벤트 배열, 없으면 빈 배열. |
| recovery | N | resumeAtMs. 0 이상 endAtMs 미만, 해당 실행의 origin/bootCount 사용. |
| outcome | N | 결과별 시나리오의 목표 대비 비율(2026-11-09, FR-039). 아래 "결과별 비율" 절. 없거나 null이면 지금 계정 상태에서도 시나리오 값을 그대로 쓴다. |
| capabilities | Y | tracking/fatigue/report/watch 각각 REQUIRED/UNUSED/SAMPLE. |
| comparison | Y | precisionVersion=`simulator-1`, recordIdentity=`logical-mapping`. |
| expected | Y | 입력 digest 및 기존 기능 출력의 기대 fixture. SAMPLE/미사용 범위 표시. |

initialDataHash는 정규화한 initialData의 SHA-256이다. JSON 키 정렬, 배열 순서 유지, UTF-8, 동일 숫자 표현으로 계산한다. 부동소수는 좌표 소수 7자리, 거리·고도·속도·페이스 소수 6자리, 심박·케이던스 소수 3자리로 half-even 정규화한다. 시각·order·걸음 정수는 그대로 비교한다. 이 정밀도에서 100% 일치해야 하며 임의 허용 오차를 추가하지 않는다. 기록 ID는 논리 대응 관계, 동일 실행 중 재전달은 실제 ID와 중복 수를 검사한다.

## 초기 데이터

- `profile`: null 또는 001 OpenAPI `ProfileView` wire 값 `{user, profile}`이다. 기존 001 decoder로 읽는다. 스테이지 실행에는 axis·goal·weeklyFrequency, 008 context에는 experience·birthYear가 필요하다.
- `stage`: null 또는 `{foundation, ladders}`다. `foundation`은 001 `FoundationState` wire 값이다. revision, updatedAt, stage, goalChanges, measurements, ladderReservations, ladderHistory, journeys(001 1.6.0 `Journey`)를 담는다. `stage-2.0.0` 사다리를 쓰면 stage의 journeyId·journeyKind와 그 사다리의 여정을 함께 적는다.
- `stage.ladders`: 004 `StageLadder` 배열이다. 001 wire DTO가 없으므로 004 data-model §1의 필드명을 쓴다. id, axis, targetDistanceMeters, source(FIRST_ASSESSMENT/REASSESSMENT/GOAL_CHANGE), ladderReservationId, goalChangeReservationId, basisRunId, basisMeasurementId, profileChangeId, firstStageNumber, firstStageGoal(001 Goal), firstPaceRange(001 PaceRange), maxStageNumber, ruleVersion, createdAt, appliedAt, appliedProfileGoal(null 또는 `{axis, goal, targetDistanceMeters}`)을 담는다. `stage-2.0.0` 여정 사다리는 journeyId, journeyIndex, kind, fixedDurationMs, finalTargetDistanceMeters, finalTargetRecordMs, journeyGoal(001 Goal), intermediateGoal, previousLadderId, startVdot, firstGap도 담는다. 이 필드가 없으면 `stage-1.x` 사다리로 읽고, 그런 계정은 004 FR-043대로 출발 준비 때 새 여정으로 바뀌어 시작 조건과 맞지 않는다. 반영 모드에서는 여정 id를 바뀐 사다리 id로 다시 계산하고, 계정에 진행 중인 여정이 있으면 REASSESSMENT로 끝낸 뒤 넣는다. userId는 적지 않고 복원 때 테스트 계정으로 채운다. revision·updatedAt도 복원 때 설정한다.

parser는 `stage`가 null이거나 `foundation`·`ladders`만 가진 객체인지, `profile`이 null이거나 객체인지 검사한다. 필드 내용은 실행 준비 때 소유 기능인 001·004의 decoder로 검증한다. 실패하면 준비를 거절하고 입력 공급을 시작하지 않는다.

MAINTENANCE·CHALLENGE에는 profile과 stage가 필요하다. ASSESSMENT에는 둘 다 필요 없다.

실행 준비 때 비어 있는 격리 테스트 DB에 profile → foundation(measurements, stage, ladder reservations/history, goal changes) → ladders 순서로 복원한다. 기존 debug seed 경로인 `RoomFoundationSeedWriter.putStage`와 repository를 쓴다. 복원 후 startCondition으로 기존 006 `RunSessionController`를 통해 실행을 시작한다. controller가 준비한 시작 스냅샷의 ladderId·스테이지 번호·axis·goal·targetPace를 startCondition과 비교한다. 앱에서 선택한 시작 조건과 시나리오 조건이 다르면 준비를 거절한다.

## 러너와 코스

runner 필수: fitness, basePaceSecPerKm, baseHeartRateBpm, maxHeartRateBpm, baseCadenceSpm, movement, walkPaceSecPerKm, walkCadenceSpm, overrides, fatigueCurve. overrides의 pace/heartRate/cadence는 숫자 또는 null이다. 정상 페이스·심박·케이던스는 유한 양수이며 정상 심박은 maxHeartRate 이하다. 오류 값은 별도 이벤트의 fault=true에서만 허용한다.

fatigueCurve는 enabled, startAtMs, durationMs, endPaceSecPerKm, endHeartRateBpm, endCadenceSpm(null 허용)을 가진다. durationMs>0, 시작은 0 이상이다. start+duration은 endAtMs 이하여야 한다. 시작 시 자동 값에서 선형 변화하고 끝값 유지. 껐을 때 기본 자동 값으로 돌아간다. 실행 도중 미래 시작으로 설정하거나 현재 시각부터 켤 수 있으며 과거 시작은 거절한다.

course는 courseId, revision, name, points, repeatCount, sections를 가진다. point는 lat[-90,90], lon[-180,180], altitudeMeters(유한수). 2~100,000점, 중복점만 있는 경로는 거절. repeatCount는 1~1000. 2회 이상은 첫 점과 끝 점 좌표가 같은 폐경로만 허용한다. totalDistanceMeters는 앱이 계산해 저장/응답한다. 클라이언트가 보내면 동일 정밀도로 맞아야 한다.

section은 sectionId, fromMeters, toMeters, fromAltitudeMeters, toAltitudeMeters, windFromDegrees[0,360), windMps≥0, gpsErrorMeters≥0, gpsOutage(boolean). 0≤from<to≤한 바퀴 길이, 구간 중복 금지, 접한 고도 값 일치. 풍향은 바람이 불어오는 방위다. 고도는 구간 안에서 선형 보간하며 다른 항목은 상수다. 코스 끝은 STOP일 뿐 러닝 종료가 아니다.

## 이벤트와 종료

| kind | payload | 의미 |
| --- | --- | --- |
| RUNNER_OVERRIDE | field, value 또는 null, fault | 항목 지정/자동 복귀. |
| FATIGUE_CURVE | curve | 곡선 전체 검증 후 교체. |
| MOVEMENT | state, optional walkPaceSecPerKm/walkCadenceSpm | RUN/WALK/STOP. |
| GPS_OUTAGE | outageId | durationMs 동안 fix 누락. 위치 서비스 OFF 아님. |
| WATCH_DISCONNECT | outageId | durationMs 동안 전송 중단·측정 지속. |
| OUTAGE_END | outageId | 지정 구간만 조기 종료. 다른 활성 구간은 유지. |
| BATTERY | target=PHONE/WATCH, percent[0,100] | 지속 시간 생략 시 유지, 지정 시 종료 후 직전 값 복원. 겹치면 마지막 시작/순서의 활성 값 우선. |
| RUN_COMMAND | action=PAUSE/RESUME/FINISH | 기존 controller 명령 재현. 웹 즉시 명령에는 노출 안 함. |

공통 eventId(유일), atMs(0..endAtMs), order(0 이상 정수), kind, payload. 지속 종류는 durationMs>0, 끝≤endAtMs. (atMs,order)는 유일하고 배열도 이 순서여야 한다. 이벤트 만료는 해당 시각 새 이벤트보다 먼저 처리하고, 새 이벤트·실시간 적용은 저장된 order 순서다. 입력은 모든 명령 적용 뒤 생성한다.

endAtMs 시각의 RUN_COMMAND/FINISH를 필수로 둔다. 조기 종료도 가능하지만 끝까지 도달했을 때 무한 실행하지 않도록 최종 종료 명령을 유지한다. 앱에서 선택한 시작 조건과 시나리오 조건이 다르면 준비를 거절한다. 웹에는 RUN_COMMAND 요청 경로가 없다.

조작 내보내기는 원본 events에 APPLIED 기록을 appliedAtMs/appliedOrder로 합친 새 revision이다. 거절·미적용 대기는 재생 이벤트에서 제외하고 감사 로그에만 남긴다. 접수/적용 시각을 혼동하지 않는다. 배속·시뮬레이터 정지/재개는 실제 제어 이력으로 보관하되 입력 재현 events에는 넣지 않는다. 그 대신 정지 중 대기했던 입력 변경의 실제 적용 순서를 보존한다.

## 파일·GPX·호환성

웹으로 보내는 코스는 1MiB(WS 프레임 한도) 이하, 시나리오 파일은 최대 4MiB·이벤트 최대 10,000개다. 초과하면 기존 상태를 유지하고 SIZE_LIMIT을 반환한다. 이 상한은 입력 유효성 제한이며 처리 성능 보장은 기본 30분 시나리오에서 잰다.

GPX는 브라우저에서 trkseg와 rte를 각각 후보로 읽는다. 여러 후보면 하나를 선택해야 하며 임의 연결 금지. 시간 필드는 무시한다. 고도 없는 점은 0m와 경고를 표시한다. 고도 편집 후 코스 전체 검증을 다시 한다. DOMParser 오류, 외부 선언/DOCTYPE, 잘못된 좌표, 점 부족은 거절한다. 앱에는 XML이 아니라 위 코스 JSON만 전달한다. 브라우저 검증을 통과해도 앱에서 다시 검사한다.

저장 후 다시 읽은 코스·구간·반복·이벤트 순서는 정규화 기준으로 같아야 한다. 모르는 버전을 자동 변환하지 않는다. 향후 migration은 별도 명시적 변환으로 원본을 보존한다. baseline 버전 불일치는 실행 전 BASELINE_MISMATCH로 거절한다.

## 기본 리소스와 기대 결과

신규 `android/core/simulator/src/main/resources/scenarios/`에 다음 6종(과 2026-10-29에 더한 첫 측정 시나리오)을 둔다. 각 파일은 위 모든 필드를 갖추고 초기 데이터·기대 fixture를 함께 버전 관리한다.

| 파일명(계획) | 검증 항목 |
| --- | --- |
| normal-run.json | 목표 범위 입력·기록·종료·결과 리포트 |
| pace-excursion.json | 빠름 확정·범위 복귀와 코칭 가상 시각/문구/순서 |
| late-fatigue.json | 페이스 저하·심박 상승 입력과 008 피로 결과 |
| gps-outage.json | 입력 누락·계속된 실제 코스 이동·006 공백/복구 |
| watch-reconnect.json | PHONE_WATCH 측정 지속·재전송·013 출처/중복 처리 |
| first-assessment.json (2026-10-29 추가) | kind=ASSESSMENT, profile만 있고 stage=null. 편한 페이스로 003 최소 측정 시간을 넘겨 달린 뒤 종료. 003 규칙의 유효 측정·종료 이유. 반영 모드에서 본 앱 첫 측정 흐름 확인용(US5, FR-035) |

기본 검증 시나리오 5종(SC-009)은 위 앞의 5개다. first-assessment.json은 SC-014용이며 5종 집계에 넣지 않는다.

결과별 시나리오 10종(2026-11-09, FR-039)은 결과 화면의 경우마다 하나씩 보는 용도라 5종 집계에 넣지 않는다. 모두 `outcome`이 있고, 초기 상태는 목표 10분 버티기 여정에 범위 7:00~7:30/km다. 코스는 400m 트랙(track-400m)이고 바퀴 수는 아래 규칙으로 정한다.
기록 유지는 9:00 → 10:00 여정(4단계)의 마지막 4단계(10:00)에서, 기록 도전은 3단계(9:40)에서 4단계(10:00)로 달린다. result-level-up만 10:00 → 30:00 여정의 1단계다.

| 파일명 | outcome | 결과(시나리오 초기 상태) |
| --- | --- | --- |
| result-pass.json | 1.2배, 범위 가운데 | 12분. 통과, 고칠 점 없음, 기록 유지 추천 |
| result-fail.json | 0.8배, 범위 가운데 | 8분. 목표 미달 실패, 고칠 점 없음 |
| result-pass-swing.json | 1.5배, 범위 가운데, 1km마다 빠른 쪽 경계 × 0.8과 번갈아 | 15분. 통과, 구간 변동계수 ≥ 0.08이라 고칠 점 VARIATION. 1km 구간이 2개 이상이어야 변동계수를 내서 1.5배다 |
| result-overpace.json | 1.2배, 빠른 쪽 경계 × 0.9 | 12분. 빠른 쪽은 판정하지 않아 통과, 고칠 점 FAST |
| result-too-slow.json | 1.2배, 느린 쪽 경계 × 1.1 | 12분. 범위 안 0%·깊이 가드로 실패, 고칠 점 SLOW |
| result-late-fatigue.json | 1.2배, 빠른 쪽 경계 × 0.93, 종료 시각의 2/3부터 30초 동안 느린 쪽 경계·155spm으로 | 12분. 10:30에 008 FATIGUE, 통과, 고칠 점 FATIGUE, 피로 신호로 도전 추천 억제 |
| result-challenge-pass.json | 1.2배, 범위 가운데, kind=CHALLENGE | 12분. 도전 통과, 다음에도 기록 도전 추천 |
| result-challenge-fail.json | 0.8배, 범위 가운데, kind=CHALLENGE | 8분. 도전 실패, "다시 도전해 볼까요?"(TRY_AGAIN) |
| result-level-up.json | 1.5배, 빠른 쪽 경계 × 0.92 | 15분. 통과(빠른 쪽은 판정하지 않는다), 고칠 점 FAST, "오늘 기록이면 8단계도 깰 수 있어요"(CAN_CLEAR_HIGHER 8). 페이스를 빠르게 둬서 늘리기 여정 계정(고정 30분, 1단계 3,590m, 범위 8:06~8:36/km)에서도 처음 30분 약 4.02km로 4단계 안내가 나온다 |
| result-short.json | 길이 null(endAtMs 2분 30초 그대로), 범위 가운데 | 0.34km. 이동 3분 미만이라 저장하지 않고 홈으로 돌아가 "3분 미만 러닝은 저장하지 않아요"를 띄운다(009 FR-006, S15P31E104-622) |

### 결과별 비율(outcome)

`{lengthRatio, pace, swing, fatigue}`이고 네 키를 모두 적는다. 쓰지 않는 값은 null이다.

- lengthRatio: 양수 또는 null. 시간 목표면 endAtMs = 목표 시간 × 비율(inputIntervalMs 단위 반올림), 거리 목표면 목표 거리 × 비율을 정한 페이스(흔들림 포함)로 달리는 시간(올림)이다. null이면 endAtMs를 그대로 둔다.
- pace: `{anchor, offsetRatio}`. anchor는 MIDDLE(범위 가운데)·FAST(빠른 쪽 경계)·SLOW(느린 쪽 경계), 러너 평소 페이스 = 기준점 × (1 + offsetRatio)이고 0.1초/km로 반올림한다. offsetRatio는 -1보다 크다. 목표가 시간이고 거리도 있으면(늘리기 여정처럼 고정 시간 안 목표 거리) MIDDLE 기준점은 범위 가운데와 목표 거리 페이스(목표 시간 ÷ 목표 거리) × 0.98 중 빠른 값이되 빠른 쪽 경계보다 빠르게 두지 않고, offsetRatio는 이 기준점에 곱한다. 늘리기 여정은 범위 가운데가 곧 목표 거리 페이스라 가운데로 달리면 측정 손실만큼 몇 m 모자라 통과 계열이 실패로 바뀌기 때문이다(2026-11-10, S15P31E104-506). 시나리오 초기 상태의 목표에는 거리가 없어 파일 값은 그대로다.
- swing: null 또는 `{pace, everyMeters}`. 처음 everyMeters는 평소 페이스, 다음 everyMeters는 swing.pace로 번갈아 달린다. 경계마다 `outcome-swing-N` RUNNER_OVERRIDE(pace) 이벤트를 둔다.
- fatigue: null 또는 `{startRatio, endPace}`. fatigueCurve를 켜고 startAtMs = endAtMs × startRatio(0 초과 1 미만), endPaceSecPerKm = endPace로 둔다. 곡선 길이·심박·케이던스 끝값은 runner.fatigueCurve 값을 쓴다.

- 코스: 종료 시각까지 러너 모델로 달릴 거리(흔들림·피로 곡선 포함)에 10%를 더한 만큼 덮도록 폐경로 코스의 repeatCount를 다시 정한다(상한 1,000바퀴). 폐경로가 아닌 코스가 그보다 짧으면 적용을 거절한다. 코스 끝에 닿으면 러너가 멈춰 결과가 바뀌기 때문이다.
- 종료 시각이 inputIntervalMs보다 짧아지거나 목표에 시간·거리가 없으면 적용을 거절하고, 지금 계정 상태 시작은 그 이유를 보이며 멈춘다.

파일의 endAtMs·종료 명령·runner·코스 바퀴 수·swing 이벤트는 이 비율을 시작 조건(startCondition.start)의 goalSnapshot.goal과 targetPace에 적용한 값과 같아야 한다. 반영 모드 "지금 계정 상태"로 시작하면 앱이 준비한 이번 러닝 목표(기록 도전이면 도전 목표)와 목표 페이스 범위에 같은 비율을 적용해 endAtMs·종료 명령·러너 평소 페이스·흔들림 이벤트·피로 곡선을 다시 정한다. 원래 endAtMs에 보던 assertion은 새 endAtMs로 옮긴다. 이때 "목표 페이스에 맞춤"(FR-037)을 켜도 outcome 페이스를 쓴다. 바꾼 값은 실행 로그 StartChoice 이벤트의 `outcome`(목표 시간·거리, 비율, 범위, endAtMs, 평소·흔들림 페이스, 피로 시작 시각)에 남긴다. 내보내기는 다시 정한 endAtMs·이벤트·러너·코스를 쓰고 `outcome`은 뺀다. 이미 그 계정 목표에 맞춘 값이라 다시 읽어 재생하면 입력이 그대로 같다.

계정 목표가 달라도 같은 결과가 나오도록 비율로 정하지만 그대로 옮겨지지 않는 값이 있다. 008 피로 기준 구간(3~8분)·최소 평가 시간(10분)과 009 짧은 기록 기준(0.5km·3분)은 절대값이라 목표가 아주 짧으면 후반 피로가 열리지 않을 수 있다. 더 높은 단계 안내는 계정 여정에 그 길이로 닿는 높은 단계가 있어야 나오고, 버티기 여정 칸은 최대 10%라 통과(1.2배)도 계정이 여정 마지막 단계가 아니면 더 높은 단계 안내가 함께 나온다.

기대 결과는 실제 구현을 실행한 값을 그대로 승인하는 방식으로 만들지 않는다. 각 소유 spec 규칙과 기존 테스트 fixture를 근거로 리뷰한다. 의존 기능이 미완성이면 SAMPLE로 명시한 별도 실행 결과를 내며 원래 REQUIRED 검증을 성공으로 바꾸지 않는다.
## 생성 규약과 기존 데이터 매핑

simulator-1의 오차 난수는 상태 없는 SHA-256 counter 방식으로 정한다. UTF-8 `seed|channel|sampleIndex|component`(십진 seed/index, channel=`gps`, component=`east` 또는 `north`, 공백 없음)의 digest 앞 32bit를 unsigned big-endian으로 읽고 2^32로 나눠 u∈[0,1)로 만든다. 동/북 오차는 각각 (2u−1)×gpsErrorMeters/√2이며 반경이 지정 크기를 넘지 않는다. 동일 index의 GPS 누락 여부는 다음 값에 영향을 주지 않는다. 오차 0이면 위치 오차는 0이다. 구간 거리와 이동 적분은 Double, 최종 비교/직렬화는 위 정밀도를 쓴다. 이 방식은 보안용 난수와 무관하며 인증 토큰에는 사용하지 않는다.

initialData 필드의 원본은 [001 데이터 모델](../../001-foundation/data-model.md), [001 OpenAPI](../../001-foundation/contracts/openapi.yaml), [Android 인터페이스](../../001-foundation/contracts/android-interfaces.md)다. profile은 ProfileView(UserProfile), history는 RunRecord 배열, checkIn은 CheckIn, weather는 시작 기록의 날씨 배열, startCondition은 RunStartSnapshot과 선택한 RunPolicy 입력을 담는다. stage.foundation은 001 FoundationState, stage.ladders는 004 StageLadder(004 data-model §1, core/domain stage/model/StageLadder.kt)다. Kotlin 원본은 core/domain의 model/UserProfile.kt 및 model/run/{RunRecord,CheckIn,RunStartSnapshot}.kt다. 015에서 동일 필드를 새 의미로 정의하지 않는다. 선택 기능의 policyInput은 해당 기능 계약으로 검증하고 기존 제한도 그대로 검사한다.

externalResponses는 {weather,dem,watchRetry,healthConnect} 필드를 모두 갖는다. 각 값은 null(미사용) 또는 {contractVersion, responses:[{atMs,requestKey,result}]}다. result는 해당 소유 기능 adapter 응답 값이며 네트워크 응답을 대신한다. 지원 adapter/contractVersion이 없는 REQUIRED 입력은 준비를 거절한다. WATCH 완료 기록 검증은 013의 휴대폰 수신 경계에 고정 종료 기록을 공급하고 원래 importer·009 후처리를 실행한다. 실제 워치 화면·센서·통신을 검증했다고 표시하지 않는다.

## 반영 모드의 시각 이동(2026-10-29, US5)

파일 형식은 바꾸지 않는다. 반영 모드 실행은 준비 때 시나리오의 사본을 만들어 clock.startedAt을 `시작 실제 시각 − endAtMs`, monotonicOriginNanos를 `시작 elapsedRealtime − endAtMs`, bootCount를 기기 값으로 바꾼다. "시나리오 초기 상태"로 시작하면 initialData 안의 ISO 시각을 같은 Δ만큼 옮기고, 날짜만 있는 필드(localDate·belongingWeek·weekStart 등)는 옮긴 시각과 zoneId로 다시 계산한다. initialDataHash와 inputDigest는 원본 시나리오 값으로 두고 반영 모드의 digest는 동일성 비교 대상에서 뺀다. events·expected의 atMs는 시작 기준 상대 시각이라 바꾸지 않는다. 사본은 실행에만 쓰고 원본 파일·리소스는 바꾸지 않는다.

expected는 {inputDigest, assertions}다. inputDigest는 정규화 입력 배열의 SHA-256 문자열이다. assertions의 각 항목은 {id, feature, atMs, target, path, operator, value}이며 id는 유일하다. target은 record/transition/fatigue/report/coaching, path는 결과 JSON Pointer, operator는 equals/count/absent 중 하나다. atMs는 비교할 가상 시각이고 최종 집계는 endAtMs를 사용한다. REQUIRED 기능에는 최소 한 assertion이 있어야 하며 빈 목록으로 성공 처리하지 않는다. 전체 10회 동일성 비교는 assertions에 적힌 필드만이 아니라 비교 대상 전체 정규화 결과에 적용한다.
