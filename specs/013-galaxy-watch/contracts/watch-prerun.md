# Contract: 005 러닝 준비와 013 워치 경계

> (2026-11-16, S15P31E104-622) "워치만"(`RunMode.WATCH`) 러닝 방식을 없앴다. 아래의 WATCH·워치만·`SendToWatch`·워치 준비 전달 관련 내용은 이전 설계이며 새 러닝에는 쓰지 않는다. 러닝 방식은 PHONE·PHONE_WATCH 두 가지다.

## 1. 워치 상태

```kotlin
enum class WatchStatus {
    CONNECTED,
    NO_PERMISSION,
    DISCONNECTED,
    NOT_PAIRED,
}

interface WatchStatusProvider {
    fun observe(): Flow<WatchStatus>
    fun observeBatteryPercent(): Flow<Int?> = flowOf(null)
}
```

- `observe()`는 구독 시점의 최신 상태와 이후 변경을 제공한다.
- `observeBatteryPercent()`는 선택한 연결 워치가 마지막으로 보고한 0~100 잔량을 제공한다. 연결 끊김·미보고·잘못된 값은 null이며 0%로 바꾸지 않는다.
- 상태 DataItem `/learnrun/watch/status`에 선택 키 `batteryPercent: Int`를 추가한다. 구형 워치의 키 누락은 허용하고 기존 명령 메시지 버전은 유지한다. 워치는 화면 복귀·권한 변경 때 상태를 올린다. 배터리 방송은 첫 sticky 수신과 유효 잔량 변경 때만 상태를 올린다.
- 워치의 일시적인 잔량 조회 실패·범위 밖 값은 현재 프로세스의 마지막 유효 잔량을 유지한다. 유효값을 한 번도 얻지 못했다면 키를 생략한다. Application과 Activity는 같은 발행 인스턴스를 사용하며, 프로세스 재시작 후에는 이전 프로세스의 잔량을 복원하지 않는다.
- (2026-11-16 폐기: "워치만" 선택이 없어 이 안내도 없다.) 005의 WATCH 선택에서만 20% 미만이면 “워치 배터리가 부족해요”를 표시한다. 시작을 차단하지 않으며 PHONE·PHONE_WATCH와 알 수 없는 잔량에서는 이 안내를 표시하지 않는다. 잔량은 마지막 보고값이며 지속적인 통신이나 실시간 갱신을 보장하지 않는다.
- 005는 이 상태로 `PHONE_WATCH`의 선택 가능 여부와 잠금 문구를 결정한다(`WATCH`는 2026-11-16 폐기).
- (2026-11-16 삭제, FR-004) 001 프로필 `watchConnected`는 저장하지 않는다. 연결 상태는 이 Flow만 본다.
- 실제 기기 탐색, 앱 설치 확인, 권한 조회는 후속 013 adapter 책임이다.

## 2. WATCH 준비 전달

```kotlin
interface WatchPrepSender {
    suspend fun send(
        request: RunStartRequest,
        snapshot: RunStartSnapshot,
    ): DomainResult<Unit>
}
```

- `request`는 005가 최종 조립한 006 시작 요청이다.
- `snapshot`은 005가 `StageRepository.prepareStart(request.start)`로 얻은 준비 완료 값이다.
- 005는 sender를 호출하기 전에 `runId`를 한 번 발급해 `request.start.runId`와 `snapshot.runId`에 같은 값으로 넣어야 한다. `request.start.runId`가 null이거나 두 값이 다르면 호출 전 계약 위반이며, 013은 이를 자체 보완하지 않고 시작을 막는다.
- 정상 전달에서 013은 전달받은 `runId`를 워치 보관 기록에 그대로 사용한다. 이후 001도 같은 식별자로 기록을 저장한다.
- 날짜를 별도 인자로 받지 않는다. `snapshot.localDate`, `zoneId`, `belongingWeek`가 기준이다.
- 성공은 워치 쪽이 준비 정보를 인수해 보관할 수 있게 된 상태를 뜻한다. 실제 러닝 시작 완료를 뜻하지 않는다.
- `DomainResult.Failure`이면 005는 draft를 유지하고 기본 러닝 방식을 갱신하지 않는다.
- 실제 Wear OS 전송과 재시도 정책은 후속 013 adapter에서 정한다.
- 모든 WATCH 시작은 이 sender로 전달한 오늘의 유효한 request·snapshot을 사용한다. 준비값이 없거나 오래됐거나 이미 그 `runId`로 시작했으면 워치 시작을 막고 휴대폰에서 다시 준비하도록 안내하며, 013은 `runId`나 snapshot을 자체 생성하지 않는다.
- 준비 취소(S15P31E104-598, 프로토콜 1.3): 휴대폰에서 워치 연결 의도가 꺼지면(설정 "연결 해제") `WatchPrepCancel(runId = null)`을 한 번 보낸다. 워치는 달리는 중·휴대폰+워치 측정 중이 아니면 보관한 준비값을 지우고 대기 화면으로 돌아간다. `runId`가 있으면 그 준비일 때만 지운다. ACK·재시도는 없고, 1.2 워치는 모르는 종류라 버린다. "워치로 보내기" 뒤 휴대폰에서 홈으로 나가는 것은 워치만 러닝의 정상 흐름이라 보내지 않는다.

## 3. 기존 계약과의 관계

| 소유 spec | 계약 | 013 사용 방식 |
| --- | --- | --- |
| 001 | `StartRequest`, `RunStartSnapshot`, `DomainResult` | WATCH는 005, PHONE_WATCH는 시작 확인 단계에서 확정한 `runId`를 그대로 재사용 |
| 004 | `StageRepository.prepareStart` | 005가 먼저 호출하고 결과 snapshot을 전달 |
| 005 | `PreRunStartRequestFactory`, `SendToWatch` | WATCH `runId` 사전 발급, 요청·snapshot 조립과 전달 순서 소유 |
| 006 | `RunStartRequest` | 정책 입력까지 포함한 최종 요청 wrapper 재사용 |

## 4. Fake 검증 계약

- 상태 Fake는 초기 상태와 임의 상태 전환을 지원한다.
- sender Fake는 호출 순서와 각 호출의 요청·snapshot을 조회할 수 있다.
- sender Fake는 다음 결과를 성공 또는 임의 `DomainResult.Failure`로 설정할 수 있다.
- Fake에는 시간 지연, 실제 연결, 직렬화, 재시도를 넣지 않는다.

## 5. PHONE_WATCH 시작 확인

- 005는 선택한 방식의 `RunStartRequest`를 006 시작 흐름으로 넘긴다. 이 단계의 `runId`는 null일 수 있다.
- 휴대폰의 013 `PhoneWatchSessionBridge.confirm`은 요청 ID가 있으면 유지하고, 없으면 워치 시작 명령 전에 한 번 발급한다. 확정한 ID를 `WatchStartDecision.request`로 006에 반환한다.
- 006은 이 ID로 004 시작 조건을 준비하고 001에 저장한다. 워치 확인 실패로 PHONE으로 전환해도 ID를 유지한다.
- 2절의 사전 발급·완료 snapshot 검증·누락 시 시작 차단은 WATCH 준비 전달에 적용한다. PHONE_WATCH가 WATCH 준비 snapshot을 생성하거나 재사용하지 않는다.
