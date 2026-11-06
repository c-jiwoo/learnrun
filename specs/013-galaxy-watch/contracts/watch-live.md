# Contract: PHONE_WATCH 실시간 수집

## 1. 기존 phone 입력 port

013은 006이 정의한 계약을 구현한다.

```kotlin
interface WatchLiveData {
    fun samples(runId: RunId): Flow<WatchLiveSample>
}
```

- `WatchLiveSample.elapsedRealtimeNanos`는 phone 단조 시각으로 보정된 값이다.
- `PHONE_WATCH`에서만 심박·케이던스를 방출한다.
- 같은 `(runId, seq)`는 한 번만 변환하며 run이 끝나면 Flow를 닫는다.
- 연결이 끊겨도 Flow 자체의 실패로 006 기록을 종료하지 않는다.

## 2. 수명주기 명령

phone은 `START_MEASUREMENT`, `PAUSE`, `RESUME`, `FINISH`를 `runId`와 `commandSeq`로 보낸다. watch는 같은 seq를 중복 적용하지 않고 처리 결과를 ACK한다.

- protocol 1.1의 시작 명령에는 선택적 `maxHeartRateBpm: Int?`를 추가한다. phone은 프로필 생년과 현재 기기 연도로 `HeartRatePolicy`의 220−나이를 계산하며 생년이 없으면 기존 기본값 190을 보낸다. 생년 원본은 전송하지 않는다.
- 구버전 phone이 최대값을 생략하면 watch는 게이지를 비운다. 구버전 watch는 새 필드를 무시하고 기존 측정을 계속한다. 양수 아닌 최대값은 명령 검증에서 거절한다.
- 최대값은 새 시작 때만 교체하고 중복·거절된 명령은 표시 기준을 바꾸지 않는다. 워치는 최신 유효·신뢰 가능 심박으로 비율을 계산하고 0~1로 제한한다. 결측·만료 값은 링을 채우지 않는다. 최대값은 측정·기록·과강도 판정 기준을 변경하지 않는 표시용 값이다.

- 006은 PHONE_WATCH 기록을 만들기 전에 013 `WatchMeasurementStarter.confirm`을 부른다. 013은 runId를 미리 발급하고 시각 보정·시작 명령을 보낸 뒤 ACK를 기다린다.
- 시작 ACK가 10초 안에 없으면 같은 runId로 방식만 `PHONE`(위치는 프로필 기본값, 없으면 `POCKET`)으로 바꾼 요청을 돌려주고, 006은 그 요청으로 기록을 만들고 한 번 안내한다. 001 start 영역은 처음 저장한 뒤 바꾸지 않는다.
- 전환한 run은 실시간 수신을 열지 않아 늦게 도착한 watch 샘플을 저장하지 않는다. 늦게 측정을 시작한 watch에는 `FINISH`를 보낸다.
- 일시정지·재개는 사용자가 직접 누른 것(`PauseKind.MANUAL`)만 전달한다. 멈춤(판정 제외)은 워치 측정을 멈추지 않는다(2026-11-06 자동 일시정지 제거. 준비 값의 `autoPause`도 없다).
- 종료 의도(`Finishing`)가 나오면 phone 저장 성공과 무관하게 `FINISH`로 워치 획득을 멈춘다. 이미 받은 값·미확인 packet은 보존하고, `Finished`는 저장 성공 뒤에만 낸다. 종료 저장 재시도나 재접속 뒤 같은 종료 의도를 전달해도 안전해야 한다.
- 워치 확인 뒤 006이 기록을 만들지 못하거나 확인이 취소되면 `WatchMeasurementStarter.abort`로 워치에 `FINISH`를 보내고 수신을 닫는다.
- 앱을 다시 띄워 이어 가는 run은 `reattach`로 시각 보정을 새로 하고 수신을 연다. 이어 가지 않고 닫는 run은 `abort`한다. 이전 실행의 run에 보내는 명령 번호는 phone 단조 시각(ms)보다 크게 해 워치가 지난 번호로 거절하지 않게 한다.
- 워치는 받은 메시지를 도착 순서대로 하나씩 처리한다.
- pause 구간의 심박은 시각을 유지해 전달하고, pause 판정은 006 기록을 따른다.

## 3. 시각 동기화

- 연결 시 phone 송신·watch 수신·watch 송신·phone 수신 단조 시각을 교환한다.
- 왕복 지연의 절반을 이용해 offset을 계산하고 run 동안 고정한다.
- 보정 결과가 SC-003의 2초 기준을 벗어나면 해당 샘플을 진단에 남기되 원본 시각은 보존한다.

## 4. 신뢰와 출처

- 0 이하 심박은 결측·측정 실패로 비우고, 양수 중 1~29·231 이상 또는 센서 신뢰 불가 값은 `trusted=false`로 보존한다(001 bpm >0). 심박이 비어도 packet seq·케이던스·저장 확인 후 ACK 처리는 이어 간다.
- PHONE_WATCH 케이던스 출처는 항상 WATCH이며 phone 걸음 센서와 섞지 않는다.
- 10초보다 넓은 심박 간격 표시는 저장된 기록을 기준으로 계산한다.

## 5. packet 보관과 누적 ACK

- watch는 미확인 packet을 파일에 보관하고 `WatchPacketAck(runId, throughSeq)`를 받은 뒤에만 그 seq까지 삭제한다. 개수·시간 제한으로 미확인 seq를 버리지 않는다.
- phone은 종료 기록에 심박을 저장하거나 기존 표본과 겹쳐 추가가 필요 없음을 확인한 뒤 누적 ACK한다. 진행 중 기록·시각 보정값 누락·저장 실패 때는 ACK하지 않아 watch 원본으로 복구할 수 있다.
- 재전송과 Health Connect 보충은 같은 writer에서 최신 기록을 읽고 병합·저장한다. 다른 쓰기와 경합하면 최신 기록으로 다시 시도한다.
- watch는 재전송을 제한된 묶음으로 나눠 종료 후에도 주기적으로 시도한다. packet ACK 수신 자체는 재전송을 유발하지 않는다.
- 묶음 안에서는 run별 packet을 번갈아 보내고, run 개수가 묶음 크기보다 많으면 다음 묶음에서 차례를 이어 간다. 아직 ACK할 수 없는 run이 다른 run의 복구를 막지 않으며, 해당 run의 원본은 ACK 전까지 보존한다.
