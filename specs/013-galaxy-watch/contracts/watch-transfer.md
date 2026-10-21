# Contract: WATCH 준비·기록 전송

## 1. 준비 수신

- phone은 [watch-prerun.md](watch-prerun.md)의 요청과 snapshot을 하나의 versioned envelope로 보낸다.
- watch는 mode, 종류, 날짜, protocol version, `request.start.runId == snapshot.runId`를 확인한 뒤 원자적으로 저장한다.
- 정상 envelope의 ID 누락·불일치는 FR-036 fallback으로 바꾸지 않고 거절한다.

## 2. fallback 시작

- 오늘의 유효한 준비 정보가 없을 때만 현재 단계 기록 유지를 제안한다.
- 기록 도전·인터벌·낮은 단계·첫 측정·재측정은 제안하지 않는다.
- 사용자가 유지 달리기를 시작하면 013이 새 `runId`를 한 번 발급해 snapshot과 워치 저장 기록에 고정한다.

## 3. 완료 기록

watch가 phone으로 보내는 기록은 다음을 포함한다.

- `runId`, `RunStartSnapshot`, 종류·목표·mode=`WATCH`
- 시작·종료 시각, 경로, 거리, split, pause, segment
- 심박·케이던스 시계열과 출처
- tracking rule version과 완료 상태

phone은 001 `RunRepository.start`에 같은 `runId`와 snapshot을 넘기고 tracking을 저장한 뒤 `CompletionOrigin.WATCH_TRANSFER`로 완료한다. 같은 ID를 다시 받으면 새 기록을 만들지 않고 이미 반영한 영역·seq를 중복 적용하지 않는다.

## 4. 전송 순서와 삭제

- 미전송 기록이 여러 개면 시작 시각 오름차순으로 전송한다.
- phone 저장 성공 ACK 전에는 watch 원본을 삭제하지 않는다.
- 실패하면 지수 backoff로 다시 시도하되 사용자가 watch 요약을 계속 볼 수 있어야 한다.
- phone 저장 성공 뒤 watch는 해당 기록과 버퍼를 삭제한다.

## 5. 후처리

phone 저장 뒤 008 피로, 009 GAP·통과 판정, 004 주간 진행, 012 연속 기록을 snapshot의 소속 주 기준으로 실행한다. 복구 화면이나 측정 후 선택이 대기 중이면 그것을 먼저 보여 준 뒤 WATCH 결과를 연다.
