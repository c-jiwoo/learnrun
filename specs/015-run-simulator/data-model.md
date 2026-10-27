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
