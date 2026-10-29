# 웹↔앱 계약 1.1.0

1~7절은 1.0.0 내용이고, 8절이 2026-10-29에 더한 1.1.0 변경이다.

로컬 HTTP + WebSocket JSON 계약이다. 전용 서버는 debug 앱에서 명시적으로 켠 동안만 존재한다. 이 계약의 명령은 시뮬레이터 입력·재생 제어·다음 코스 준비에 한정한다.

## 1. 접속·인증·수명

기기 listener는 127.0.0.1:18765, PC 기본 주소는 http://127.0.0.1:18765다. USB ADB forward만 사용하고 무선 디버깅은 끈다. PC의 listener도 loopback이어야 한다. 포트 충돌은 오류로 표시하고 다른 인터페이스에 자동 바인딩하지 않는다.

서버를 켜면 앱 화면에 128비트 이상 난수 토큰을 표시한다. 브라우저가 POST /session에 token을 제출하면 메모리용 세션 키를 받는다. WS 연결 첫 메시지 auth(세션 키)를 5초 안에 보내야 하며 인증 전에는 auth 외 메시지를 거절한다. 세션은 하나만 유지하고 새 세션이 열리면 이전 세션을 닫는다. 접근 제한의 핵심은 기기 loopback 바인딩과 USB `adb forward`이고, 토큰은 같은 PC의 다른 웹 페이지가 실수로 접속하는 것을 막는 용도다. 앱의 별도 승인 다이얼로그나 1회용 ticket은 두지 않는다. 토큰과 세션 키는 URL query·로그·localStorage에 넣지 않는다.

Host는 127.0.0.1:18765 또는 localhost:18765, Origin은 대응하는 http origin만 허용한다. Origin이 다른 브라우저 요청, 미인증 조회/조작은 거절한다. CORS wildcard를 열지 않는다. 서버 끄기·앱 종료는 서버/소켓 종료와 토큰 폐기다. 단순 브라우저 연결 끊김은 실행에 영향을 주지 않는다. 인증은 실제 시간 기준이며 시뮬레이터 pause 중에도 처리한다.

