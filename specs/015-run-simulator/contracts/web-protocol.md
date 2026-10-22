# 웹↔앱 계약 1.0.0

로컬 HTTP + WebSocket JSON 계약이다. 전용 서버는 debug 앱에서 명시적으로 켠 동안만 존재한다. 이 계약의 명령은 시뮬레이터 입력·재생 제어·다음 코스 준비에 한정한다.

## 1. 접속·인증·수명

기기 listener는 127.0.0.1:18765, PC 기본 주소는 http://127.0.0.1:18765다. USB ADB forward만 사용하고 무선 디버깅은 끈다. PC의 listener도 loopback이어야 한다. 포트 충돌은 오류로 표시하고 다른 인터페이스에 자동 바인딩하지 않는다.

앱이 128비트 이상 난수 토큰을 표시한다. 브라우저가 POST /session에 token, clientId를 제출하면 앱이 접속 승인을 묻는다. 승인 전에는 데이터가 없다. 한 브라우저만 승인하며 새 브라우저로 바꾸려면 앱에서 기존 세션을 해제한다. 승인 응답은 메모리용 bearer와 WebSocket 1회용 ticket이다. WS 연결 첫 메시지 auth(ticket)를 5초 안에 보내야 한다. 인증 전에는 auth 외 메시지를 거절한다. 토큰과 ticket은 URL query·로그·localStorage에 넣지 않는다.

Host는 127.0.0.1:18765 또는 localhost:18765, Origin은 대응하는 http origin만 허용한다. Origin이 다른 브라우저 요청, 미인증 조회/조작은 거절한다. CORS wildcard를 열지 않는다. 활성화 종료·앱 종료는 서버/소켓 종료와 토큰 폐기다. 단순 브라우저 연결 끊김은 실행에 영향을 주지 않는다. 인증은 실제 시간 기준이며 시뮬레이터 pause 중에도 처리한다.

