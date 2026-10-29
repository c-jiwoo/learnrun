# 015 데이터 모델

001 RunRecord·RunStartSnapshot과 006 RunSession을 재정의하지 않는다. 아래는 입력 생성·실행 관찰용 모델이다. 저장 wire 형식은 [scenario-format.md](contracts/scenario-format.md), 웹 표현은 [web-protocol.md](contracts/web-protocol.md)를 따른다.

## 1. Scenario — 불변 실행 정의

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| schemaVersion, scenarioId, revision, name | String, String, Int, String | 파일 형식·논리 ID·내용 revision을 구분한다. |
| seed, generatorVersion | Long, String | 기본 seed 1. PRNG·보간·반올림 변경 시 생성기 버전 변경. |
| baseline | 객체 | 앱 빌드 식별자와 사용한 006·007·008·009·013 규칙 버전, 초기 데이터 해시. |
| initialData | 객체 | 001 프로필·과거 기록·체크인·날씨·시작 조건·stage(004 기반 상태: FoundationState + StageLadder)·외부 보충 응답의 고정 사본. |
| clock | 객체 | startedAt, zoneId, monotonicOriginNanos, bootCount. |
| endAtMs, inputIntervalMs | Long | 기본 간격 1000ms. 종료 시각과 종료 명령 필요. |
| runner, course, events | 객체/배열 | 아래 모델. 실행 중 초기 정의 변경 금지. |
| recovery | 객체? | 명시적 resumeAtMs. checkpoint 자체는 포함하지 않는다. |
| expected, comparison | 객체 | 기대 결과와 정밀도·논리 ID 대응 방식. |
| capabilities | 객체 | 각 기능을 REQUIRED/UNUSED/SAMPLE로 표시. SAMPLE을 통합 통과로 세지 않음. |

Scenario 하나로 여러 SimulationExecution을 만든다. 명령 이력 저장 시 원본을 덮어쓰지 않고 새 revision을 만든다.

## 2. VirtualRunner

| 필드 | 규칙 |
| --- | --- |
| fitness | BEGINNER/NORMAL/TRAINED. 편집 가능한 기본값 이름이며 001 프로필과 별개. |
| basePaceSecPerKm, baseHeartRateBpm, maxHeartRateBpm, baseCadenceSpm | 유한 양수. maxHeartRate는 생성 입력일 뿐 008·013 판정 상한을 바꾸지 않음. |
| movement | RUN/WALK/STOP. 시뮬레이터 재생 상태와 독립. |
| walkPaceSecPerKm, walkCadenceSpm | 기본 720초/km·100SPM. |
| overrides | pace/heartRate/cadence 각각 값 또는 null(자동). |
| fatigueCurve | enabled, startAtMs, durationMs, endPace, endHeartRate, optional endCadence. |
| trueDistanceMeters, stepRemainder | 이동 적분과 소수 걸음 누적용 내부 상태. 새 실행에서 초기화. |

자동 곡선은 override와 무관하게 진행한다. RUN에서 override가 곡선보다 우선한다. WALK의 이동·걸음은 걷기 설정, STOP은 이동·걸음 0이 우선한다. 심박 override는 세 상태 모두 유효하며 해제 시 현재 곡선으로 돌아간다. 오류 센서 값은 별도 fault 표시가 있어야 허용한다.

## 3. VirtualCourse

| 필드 | 규칙 |
| --- | --- |
| courseId, revision, name | 준비 코스 식별자. 실행에서는 불변 사본/해시 사용. |
| points | WGS84 lat/lon, altitudeMeters. 2개 이상, 유효 길이 > 0. |
| totalDistanceMeters | 동일 보간 버전으로 계산한 거리. 입력 주장을 신뢰하지 않고 재계산. |
| repeatCount | 양의 정수. 반복 끝에서 STOP. |
| sections | fromMeters/toMeters, 고도 끝점, windFromDegrees/windMps, gpsErrorMeters, gpsOutage. |
| warnings | 고도 누락→0m 등 정규화 알림. |

구간은 한 바퀴 거리의 [from,to), 마지막 끝점만 포함한다. 겹치는 설정 구간은 거절한다. 고도 경계는 일치해야 하며 구간 내 선형 보간한다. 미지정 구간은 경로 고도·무풍·오차 0·정상 GPS다. 반복 코스는 끝/시작이 이어지는 폐경로만 허용해 순간이동을 막는다. 단일 GPX 편도 경로는 repeatCount=1로 준비할 수 있다.

## 4. SimulationExecution

| 필드 | 규칙 |
| --- | --- |
| simulationId, scenarioHash, baseline | 새 실행마다 생성. 실행 식별자는 비교에서 제외. |
| state, speed, virtualAtMs | 아래 전이. speed=1/10/60. |
| runMappings | 논리 record ID ↔ 001 runId. 복구 실행은 기존 runId와 연결 가능. |
| inputMode, storageNamespace | 실행 준비 때 SIMULATED로 잠금. 실제 데이터 공간과 별개. |
| sourceState | GPS 끊김 집합, 워치 연결/측정/배터리, 휴대폰 배터리. |
| lastSequence, inputDigest | 누적 관찰 순서·정규화 입력 해시. |
| result | 완료/실패/중단, 첫 불일치와 로그 위치. |

