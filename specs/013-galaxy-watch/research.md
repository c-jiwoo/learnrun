# Research: 갤럭시 워치·Health Connect 연동

기준일: 2026-10-21. 기존 001~007 코드와 013 명세를 기준으로 한 설계 결정이다. SDK 세부 버전과 초안 임계값은 구현·실기기 검증 때 다시 확인한다.

> (2026-11-16, S15P31E104-622) "워치만"(`RunMode.WATCH`) 러닝 방식과 US6(FR-021~FR-026·FR-036), 심박 구간·최대 심박 추정(FR-031), 프로필 워치 연결 여부(FR-004)를 없앴다. 러닝 방식은 휴대폰만·휴대폰+워치 두 가지이고, 휴대폰+워치에서는 휴대폰이 페이스 안내를 낼 때 워치가 빠름·느림·범위 안을 진동으로 함께 알린다(FR-037, 메시지 protocol 1.4 `WatchPaceCue`). 아래의 WATCH 준비 전달·워치 단독 기록·전송·워치 배터리 경고 설명은 이전 설계다. `RunMode.WATCH`는 이전 기록 읽기용으로만 남는다.

## 1. phone과 watch의 역할

- **Decision**: `PHONE_WATCH`는 phone의 006 엔진이 기록을 소유하고 watch는 심박·케이던스만 보낸다. `WATCH`는 watch가 독립 기록한 뒤 phone으로 완성 기록을 전송한다.
- **Rationale**: 현재 006에는 `WatchLiveData` 입력 port가 이미 있고, 001은 watch가 전달한 `runId`를 그대로 저장할 수 있다.
- **Alternatives considered**: 두 모드 모두 watch 엔진으로 통일하면 phone의 음성·피로 기능을 다시 구현해야 한다.

## 2. 기기 간 통신

- **Decision**: 공식 Wear OS Data Layer를 사용하고 용도별 경로와 버전을 둔다. 준비·명령은 단건 메시지, 연결 끊김에도 남아야 하는 준비·완료 기록은 영속 데이터, 실시간 샘플은 순서 번호가 있는 스트림으로 취급한다.
- **Rationale**: 연결 상태와 전달 보장 요구가 서로 다르다. 모든 데이터를 한 메시지 형식으로 처리하면 재전송과 중복 제거가 불명확해진다.
- **Alternatives considered**: 자체 Bluetooth 프로토콜은 페어링·재연결·백그라운드 전달을 직접 구현해야 한다.

## 3. 기록 식별자

- **Decision**: WATCH는 005가 `runId`를 한 번 발급해 `StartRequest.runId`와 004 `prepareStart`가 만든 `RunStartSnapshot.runId`에 같은 값을 넣는다. ID 누락·불일치, 스냅샷 누락, 스냅샷 날짜 불일치는 WATCH 시작을 막으며 013은 ID나 스냅샷을 자체 생성하지 않는다.
- **Rationale**: 현재 001은 `RunStartSnapshot`을 필수로 받고 시작 시각과 스냅샷 날짜 일치를 검증하며, 단계·예약·동의·체중을 반영한 스냅샷은 004 `prepareStart`만 만든다. watch가 이 규칙을 복제하거나 phone이 수신 시 다시 계산하면 시작 당시 조건이 달라진다.
- **Alternatives considered**: watch fallback ID 발급, 마지막 단계 기준값 캐시, 수신 시 phone 재계산은 기존 001·004 계약과 시작 조건 불변식을 깨므로 제외한다.

## 4. 005 선행 공용 계약

- **Decision**: `WatchStatusProvider.observe(): Flow<WatchStatus>`와 `WatchPrepSender.send(RunStartRequest, RunStartSnapshot)`를 `core:domain`에 먼저 제공하고, 결정적 Fake를 `core:fixtures`에 둔다.
- **Rationale**: 005가 실제 워치 없이 방식 잠금, 전달 성공·실패, draft 유지 정책을 구현할 수 있다.
- **Alternatives considered**: 005가 임시 타입을 소유하면 실제 013 adapter를 붙일 때 변환과 교체가 필요하다.

## 5. 연결 상태

- **Decision**: 런타임 상태는 `NOT_PAIRED`, `NO_PERMISSION`, `DISCONNECTED`, `CONNECTED`로 관리한다. `UserProfile.watchConnected`는 저장된 연결 이력일 뿐 현재 상태로 사용하지 않는다(이 프로필 값은 2026-11-16 없앴다, FR-004).
- **Rationale**: 앱 미설치, 권한 회수, 일시적 통신 단절을 Boolean 하나로 구분할 수 없다.
- **Alternatives considered**: 세부 플랫폼 객체를 domain에 노출하지 않는다.

## 6. 센서와 시각 보정

- **Decision**: watch의 공식 Health Services 운동 측정에서 심박·케이던스를 받고, 각 샘플에 watch 단조 시각과 순서 번호를 붙인다. 연결 시 왕복 시각 교환으로 phone 단조 시각 오프셋을 계산하고 run 시작 동안 고정한다.
- **Rationale**: 벽시계 변경과 자동 동기화 영향을 피하면서 006 위치점 시간축에 맞출 수 있다.
- **Alternatives considered**: `Instant.now()`만 교환하면 기기 시각 변경과 전송 지연을 분리할 수 없다.

## 7. 실시간 수집과 phone fallback

