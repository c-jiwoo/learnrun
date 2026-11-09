# Quickstart: 갤럭시 워치·Health Connect 검증

2026-11-07 여정 연동(T054~T061)의 자동 검증 결과는 [verification.md](verification.md)를 참고한다. 실기기 완료 여부는 [field-test-results.md](field-test-results.md)에서 관리한다.

## 1. 공통 계약과 Fake

실기기 없이 먼저 검증한다.

```powershell
cd android
.\gradlew.bat :core:domain:test :core:fixtures:test
```

확인 항목:

- `WatchStatusProvider`가 초기 상태와 네 상태 전이를 방출한다.
- `WatchPrepSender`가 정상 요청과 snapshot의 동일 `runId`를 보존한다.
- 전달 성공·실패를 Fake로 재현할 수 있다.
- 정상 요청의 ID·snapshot 누락, ID 불일치, 시작일 불일치를 자체 보완하지 않고 WATCH 시작을 막는다.

## 2. User Story별 자동 검증

| Story | 시나리오 | 기대 결과 |
| --- | --- | --- |
| US1 | 미페어링 → 앱 설치 → 권한 거절 → 권한 허용 → 통신 단절 → 연결 해제 | 상태가 `NOT_PAIRED` → `NO_PERMISSION` → `CONNECTED` → `DISCONNECTED` → `NOT_PAIRED`로 바뀌고 프로필 연결 이력이 갱신됨 |
| US2 | PHONE_WATCH 10분 실시간 표본 | 심박·케이던스가 5초 안에 006으로 들어오고 시각 오차 2초 이내, 케이던스 출처 WATCH, 비정상·드문 심박과 zone 경계가 정책대로 계산됨 |
| US3 | 3분 연결 단절 뒤 재연결, 남은 공백에 Health Connect 심박 제공 | watch 재전송 우선 병합, 남은 심박만 Health Connect로 보충, 케이던스 공백 유지 |
| US4 | 어제·오늘 체중과 같은 날 직접 입력 제공 | 원본 중복 없이 추이에 반영하고 현재 체중은 직접 입력 우선 |
| US5 | 달리는 중 watch 전원 끄기·권한 회수 | phone 기록은 계속되고 안내는 한 번, 채우지 못한 심박 구간은 끊김으로 남음 |
| US6 | WATCH 400m×5바퀴, 전송 실패 후 재연결 | watch에 기록 유지, 005가 발급한 같은 runId로 phone 001에 한 건 저장, 전송 성공 뒤 watch 원본 삭제 |

모듈이 구현된 뒤 관련 테스트를 실행한다.

```powershell
cd android
.\gradlew.bat testFakeDebugUnitTest
.\gradlew.bat :wear:testFakeDebugUnitTest
```

## 3. 에뮬레이터·실기기 검증

필요 환경:

- Android phone 또는 에뮬레이터
- 갤럭시 워치4 이후 Wear OS 기기 또는 paired Wear OS 에뮬레이터
- phone과 watch의 같은 build flavor
- Health Connect 테스트 데이터 입력 환경

검증 순서:

1. 3분 안에 앱 설치·권한·연결이 완료되는지 확인한다.
2. PHONE_WATCH 10분 동안 전송 지연과 시각 오차를 기록한다.
3. 중간에 연결을 3분 끊고 재연결해 누락·중복 여부를 확인한다.
4. Health Connect 심박과 체중을 넣고 보충·중복 제거·직접 입력 우선순위·앱 실행 후 10초 이내 반영을 확인한다.
5. 외부 동의가 없는 상태에서 심박·체중이 외부 전달 경계로 넘어가지 않는지 확인한다.
6. 워치를 오프라인으로 둔 채 계정을 삭제하고, 재연결 뒤 삭제 요청 재전송·멱등 삭제·ACK와 tombstone 제거를 확인한다.
7. WATCH로 400m 트랙 5바퀴를 달려 거리 오차 ±3%, 복구, 전송 후 동일 runId 저장을 확인한다.
8. WATCH 60분의 배터리 소모가 40% 이하인지 확인한다.

## 4. 완료 조건

- 자동 테스트가 모두 통과한다.
- 워치가 없거나 연결이 끊겨도 PHONE 러닝 기능이 실패하지 않는다.
- 유효한 005 handoff가 없는 WATCH 시작은 차단되고 013이 ID·snapshot을 자체 생성하지 않는다.
- 오프라인 탈퇴 요청이 watch ACK까지 유지되고 재연결 뒤 완료된다.
- 미전송 WATCH 기록이 phone ACK 전까지 유실되지 않는다.
- SC-001~SC-010 측정 결과를 `specs/013-galaxy-watch/field-test-results.md`에 기록한다.