DISABLED → READY(앱에서 켬) → PREPARING(검증·초기화) → PLAYING ↔ PAUSED → COMPLETED/STOPPED/FAILED. 새 실행은 READY에서 준비한다. 앱의 달리기 시작은 기존 화면/debug 도구로 수행하며 controller의 시작 성공을 확인한 뒤 공급한다. 준비 실패는 입력을 시작하지 않는다. 종료 시각에는 저장된 종료 명령을 기존 controller에 보내고 결과 저장 완료를 확인한다.

프로세스 종료 시 해당 실행은 끝난다. 재실행은 RECOVERY_WAIT에서 006 복구 선택을 기다린다. RESUME 성공 후 새 simulationId로 재개 지점부터 공급하며 FINISH 선택이면 공급하지 않는다. 이전 시뮬레이터 메모리 상태는 복원하지 않는다. 현재 시나리오 prefix를 순수 계산해 재개 지점의 생성기 상태만 만들고, 과거 입력을 앱에 다시 밀어 넣지 않는다.

## 5. ScheduledEvent·CommandRecord·InputEnvelope

ScheduledEvent는 eventId, atMs, order, kind, payload, optional durationMs를 가진다. 동일 시각의 order는 유일하다. 지속 이벤트는 [시작,끝)이며 시작/해제도 정렬된 처리로 기록한다. 끊김은 활성 eventId 집합으로 합쳐 마지막 구간 종료 때 복구한다.

CommandRecord는 requestId, receivedOrdinal, requestedAtMs, appliedAtMs, appliedOrder, status(RECEIVED/QUEUED/APPLIED/REJECTED), payload, errors를 가진다. 정지 중 입력 변경은 QUEUED이며 재개 직후 시간 진행 전에 접수 순서대로 적용한다. 승인된 예약 등록과 실제 발생은 별도 로그다. 내보내기는 실제 적용한 명령만 재생 대상으로 삼는다.

InputEnvelope는 source(PHONE/WATCH/SIMULATOR), channel, sampleIndex, measuredAtMs, arrivedAtMs, sequence, value, missingReason, fault를 가진다. 측정 시각과 재전송 도착 시각을 구분한다. null은 누락이며 0과 다르다. 워치 미전달 버퍼는 연결 끊김 때만 쌓이고 방전 구간에는 새 측정값이 없다.

## 6. ExecutionResult·보관

결과는 공급 입력, 앱 snapshot·구간 전환·피로/통과 판정·코칭 결정, 001 기록 참조, 비교 결과를 가진다. 코칭 요청/결정과 실제 Spoken 로그를 구분한다. 015가 실제 발화하지 않은 항목을 voiceLogs에 넣지 않는다.

실행 로그는 simulationId별 append-only 파일로 보관하며 웹이 느려도 버리지 않는다. 브라우저 렌더링만 묶거나 줄일 수 있다. 저장 공간 부족은 명시적 FAILED이며 성공으로 보고하지 않는다. 새 실행은 이전 결과를 보관하고 DB·설정·버퍼·피로 상태·예약을 새로 만든다. 복구만 기존 테스트 DB를 열며 운영 DB와 동기화하지 않는다.

---

7~9절은 2026-10-29 US4·US5 추가분이다. 1~6절의 정의는 그대로 두고, SimulationExecution에는 아래 필드가 더해진다. spec 용어와 값의 대응은 TEST=테스트, REFLECT=본 앱에 반영, SCENARIO=시나리오 초기 상태, CURRENT_ACCOUNT=지금 계정 상태다.

| 필드 | 규칙 |
| --- | --- |
| storageMode | TEST(기본)/REFLECT. 실행 준비 때 잠그고 실행 중 바꾸지 않는다. 웹에서 시작한 실행은 항상 TEST. |
| startState | SCENARIO/CURRENT_ACCOUNT. TEST는 항상 SCENARIO. |
| clockShiftMs | REFLECT에서 옮긴 Δ(밀리초). TEST는 0. 판정·비교는 시작 기준 상대 시각을 쓰므로 Δ의 영향을 받지 않는다. |
| comparison | ENABLED 또는 DISABLED(reasons). reasons는 RUNNER_EDITED(바뀐 항목 목록)·PREPARED_COURSE·CURRENT_ACCOUNT. |
| judgement | 아래 ExecutionJudgement. 판정 전 null. |
| origin | APP/WEB. 누가 시작했는지. |

## 7. ExecutionJudgement — 실행 결과 판정

| 필드 | 규칙 |
| --- | --- |
| simulationId, scenarioId, revision | 판정한 실행·시나리오. |
| status | PASSED(전부 통과)/FAILED(하나 이상 실패)/PARTIAL(실패가 없고 판정 불가가 하나 이상)/NOT_COMPARED(comparison=DISABLED)/NO_ASSERTIONS. |
| items | assertion id별 {result=PASS/FAIL/NOT_EVALUABLE, expected, actual, reason}. 순서는 시나리오의 assertions 순서. |
| firstMismatch | FAIL 중 가상 시각(atMs)이 가장 이른 항목의 {atMs, id, path, expected, actual}. 없으면 null. |
| judgedAtVirtualMs | 판정에 쓴 마지막 가상 시각. 중단·실패 실행은 그 시각까지만 판정한다. |

