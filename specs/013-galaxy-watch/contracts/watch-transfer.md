# Contract: WATCH 준비·기록 전송

> (2026-11-16 폐기, S15P31E104-622) "워치만" 러닝 방식을 없애 이 계약 전체를 더 쓰지 않는다. 탈퇴 요청(`DeleteAccountData`) 규칙만 유효하다. 메시지 protocol 1.4는 준비값·준비 취소·종료 기록 메시지를 지웠다. 저장된 예전 `mode=WATCH` 기록은 다른 기록처럼 읽는다.

## 1. 준비 수신

- phone은 [watch-prerun.md](watch-prerun.md)의 요청과 snapshot을 하나의 versioned envelope로 보낸다.
- watch는 mode, 종류, 날짜, protocol version, `request.start.runId == snapshot.runId`를 확인한 뒤 원자적으로 저장한다.
- 정상 envelope의 ID 누락·불일치는 다른 시작 경로로 바꾸지 않고 거절한다.
- `snapshot`과 요청 안의 선택적 `startSnapshot`에 `journeyId`·`journeyKind`·`stageRuleVersion`을 함께 보존한다. 두 snapshot의 여정이 다르거나 여정 식별자·종류 중 하나만 있으면 거절한다. 이 필드가 없는 이전 준비값은 null로 읽고 기존 축 기준으로 처리한다.

## 2. 유효하지 않은 준비 처리

- 오늘의 유효한 request·snapshot이 없으면 WATCH 시작을 막고 휴대폰 시작 화면에서 다시 준비하도록 안내한다.
- request와 snapshot의 `runId`가 없거나 다르거나, snapshot 날짜가 watch 시작 시각을 snapshot의 `zoneId`로 바꾼 날짜와 다르면 저장·시작하지 않는다.
- 013은 스테이지·목표·선택 가능 범위·`runId`·snapshot을 자체 생성하거나 수신 시점에 다시 계산하지 않는다.

## 3. 완료 기록

watch가 phone으로 보내는 기록은 다음을 포함한다.

- `runId`, `RunStartSnapshot`, 종류·목표·mode=`WATCH`
- 시작·종료 시각, 경로, 거리, split, pause, segment
- 심박·케이던스 시계열과 출처
- tracking rule version과 완료 상태
- 거리 버티기의 `maxContinuousDistanceMeters`. 총 거리로 대체하지 않으며 체크포인트에도 현재·최장 연속 거리를 보관한다. 멈춤 판정 대기 중 거리는 이동 확인 전까지 반영하지 않고, 속도 결측 상태에서는 각 표본이 `stopHoldMs`(현재 5초)를 넘으면 폐기한다.

phone은 001 `RunRepository.start`에 같은 `runId`와 snapshot을 넘기고 tracking을 저장한 뒤 `CompletionOrigin.WATCH_TRANSFER`로 완료한다. 같은 ID를 다시 받으면 새 기록을 만들지 않고 이미 반영한 영역·seq를 중복 적용하지 않는다.

## 4. 전송 순서와 삭제

- 미전송 기록이 여러 개면 시작 시각 오름차순으로 전송한다.
- phone 저장 성공 ACK 전에는 watch 원본을 삭제하지 않는다.
- 실패하면 지수 backoff로 다시 시도하되 사용자가 watch 요약을 계속 볼 수 있어야 한다.
- phone 저장 성공 뒤 watch는 해당 기록과 버퍼를 삭제한다.

## 5. 후처리

phone 저장 뒤 008 피로, 009 GAP·통과 판정, 004 주간 진행, 012 연속 기록을 snapshot의 소속 주 기준으로 실행한다. 복구 화면이나 측정 후 선택이 대기 중이면 그것을 먼저 보여 준 뒤 WATCH 결과를 연다.

늘리기의 고정 시간 안 거리는 워치가 계산하거나 전송하지 않는다. 013이 001 저장을 끝낸 뒤 009 종료 처리에 넘기며, 009 구현 전에는 report가 없는 상태를 유지한다. 결과 화면의 "계산 중" 표시와 한 번만 계산하는 처리는 009 T117·T126의 책임이다.

## 6. 탈퇴

- 탈퇴는 run 제어 명령과 분리된 `DeleteAccountData(deletionRequestId, protocolVersion)`로 보낸다. `runId`와 `commandSeq`를 요구하지 않는다.
- phone은 삭제 요청 ID, 대상 watch node, 전송 상태, 다음 재시도 시각만 사용자 데이터와 분리된 기기 저장소에 보관한다. 계정 식별자·심박·체중은 tombstone에 넣지 않는다.
- watch가 오프라인이면 phone은 요청을 `PENDING`으로 유지하고 재연결마다 같은 ID로 다시 보낸다.
- phone 앱 프로세스가 종료돼 있어도 `PENDING`이 남아 있는 동안은 주기 작업(15분)으로 같은 ID를 다시 보낸다. 남은 요청이 없으면 주기 작업을 끈다.
- watch는 같은 요청을 여러 번 받아도 준비 정보, 실시간 버퍼, 미전송 기록을 모두 삭제한 상태로 만든 뒤 같은 ID를 ACK한다.
- phone은 ACK를 받은 뒤에만 tombstone을 삭제한다. watch 앱을 제거한 경우에는 운영체제가 앱 sandbox의 로컬 데이터를 제거한 것으로 본다.