| 경로 | 용도 |
| --- | --- |
| GET /, /assets/* | 비밀 데이터 없는 정적 앱 shell·vendor. 경로 traversal 거절. |
| POST /session | 토큰 확인 후 세션 키 발급. |
| GET /ws | WS upgrade. Origin 검사 및 첫 auth 필요. |
| GET /courses | 기본 코스 3종(defaults), 저장한 코스(saved), 다음 실행에 쓸 준비 코스 id(next). 세션 키 필수. 코스 객체는 다시 계산한 totalDistanceMeters를 포함한다. |
| GET /executions/{id}/snapshot | 현재 상태와 snapshotSequence. 세션 키 필수. |
| GET /executions/{id}/events?afterSequence=N&limit=L | 순서대로 누적 이벤트 페이지. 기본/최대 L=1000. |
| GET /executions/{id}/export | 적용 이력을 포함한 시나리오와 결과 다운로드. |

## 2. 공통 봉투와 순서

모든 WS 메시지는 protocolVersion=`1.0.0`, type, simulationId(코스 명령은 null), payload를 가진다. 웹 명령에는 응답을 짝짓기 위한 requestId(클라이언트 UUID)를 추가한다. 앱 이벤트에는 sequence(1부터 증가), virtualAtMs(0 이상 정수), order(같은 가상 시각 내 적용 순서)를 추가한다. 클라이언트는 (simulationId,sequence)로 중복 제거한다. measuredAtMs·arrivedAtMs는 입력 payload에 별도 기록한다.

protocolVersion 불일치는 VERSION_UNSUPPORTED. 웹은 연결이 끊긴 뒤 응답을 못 받은 명령을 자동으로 다시 보내지 않는다. 결과는 재접속 후 누적 로그의 command.result에서 확인한다. 사용자·브라우저가 하나뿐이라 requestId 중복 방지와 revision 기반 동시 수정 검사는 두지 않는다. 프로세스 재시작 뒤 이전 실행으로 오는 명령은 STALE_EXECUTION이다.

## 3. 웹→앱 명령

| type | payload | 허용 상태·적용 |
| --- | --- | --- |
| runner.override | field=pace/heartRate/cadence, value, fault=false | PLAYING 즉시 다음 입력 경계, PAUSED 대기. null은 자동 복귀. |
| runner.fatigue | curve | 전체 곡선 검증 후 교체. PAUSED 대기. |
| runner.movement | state=RUN/WALK/STOP, 걷기 값 선택 | PLAYING/PAUSED. STOP은 재생 pause가 아님. |
| source.outage | kind=GPS/WATCH, outageId, atMs, durationMs | 즉시 또는 미래 예약. duration>0. |
| source.restore | outageId | 해당 끊김만 해제. 다른 활성 구간 유지. |
| source.battery | target=PHONE/WATCH, percent, atMs, optional durationMs | 0..100, 즉시 또는 미래 예약. WATCH=0은 측정 중단. |
| playback.speed | speed=1/10/60 | PLAYING/PAUSED. 입력 간격은 불변. |
| playback.pause | 빈 객체 | PLAYING→PAUSED. 이미 PAUSED면 성공/noChange. |
| playback.resume | 빈 객체 | PAUSED→PLAYING. 대기 입력을 접수 순서대로 먼저 적용. |
| course.save | {course: <코스 객체>}(1MiB 이하) | simulationId는 null. 실행이 없어도 받는다. 검증을 통과하면 다음 실행에 쓸 코스로 원자적으로 저장. 같은 courseId면 덮어쓴다. 현재 실행은 불변. |

courseId는 영문·숫자·-·_만 허용하며 64자 이하다. course.save의 command.result는 실행 로그(누적 이벤트)에 쌓지 않고 명령을 보낸 소켓에만 보낸다. 저장 성공(APPLIED) 응답에는 정규화한 course(다시 계산한 totalDistanceMeters와 고도 누락 등 warnings 포함)를 넣는다. 거절 오류 path는 $.payload.course... 형식이다. 앱에서 개발자가 실행 전에 '웹에서 준비한 코스 사용'을 켠 경우에만 마지막으로 저장한 코스를 쓴다. 실행 중인 코스는 별도 복사본으로 유지한다.

US1에는 조회 기능만 제공하고 앱에서 배속·정지를 조작한다. 위 조작 API는 US2/US3 구현 단계에 맞춰 capabilities로 활성화한다. 비활성 명령은 FEATURE_UNAVAILABLE로 거절한다. 초기 러너 프로필 선택은 앱에서 한다. 시나리오 선택과 새 실행 시작·중단은 1.1.0부터 웹에서도 할 수 있다(8절). RUN_COMMAND, 앱 시작/종료·스테이지/인터벌 선택·샘플 주입·화면 이동·강제 종료는 웹 명령 목록에 없다.

입력 명령 atMs 생략은 현재 가상 시각의 다음 적용 경계다. 과거 시각은 PAST_TIME, 끝 이후는 OUT_OF_RANGE. 즉시 입력 변경은 기존 샘플 시각 grid를 추가/삭제하지 않고 다음 샘플에 반영한다. 앱에서 실시간 조작하는 실행은 inputIntervalMs≤1000으로 제한하며 초과하면 준비 단계에서 거절한다. 긴 간격은 조작 없는 JVM 입력 검증에만 사용한다. PAUSED 입력은 QUEUED로 응답하고 실제 시각을 아직 확정하지 않는다. playback 명령은 가상 시간 정지 중에도 즉시 처리한다.

## 4. 적용·거절 응답

command.result에는 requestId, status(QUEUED/APPLIED/REJECTED), receivedOrdinal, appliedAtMs/appliedOrder(null 가능), noChange, errors를 넣는다. QUEUED는 적용 성공이 아니다. 적용되면 APPLIED 최종 응답과 로그를 추가한다. 실행 종료 전 미적용 요청은 REJECTED/EXECUTION_ENDED로 마감한다.

실행이 없거나 이미 종료되어 기록할 스트림이 없는 명령 결과는 sequence 없이 소켓에 바로 보낸다.

검증은 전체 명령을 대상으로 하며 일부 필드만 적용하지 않는다. errors는 {path,code,message} 배열이다. 코드: INVALID_VALUE, INVALID_STATE, PAST_TIME, OUT_OF_RANGE, UNKNOWN_OUTAGE, SIZE_LIMIT, FEATURE_UNAVAILABLE, BASELINE_MISMATCH, STALE_EXECUTION, UNAUTHORIZED. 예약 등록 APPLIED는 등록 성공을 뜻하며 실제 발생은 source.changed 이벤트로 따로 기록한다. 시나리오 내보내기는 실제 발생/적용 시각을 사용한다.

## 5. 앱→웹 관찰

| type | payload 내용 |
| --- | --- |
| snapshot | 시나리오 이름·seed·baseline·재생 상태/배속/가상 시각, 별도의 앱 run state, 전체 코스, 현재 실제/오차 위치, 앱 기록 경로, 거리·구간·인터벌·피로·워치 상태, capabilities, snapshotSequence |
| input.batch | channel/source, 측정·도착 시각, value 또는 null, missingReason/fault, sampleIndex |
| engine.changed | RunSessionSnapshot의 관찰 값. 입력값과 구분. |
| run.event | 기존 구간 전환·상태·판정 이벤트, 기존 앱 명령 결과 |
| coaching.decision | 요청·선택·거절/생략·문구·가상 시각·순서. 실제 Spoken 여부 별도. |
| source.changed | 연결·측정·배터리·누락·재전송 상태 |
| command.result | 위 명령 응답 |
| execution.finished | 완료/중단/실패, result 참조, 최종 sequence, 첫 불일치 |

차트의 x축은 가상 시각이다. null을 0으로 그리지 않고 GPS 공백을 선으로 잇지 않는다. 미사용은 UNUSED, 미구현 샘플 검증은 SAMPLE로 표시한다. 공급 입력·앱 계산값의 색/범례를 분리한다.

## 6. 스냅샷·증분·재접속

구독 시 앱은 원자적으로 snapshot과 그 경계 S를 잡는다. 누적 로그 1..S를 페이지로 재전송하고 replay.complete(S)를 보낸 뒤 S 초과의 증분을 전달한다. 전송 중 새 이벤트는 디스크 로그에 계속 쌓인다. 클라이언트는 snapshot을 화면 상태의 기준으로 사용하고 과거 로그로 현재 상태를 되돌리지 않는다. 이전 cursor가 있어도 누락 구간을 요청할 수 있고 새로고침은 전체 누적 로그를 복원한다.

화면용 최신 상태·차트는 묶어서 실제 1초 이내 간격으로 그릴 수 있지만 입력/이벤트 로그는 버리지 않는다. 프레임 최대 1MiB이며 코스도 이 한도 안에서 WS로 보낸다. 넘으면 SIZE_LIMIT으로 거절하고 저장된 코스를 바꾸지 않는다. 느린 브라우저는 WS를 끊고 cursor부터 다시 읽게 하며 실행은 계속한다. 보관 로그를 지웠거나 실행 ID가 다르면 RUN_NOT_FOUND를 반환하고 다른 실행으로 자동 연결하지 않는다.
## 7. 대기 명령

시뮬레이터 정지 중 받은 입력 명령은 QUEUED로 응답하고, 재개 직후 시간 진행 전에 접수 순서대로 적용한 뒤 APPLIED를 보낸다. 실행 종료 등으로 적용할 수 없으면 REJECTED/EXECUTION_ENDED로 마감하고 일부만 적용하지 않는다. 자동 입력과 예약 발생은 명령이 아니므로 command.result를 만들지 않는다.

---

## 8. 1.1.0 변경(2026-10-29, US4·US5)

protocolVersion을 `1.1.0`으로 올린다. 대시보드 assets와 서버는 같은 debug 빌드로 배포되므로 서버는 `1.1.0`만 받고 다른 값은 VERSION_UNSUPPORTED다. 1~7절의 1.0.0 내용은 아래 추가·변경 외에는 그대로다. S15P31E104-340에서 정한 연결 유지 규칙도 여기에 적는다.

### 연결 유지·새 실행

- 서버는 인증한 소켓에 실제 2초마다 WS ping을 보낸다. 브라우저 pong으로 소켓 읽기 시간 제한(5초)에 걸리지 않게 한다.
- 새 실행이 시작되면 다른 실행을 보던 인증 소켓을 1001(GoingAway)로 닫는다. 클라이언트는 1008이 아닌 종료면 같은 세션 키로 다시 붙고 새 실행의 snapshot을 받는다. 1008은 세션 교체·인증 실패이며 토큰을 다시 받는다.

### 토큰 전달(FR-027)

- 서버를 켠 동안 앱은 토큰을 앱 전용 저장소 `files/simulator/session-token`에 쓴다. 서버를 끄면 지운다.
- 대시보드는 진입 주소의 fragment `#token=<토큰>`이 있으면 그 값으로 `POST /session`을 보내고, 성공·실패와 관계없이 `history.replaceState`로 fragment를 지운다. fragment는 HTTP 요청에 실리지 않으므로 1절의 "토큰을 query·로그·localStorage에 넣지 않는다"를 지킨다.

### 추가 경로

| 경로 | 용도 |
| --- | --- |
| GET /scenarios | 앱에 들어 있는 시나리오 목록 `{scenarios:[{name, scenarioId, revision, initialSpeed, capabilities}]}`. 세션 키 필수. |
| GET /executions/{id}/judgement | 그 실행의 ExecutionJudgement([data-model §7](../data-model.md)). 판정 전이면 404 NOT_JUDGED. 세션 키 필수. |

### 추가 명령

| type | payload | 허용 상태·적용 |
| --- | --- | --- |
| execution.start | scenario(GET /scenarios의 name), speed=1/10/60 | READY·COMPLETED·STOPPED·FAILED에서만. 앱의 실행 시작과 같은 검사·준비를 거친다. 저장 공간은 항상 TEST, 러너 값은 시나리오 그대로다. simulationId는 null. |
| execution.stop | 빈 객체 | PLAYING·PAUSED에서만. 앱의 중단과 같다. simulationId는 현재 실행. |

두 명령의 command.result는 course.save처럼 누적 로그에 쌓지 않고 보낸 소켓에만 보낸다. APPLIED는 준비를 시작했다(start)·중단을 요청했다(stop)는 뜻이고, 준비 실패는 실행 상태 FAILED와 message로 따로 보인다. 추가 거절 코드: `NOT_SIGNED_IN`(로그인한 계정 없음), `APP_RUN_ACTIVE`(본 앱 달리기 진행 중), `UNKNOWN_SCENARIO`. 실행 중 start는 `INVALID_STATE`다. 저장 공간 선택·반영 모드·되돌리기·러너 시작 값 편집은 웹 명령에 없다.

### 추가·변경 관찰

| type | payload 내용 |
| --- | --- |
| snapshot | 기존 필드에 storageMode(TEST/REFLECT), startState, origin(APP/WEB), comparison(ENABLED 또는 DISABLED와 reasons), judgement(없으면 null)를 더한다. |
| coaching.decision | 기존 필드에 phraseKey를 더한다. 판정의 coaching target이 phraseKey로 묶이기 때문이다. |
| execution.judged | ExecutionJudgement 전체. execution.finished 뒤에 한 번 온다. comparison=DISABLED면 status=NOT_COMPARED와 reasons. |

대시보드는 상태 카드에 저장 공간(REFLECT면 경고 색)과 판정 요약, 항목별 표와 최초 불일치를 보인다. 판정 표의 값은 결과 JSON을 그대로 보여 주며 웹에서 다시 계산하지 않는다.