| 경로 | 용도 |
| --- | --- |
| GET /, /assets/* | 비밀 데이터 없는 정적 앱 shell·vendor. 경로 traversal 거절. |
| POST /session | 위 접속 승인·인증. |
| POST /session/ticket | bearer 인증 후 새 WS ticket 발급. |
| POST /courses/prepare | bearer 인증, requestId·expectedRevision·course 전체를 최대 16MiB로 수신. course.prepare와 같은 원자적 검증·응답. |
| GET /ws | WS upgrade. Origin 검사 및 첫 auth 필요. |
| GET /executions/{id}/snapshot | 현재 상태와 snapshotSequence. bearer 필수. |
| GET /executions/{id}/events?afterSequence=N&limit=L | 순서대로 누적 이벤트 페이지. 기본/최대 L=1000. |
| GET /executions/{id}/commands/{requestId} | 재접속 후 명령 결과 조회. UNKNOWN은 재실행 지시가 아님. |
| GET /executions/{id}/export | 적용 이력을 포함한 시나리오와 결과 다운로드. |

## 2. 공통 봉투와 순서

모든 WS 메시지는 protocolVersion=`1.0.0`, type, simulationId(준비 명령은 null), payload를 가진다. 웹 명령에는 requestId(클라이언트 UUID), expectedRevision을 추가한다. 앱 이벤트에는 sequence(1부터 증가), virtualAtMs(0 이상 정수), order(같은 가상 시각 내 적용 순서)를 추가한다. sequence는 전송 재시도에도 동일하며 클라이언트는 (simulationId,sequence)로 중복 제거한다. measuredAtMs·arrivedAtMs는 입력 payload에 별도 기록한다.

protocolVersion 불일치는 VERSION_UNSUPPORTED. requestId를 같은 payload로 중복 전송하면 원래 결과만 반환하고 다시 적용하지 않는다. 같은 ID의 다른 payload는 REQUEST_ID_CONFLICT. 새 연결에서 불확실한 요청을 자동 재전송하지 않고 결과를 조회한다. 프로세스 재시작 뒤 이전 실행으로 오는 명령은 STALE_EXECUTION이다.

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
| course.prepare | course 전체 객체 | READY 또는 실행 중 다음 코스 draft로 저장. 현재 실행은 불변. |
| course.save | draftId, draftRevision | 검증된 다음 실행 코스를 저장. |

US1에는 조회 기능만 제공하고 앱에서 배속·정지를 조작한다. 위 조작 API는 US2/US3 구현 단계에 맞춰 capabilities로 활성화한다. 비활성 명령은 FEATURE_UNAVAILABLE로 거절한다. 초기 러너 프로필 선택·시나리오 선택·새 실행 시작/중단은 앱에서 한다. RUN_COMMAND, 앱 시작/종료·스테이지/인터벌 선택·샘플 주입·화면 이동·강제 종료는 웹 명령 목록에 없다.

입력 명령 atMs 생략은 현재 가상 시각의 다음 적용 경계다. 과거 시각은 PAST_TIME, 끝 이후는 OUT_OF_RANGE. 즉시 입력 변경은 기존 샘플 시각 grid를 추가/삭제하지 않고 다음 샘플에 반영한다. 앱에서 실시간 조작하는 실행은 inputIntervalMs≤1000으로 제한하며 초과하면 준비 단계에서 거절한다. 긴 간격은 조작 없는 JVM 입력 검증에만 사용한다. PAUSED 입력은 QUEUED로 응답하고 실제 시각을 아직 확정하지 않는다. playback 명령은 가상 시간 정지 중에도 즉시 처리한다.

## 4. 적용·거절 응답

command.result에는 requestId, status(RECEIVED/QUEUED/APPLIED/REJECTED), receivedOrdinal, appliedAtMs/appliedOrder(null 가능), revision, noChange, errors를 넣는다. QUEUED는 적용 성공이 아니다. 적용되면 APPLIED 최종 응답과 로그를 추가한다. 실행 종료 전 미적용 요청은 REJECTED/EXECUTION_ENDED로 마감한다.

검증은 전체 명령을 대상으로 하며 일부 필드만 적용하지 않는다. errors는 {path,code,message} 배열이다. 코드: INVALID_VALUE, INVALID_STATE, PAST_TIME, OUT_OF_RANGE, REVISION_CONFLICT, UNKNOWN_OUTAGE, SIZE_LIMIT, FEATURE_UNAVAILABLE, BASELINE_MISMATCH, STALE_EXECUTION, UNAUTHORIZED, REQUEST_ID_CONFLICT. 예약 등록 APPLIED는 등록 성공을 뜻하며 실제 발생은 source.changed 이벤트로 따로 기록한다. 시나리오 내보내기는 실제 발생/적용 시각을 사용한다.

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

화면용 최신 상태·차트는 묶어서 실제 1초 이내 간격으로 그릴 수 있지만 입력/이벤트 로그는 버리지 않는다. 프레임 최대 1MiB, 업로드 명령의 전체 코스는 POST /courses/prepare로 최대 16MiB까지 받는다. WS 한도를 넘는 코스는 이 경로만 사용하며, 수신 중단/검증 실패 시 draft를 교체하지 않는다. 느린 브라우저는 WS를 끊고 cursor부터 다시 읽게 하며 실행은 계속한다. 보관 로그를 지웠거나 실행 ID가 다르면 RUN_NOT_FOUND를 반환하고 다른 실행으로 자동 연결하지 않는다.
## 7. revision과 대기 명령

실행 controlRevision은 준비 완료 때 0이다. 입력·재생 제어 명령을 성공적으로 접수해 APPLIED 또는 QUEUED로 확정할 때 1 증가한다. expectedRevision은 이 접수 시점 값과 같아야 한다. 자동 입력·예약 발생·대기 명령의 실제 적용은 revision을 다시 올리지 않는다. 대기 중에도 후속 명령은 직전 접수 응답의 revision을 사용한다. 재개 시 이미 접수한 순서로 적용하며 revision을 재검증하지 않는다. 실행 종료 등 상태 변화로 적용할 수 없으면 REJECTED로 마감하고 부분 적용하지 않는다.

코스에는 독립 draftRevision을 둔다. 첫 준비는 expectedRevision=0으로 새 draftId/revision=1을 만든다. 기존 draft 수정·저장은 해당 draftId와 revision을 보내며 성공 시 1 증가한다. course 명령의 expectedRevision은 draftRevision이고 실행 controlRevision과 무관하다. scenario revision은 내보내는 파일 내용 버전이며 이 둘과도 별개다.