NOT_EVALUABLE은 실패가 아니다. atMs가 judgedAtVirtualMs보다 늦거나, path가 결과에 없거나, 반영 모드에서 주 단위 집계에 의존하는 항목이다. 판정 입력은 실행 로그의 run.event·coaching.decision(REQUESTED)·fatigue.signal과 종료 확정 기록이다. 종료 기록은 실행을 정리하기 직전, 아직 그 실행의 저장 공간이 열려 있을 때 실제 2초 제한으로 읽는다. 008 신호는 종료 뒤 따로 보충되므로 기록이 아니라 달리는 동안 남긴 fatigue.signal로 센다. 판정 계산은 JSON 비교라 가벼워 execution.finished 뒤, 실행 로그를 닫기 전에 함께 해서 execution.judged를 로그에 남긴다. 실행 상태 전이(COMPLETED/STOPPED/FAILED)와 운영 저장 공간 복귀를 눈에 띄게 늦추지 않는다. 모으기가 실패하면 판정은 NOT_EVALUABLE 사유와 함께 남고 실행 결과는 바꾸지 않는다. 결과는 실행 로그의 `execution.judged` 이벤트와 앱 화면 상태에 같은 값으로 남는다.

## 8. ReflectRun — 반영 모드 준비

| 필드 | 규칙 |
| --- | --- |
| userId | 로그인한 운영 계정. 없으면 시작하지 않는다. |
| flavor | fake/server. server면 서버 전송 확인(serverTransferAcknowledged=true)이 있어야 시작한다. |
| backupRef | 시작 직전에 만든 OperationalBackup. 만들지 못하면 시작하지 않는다. |
| shiftedClock | startedAt' = 시작 실제 시각 − endAtMs, monotonicOrigin' = 시작 elapsedRealtime − endAtMs(음수면 거절), bootCount = 기기 값. |
| shiftedInitialData | SCENARIO일 때만. initialData의 모든 시각을 Δ만큼 옮기고 날짜 파생 값(localDate·belongingWeek 등)을 zoneId로 다시 계산한 사본. 원본 시나리오는 바꾸지 않는다. |

준비 순서: 본 앱 달리기·시뮬레이터 실행 없음 확인 → (server) 전송 확인 → 이전 백업 덮어쓰기 확인 → (SCENARIO) 시나리오 초기 상태를 만들 수 있는지 확인(스테이지가 있는 계정의 주간 횟수가 시나리오와 같아야 한다. server 빌드는 스테이지가 든 시나리오를 거절한다, research §14) → 백업 → (SCENARIO) 옮긴 initialData를 운영 DB에 복원 → 가상 입력 설치 → 앱 run 시작. 백업 뒤 단계가 실패하면 FAILED로 끝내고 되돌리기를 바로 제안한다. 자동으로 되돌리지 않는다.

SCENARIO로 복원할 때 initialData의 기록·측정·사다리·예약 ID는 실행마다 새 ID로 바꾸고, 서로 참조하는 ID는 같은 대응표로 함께 바꾼다. 프로필·스테이지 상태는 시나리오 값으로 바꾸고 측정·사다리는 새 ID로 더한다. 기존 달리기 기록과 거기서 나온 연속 기록·XP는 지우지 않는다.

반영 모드 실행의 복구 marker에는 simulationId·scenarioId와 함께 storageMode=REFLECT, startState, 옮긴 clock(startedAt'·monotonicOrigin'·bootCount)을 남긴다. 재실행 뒤 REFLECT 복구는 테스트 저장 공간에 들어가지 않고 운영 계정 DB에서 006 복구 선택을 기다린다. 백업은 복구와 관계없이 남는다.

## 9. OperationalBackup — 반영 전 백업

| 필드 | 규칙 |
| --- | --- |
| userId | 계정마다 하나. |
| createdAt | 실제 시각. 되돌리기 확인에 보인다. |
| simulationId | 백업을 만든 반영 실행. |
| appVersion, roomSchemaVersion | 되돌릴 때 지금 앱의 Room 스키마 버전과 다르면 거절한다. |
| files | 계정 DB와 -wal·-shm 사본. fake flavor는 -342 이후 가짜 서버 상태 파일도 포함한다. |
| state | AVAILABLE → RESTORED 또는 REPLACED. RESTORED·REPLACED는 다시 되돌릴 수 없다. |

`files/simulator/backups/<userId>/`에 둔다. 앱 데이터 지우기·앱 삭제 때 함께 지워진다. 되돌리기는 계정 DB를 닫고 파일을 바꾼 뒤 다시 열며, 도중에 실패하면 원래 파일을 그대로 두고 오류를 보인다. 기기 설정(음성 안내·권한 등)은 범위 밖이다.