- **Decision**: 013 `WatchLiveDataSource`가 기존 006 `WatchLiveData`를 구현한다. watch 측정 시작 확인을 10초 안에 못 받으면 phone이 `PHONE` 모드로 전환하며, 늦게 도착한 해당 세션 watch 샘플은 실시간 기록에 섞지 않는다.
- **Rationale**: 006이 cadence 출처와 심박 저장을 이미 처리하고 있어 새 엔진 경로가 필요 없다.
- **Alternatives considered**: phone·watch 케이던스를 섞으면 출처와 기준선이 불안정해진다.

## 8. 연결 끊김과 심박 보충

- **Decision**: watch는 전송 확인 전까지 샘플을 로컬 버퍼에 보관하고 `(runId, seq)`로 재전송한다. phone은 watch 앱 값을 우선 병합하고, 그래도 빈 심박 구간만 Health Connect로 채운다. 케이던스는 Health Connect나 phone 센서로 보충하지 않는다. 현재 001의 `TrackingSupplement`에는 종료 기록의 심박 샘플 보충 계약이 없으므로 US3에서 해당 계약과 저장 구현을 먼저 확장한다.
- **Rationale**: FR-015~020의 출처 우선순위와 중복 방지를 직접 표현한다.
- **Alternatives considered**: 도착 순서대로 덮어쓰면 늦게 온 Health Connect 값이 watch 원본을 지울 수 있다.

## 9. Health Connect 체중

- **Decision**: 앱 시작 시 마지막 동기화 토큰 이후 체중을 읽고 원본 식별자·측정 시각으로 중복을 제거한다. 30kg 미만·200kg 초과는 버린다. 같은 날 직접 입력이 있으면 현재 체중 대표값으로 쓰지 않는 규칙은 011 `CurrentWeightPolicy`가 실행하고 013은 011 port에 원본만 넘긴다.
- **Rationale**: 원본 보존과 현재 프로필 우선순위가 서로 다른 요구다. 체중은 정보로만 수집하고 목표·스테이지 축으로 제공하지 않는다.
- **Alternatives considered**: 최신 값 하나만 저장하면 011 추이와 출처를 복구할 수 없다.

## 10. WATCH 기록 저장과 전송

(2026-11-16 폐기, S15P31E104-622)

- **Decision**: watch는 준비 snapshot, 경로, 심박·케이던스, pause·split·segment, 체크포인트, 전송 상태를 로컬에 저장한다. 완료 기록은 시작 순서대로 phone에 보내고 phone의 001 저장 성공 확인 뒤에만 삭제한다.
- **Rationale**: 연결이 없는 동안과 프로세스 종료 뒤에도 기록 유실 0건을 목표로 한다.
- **Alternatives considered**: 메모리 저장은 종료·배터리 방전 시 복구할 수 없다.

## 11. 워치 단독 규칙 재사용

(2026-11-16 폐기, S15P31E104-622)

- **Decision**: 거리·split·멈춤(판정 제외)·신호 불량·목표 달성 계산은 006의 순수 domain 규칙을 재사용하고, watch 화면과 저장 orchestration만 `wear`에서 구현한다. 측정·음성·메트로놈·맞바람·달리는 중 피로 안내는 WATCH에서 막는다.
- **Rationale**: phone과 watch 결과 기준이 달라지는 것을 막고 기능 범위를 지킨다.
- **Alternatives considered**: wear 전용 계산을 복제하면 규칙 변경 때 두 구현이 어긋난다.

## 12. 개인정보와 삭제

- **Decision**: 심박·체중은 001 동의 snapshot과 기존 동기화 정책을 따르고, watch 연결 해제는 과거 기록을 지우지 않는다. 탈퇴는 러닝 명령과 분리된 `DeleteAccountData` 요청으로 처리한다. phone은 계정·건강정보를 포함하지 않는 삭제 요청 ID와 대상 node·ACK 상태만 계정 DB 밖 기기 저장소에 보관해 재연결마다 재전송하고, watch는 준비 정보·버퍼·미전송 기록을 멱등 삭제한 뒤 ACK한다. watch 앱 제거 시에는 운영체제가 앱 로컬 데이터를 제거한다.
- **Rationale**: 연결 해제와 개인정보 삭제는 의미가 다르고, 오프라인 watch에는 일회성 메시지만으로 삭제를 보장할 수 없다. 삭제 tombstone을 계정 데이터와 함께 지우면 재연결 재시도도 사라진다.
- **Alternatives considered**: 연결 해제 시 과거 데이터를 삭제하면 사용자 기록이 예기치 않게 사라지고, runId가 필요한 일반 명령이나 메모리 대기열은 오프라인 삭제 요청을 잃는다.

## 13. PHONE_WATCH 식별자와 심박 보충 대상 보완 (D1·I10)

- **Decision**: PHONE_WATCH는 `PhoneWatchSessionBridge.confirm`이 ID를 확정하고 006이 시작 조건을 준비하는 실제 순서에 맞춘다. WATCH의 005 사전 발급 계약과 구분한다.
- **Decision**: 심박 도착 시점이 보장되지 않으므로 종료일 기준이나 전체 50건 제한으로 대상을 버리지 않는다. 한 페이지 50건의 keyset 탐색과 계정별 영속 대기 목록을 사용하고, 공백이 전부 메워졌거나 기록이 없을 때만 대기에서 지운다. Health Connect가 이미 지웠거나 읽기 권한 범위 밖인 데이터는 복원할 수 없으며 공백을 유지한다.
