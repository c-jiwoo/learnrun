# Quickstart: 갤럭시 워치·Health Connect 검증

2026-11-07 여정 연동(T054~T061)의 자동 검증 결과는 [verification.md](verification.md)를 참고한다. 실기기 완료 여부는 [field-test-results.md](field-test-results.md)에서 관리한다.

> (2026-11-16, S15P31E104-622) "워치만"(`RunMode.WATCH`) 러닝 방식과 US6(FR-021~FR-026·FR-036), 심박 구간·최대 심박 추정(FR-031), 프로필 워치 연결 여부(FR-004)를 없앴다. 러닝 방식은 휴대폰만·휴대폰+워치 두 가지이고, 휴대폰+워치에서는 휴대폰이 페이스 안내를 낼 때 워치가 빠름·느림·범위 안을 진동으로 함께 알린다(FR-037, 메시지 protocol 1.4 `WatchPaceCue`). 아래의 WATCH 준비 전달·워치 단독 기록·전송·워치 배터리 경고 설명은 이전 설계다. `RunMode.WATCH`는 이전 기록 읽기용으로만 남는다.

## 1. 공통 계약과 Fake

실기기 없이 먼저 검증한다.

```powershell
cd android
.\gradlew.bat :core:domain:test :core:fixtures:test
```

확인 항목:

- `WatchStatusProvider`가 초기 상태와 네 상태 전이를 방출한다.
- (2026-11-16 삭제) `WatchPrepSender` 준비 전달과 WATCH 시작 차단 확인은 "워치만" 폐기로 하지 않는다.

## 2. User Story별 자동 검증

| Story | 시나리오 | 기대 결과 |
| --- | --- | --- |
| US1 | 미페어링 → 앱 설치 → 권한 거절 → 권한 허용 → 통신 단절 → 연결 해제 | 상태가 `NOT_PAIRED` → `NO_PERMISSION` → `CONNECTED` → `DISCONNECTED` → `NOT_PAIRED`로 바뀜. 지원 워치가 페어링되고 앱이 깔려 있으면 따로 연결하지 않아도 `CONNECTED`(2026-11-14 자동 연결). 프로필 연결 여부는 저장하지 않음(2026-11-16 FR-004 삭제) |
| US2 | PHONE_WATCH 10분 실시간 표본 | 심박·케이던스가 5초 안에 006으로 들어오고 시각 오차 2초 이내, 케이던스 출처 WATCH, 비정상·드문 심박이 정책대로 계산됨(zone 경계는 2026-11-16 FR-031 삭제) |
| US3 | 3분 연결 단절 뒤 재연결, 남은 공백에 Health Connect 심박 제공 | watch 재전송 우선 병합, 남은 심박만 Health Connect로 보충, 케이던스 공백 유지 |
| US4 | 어제·오늘 체중과 같은 날 직접 입력 제공 | 원본 중복 없이 추이에 반영하고 현재 체중은 직접 입력 우선 |
| US5 | 달리는 중 watch 전원 끄기·권한 회수 | phone 기록은 계속되고 안내는 한 번, 채우지 못한 심박 구간은 끊김으로 남음 |
| 페이스 진동(FR-037) | PHONE_WATCH에서 휴대폰이 빠름·느림·범위 안 음성 안내를 냄, 중간에 워치 연결 끊김 | 안내마다 워치가 종류별 진동을 한 번 울림. 다른 `runId`의 신호는 버림. 끊긴 동안은 진동 없이 음성만 |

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

1. 지원 워치 페어링·워치 앱 설치 뒤 따로 연결하지 않아도 설정과 005 시작 화면에 "연결됨" 또는 "권한 없음"이 보이는지 확인한다(SC-001, 2026-11-16 개정).
2. PHONE_WATCH 10분 동안 전송 지연과 시각 오차를 기록한다.
3. 중간에 연결을 3분 끊고 재연결해 누락·중복 여부를 확인한다.
4. Health Connect 심박과 체중을 넣고 보충·중복 제거·직접 입력 우선순위·앱 실행 후 10초 이내 반영을 확인한다.
5. 외부 동의가 없는 상태에서 심박·체중이 외부 전달 경계로 넘어가지 않는지 확인한다.
6. 워치를 오프라인으로 둔 채 계정을 삭제하고, 재연결 뒤 삭제 요청 재전송·멱등 삭제·ACK와 tombstone 제거를 확인한다.
7. PHONE_WATCH로 달리며 휴대폰 페이스 안내마다 워치가 빠름·느림·범위 안 진동을 울리는지 확인한다(FR-037).

(2026-11-16 삭제, S15P31E104-622: WATCH 400m 트랙 5바퀴·60분 배터리 확인은 "워치만" 폐기로 하지 않는다.)

## 4. 완료 조건

- 자동 테스트가 모두 통과한다.
- 워치가 없거나 연결이 끊겨도 PHONE 러닝 기능이 실패하지 않는다.
- 오프라인 탈퇴 요청이 watch ACK까지 유지되고 재연결 뒤 완료된다.
- SC-001~SC-007 측정 결과를 `specs/013-galaxy-watch/field-test-results.md`에 기록한다(SC-008~SC-010은 2026-11-16 삭제).
