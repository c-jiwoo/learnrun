# Data Model: 갤럭시 워치·Health Connect 연동

> (2026-11-16, S15P31E104-622) "워치만"(`RunMode.WATCH`) 러닝 방식과 US6(FR-021~FR-026·FR-036), 심박 구간·최대 심박 추정(FR-031), 프로필 워치 연결 여부(FR-004)를 없앴다. 러닝 방식은 휴대폰만·휴대폰+워치 두 가지이고, 휴대폰+워치에서는 휴대폰이 페이스 안내를 낼 때 워치가 빠름·느림·범위 안을 진동으로 함께 알린다(FR-037, 메시지 protocol 1.4 `WatchPaceCue`). 아래의 WATCH 준비 전달·워치 단독 기록·전송·워치 배터리 경고 설명은 이전 설계다. `RunMode.WATCH`는 이전 기록 읽기용으로만 남는다.

## 1. WatchStatus

005와 설정 화면이 구독하는 현재 런타임 상태다. 001 프로필의 `watchConnected`는 2026-11-16 없앴다(FR-004).

| 값 | 의미 |
| --- | --- |
| `NOT_PAIRED` | 지원 워치가 페어링되지 않음 |
| `NO_PERMISSION` | 워치를 찾았지만 측정 권한이 없음 |
| `DISCONNECTED` | 등록된 워치와 현재 통신할 수 없음 |
| `CONNECTED` | 지원 워치 앱과 측정 권한을 사용할 수 있음 |

`CONNECTED`일 때만 `PHONE_WATCH`를 선택할 수 있다(`WATCH`는 2026-11-16 폐기).

## 2. WatchCapabilities

| 필드 | 의미 |
| --- | --- |
| `nodeId` | 현재 선택한 Data Layer node 식별자 |
| `model` | 워치 모델 정보 |
| `supported` | 갤럭시 워치4 이후 Wear OS 지원 여부 |
| `appInstalled` | 워치 앱 설치 여부 |
| `exercisePermission` | 운동·심박 측정 권한 상태 |
| `healthConnectHeartRate` | phone의 Health Connect 심박 읽기 권한 |
| `healthConnectWeight` | phone의 Health Connect 체중 읽기 권한 |
| `lastConnectedAt` | 마지막 연결 시각 |
| `batteryPercent` | 선택한 워치가 마지막으로 보고한 배터리 잔량(0~100), 미보고·알 수 없음은 null. 이 값을 쓰던 "워치만" 배터리 경고는 2026-11-16 없앴다 |

두 개 이상이면 마지막으로 연결한 지원 워치를 활성 node로 사용한다.

## 3. WatchPrepEnvelope

(2026-11-16 폐기, S15P31E104-622: 워치 준비 전달이 없다. 아래는 이전 설계다.)

새 시작 모델을 만들지 않고 기존 타입을 감싼 전송 단위다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `protocolVersion` | String | phone·watch 호환성 확인 |
| `request` | 006 `RunStartRequest` | 005가 최종 조립한 요청 |
| `snapshot` | 001 `RunStartSnapshot` | 004 준비 규칙을 통과한 고정값 |
| `sentAt` | Instant | 전달 진단용 |

### 불변식

- 정상 전달에서는 `request.start.mode == WATCH`다.
- `request.start.runId`는 null이 아니고 `snapshot.runId`와 같다.
- snapshot 날짜·시간대·소속 주를 별도 값으로 다시 계산하지 않는다.
- ID가 없거나 다르면 watch는 저장·시작하지 않는다.
- 첫 측정·재측정 요청은 WATCH 준비로 보내지 않는다.
- snapshot의 `journeyId`·`journeyKind`·`stageRuleVersion`과 목표의 시간·거리·목표 기록을 그대로 직렬화한다. 여정 없는 이전 payload는 null을 유지한다.

## 4. WatchLivePacket

| 필드 | 의미 |
| --- | --- |
| `runId` | phone에서 진행 중인 기록 ID |
| `seq` | run 안에서 증가하는 패킷 순서 |
| `watchElapsedRealtimeNanos` | watch 단조 시각 |
| `cadenceSpm` | 케이던스, 없으면 null |
| `heartRateBpm` | 심박, 없으면 null |
| `trusted` | 30~230bpm 범위와 센서 신뢰 상태 |

phone은 연결 시 계산한 시각 오프셋으로 기존 `WatchLiveSample.elapsedRealtimeNanos`에 맞춘다. 같은 `(runId, seq)`는 한 번만 반영한다.

## 5. WatchRunCommand

| 값 | 의미 |
| --- | --- |
| `START_MEASUREMENT` | PHONE_WATCH 측정 시작 |
| `PAUSE` | phone 일시정지 반영 |
| `RESUME` | phone 재개 반영 |
| `FINISH` | phone 종료 반영 |

각 명령은 `runId`, 증가하는 `commandSeq`, protocol version을 가진다. watch는 같은 명령을 중복 적용하지 않는다.

protocol 1.4(2026-11-16, S15P31E104-622)는 준비값·준비 취소·계정 상태·종료 기록 메시지를 지우고 `WatchPaceCue(runId, kind = FAST | SLOW | IN_RANGE)`를 더했다. 휴대폰+워치에서 휴대폰이 페이스 음성 안내를 실제로 재생한 순간 한 번 보내고 답은 받지 않는다. 반복 제한은 휴대폰 006 판정이 지키고, 워치는 지금 측정 중인 `runId`가 아니면 버린다(FR-037). 1.3 워치는 모르는 종류로 버린다.

protocol 1.1의 `START_MEASUREMENT`에는 선택적 `maxHeartRateBpm: Int?`(양수)를 포함한다. phone의 기존 나이 기반 정책으로 계산하며 생년 미입력 시 190이다. watch의 PHONE_WATCH 표시 상태는 이 최대값과 최신 심박의 신뢰 상태를 보관하고, `heartRateProgress`를 0~1 또는 결측(null)으로 계산한다. 종료·새 시작 때 이전 표시 기준을 버리고 구버전 명령에서 누락된 최대값을 임의로 복원하지 않는다.

## 6. WatchAccountCommand와 PendingWatchDeletion

탈퇴는 특정 run의 수명주기와 무관하므로 `WatchRunCommand`와 분리한다.

```text
DeleteAccountData(deletionRequestId, protocolVersion)
```

`PendingWatchDeletion`은 phone의 사용자 데이터와 분리된 기기 저장소에 다음 값만 보관한다.

| 필드 | 의미 |
| --- | --- |
| `deletionRequestId` | 멱등 삭제와 ACK 대응 식별자 |
| `targetNodeId` | 삭제 요청을 보낼 watch node |
| `protocolVersion` | phone·watch 계약 호환성 |
| `state` | `PENDING`, `ACKNOWLEDGED` |
| `nextAttemptAt` | 재연결·재시도 기준 시각 |

- `runId`, 계정 식별자, 심박·체중 등 개인정보를 넣지 않는다.
- watch는 같은 요청을 반복 수신해도 로컬 준비 정보·버퍼·미전송 기록을 모두 삭제한 상태로 만든 뒤 ACK한다.
- phone은 ACK 뒤 tombstone을 삭제한다.

## 7. BufferedWatchSample

실시간 전송 확인 전 watch에 남기는 샘플이다.

- 키: `(runId, seq)`
- 값: 측정 단조 시각, 벽시각, 심박, 케이던스, 신뢰 여부
- 상태: `PENDING`, `ACKNOWLEDGED`
- phone 재연결 시 seq 순서로 전송하고 확인 뒤 삭제한다.

## 8. HeartRatePolicy

심박 시계열을 저장·표시·소비할 때 공통으로 적용하는 순수 정책이다.

| 항목 | 규칙 |
| --- | --- |
| 신뢰 범위 | 0 이하는 결측·측정 실패로 제외. 양수 중 30~230bpm 밖의 값은 `trusted=false`로 남김(001 bpm >0) |
| 드문 샘플 | 인접 샘플 간격이 10초를 넘으면 끊긴 구간으로 표시 |
| 최대 심박 | 프로필 생년으로 계산한 나이가 있으면 `220 - 나이`, 없으면 190을 사용하고 추정값임을 표시. 워치 심박 게이지 표시에만 쓰고 저장하지 않는다(최대 심박 추정 저장은 2026-11-16 삭제, FR-031) |
| ~~zone 경계~~ | 2026-11-16 삭제(FR-031). 심박 구간은 계산하지 않는다 |

임계값은 모두 초안이므로 실기기 검증 결과에 따라 다시 조정할 수 있어야 한다.

## 9. HeartRateGap

| 필드 | 의미 |
| --- | --- |
| `runId` | 대상 기록 |
| `startedAt`, `endedAt` | 비어 있는 심박 구간 |
| `sourceTried` | watch retry, Health Connect 시도 상태 |
| `resolved` | 보충 완료 여부 |

병합 우선순위는 `WATCH_LIVE`/watch 재전송 > `HEALTH_CONNECT`다. 같은 시각(1초 안)에 겹치면 워치 값이 `HEALTH_CONNECT` 표본을 대체하고, 001 심박 보충 묶음의 append-only 검증도 이 대체만 허용한다. 케이던스 공백은 워치 재전송 값으로만 채우고 다른 출처로 채우지 않는다. 재전송 케이던스는 006이 남기는 간격(5초)을 지켜 기존 표본에서 그 간격 안에 있는 값은 넣지 않고, 001 케이던스 보충 묶음(`CADENCE`)으로 저장한다. 이 묶음도 기존 표본을 두고 더하기만 한다.

## 10. HealthWeightImport

| 필드 | 의미 |
| --- | --- |
| `originId` | Health Connect 원본 중복 방지 키 |
| `measuredAt` | 측정 시각 |
| `weightKg` | 30~200kg 범위의 값 |
| `source` | `HEALTH_CONNECT` |
| `importedAt` | 앱 반영 시각 |

유효 원본은 모두 011 `WeightRecordRepository.upsertFromHealthConnect`로 넘긴다. 가장 최근 값을 프로필 현재 체중에 반영할지는 011 `CurrentWeightPolicy`가 같은 날 직접 입력을 우선해 정하며, 013은 `currentWeightKg`를 직접 patch하지 않는다(011 data-model 1절). 체중 줄이기 목표 축은 만들지 않는다.

## 11. StoredWatchRun

(2026-11-16 폐기, S15P31E104-622: 워치 단독 기록이 없다. 아래는 이전 설계다.)

WATCH 러닝의 전송 전 원본이다.

| 그룹 | 포함 값 |
| --- | --- |
| 식별·준비 | `runId`, `RunStartRequest`, `RunStartSnapshot`, protocol version |
| 진행 상태 | 준비·기록 중·일시정지·완료·전송 대기·전송 완료 |
| tracking | 경로, 심박, 케이던스, pause, split, segment, 목표 달성 시각 |
| 복구 | 마지막 체크포인트 시각과 엔진 상태 |
| 전송 | 시도 횟수, 마지막 오류, phone 확인 시각 |

### 상태 전이

```text
PREPARED → RECORDING ↔ PAUSED → COMPLETED → TRANSFER_PENDING → TRANSFERRED
                    ↘ RECOVERY_REQUIRED ↗
```

- 모든 WATCH 기록은 005가 준 ID와 004가 만든 snapshot을 사용한다.
- 유효한 오늘의 준비값이 없으면 기록 상태로 전이하지 않으며 013이 ID나 snapshot을 자체 생성하지 않는다.
- 준비값 하나로는 기록을 한 번만 시작한다. 같은 `runId`로 시작한 적이 있으면 원본이 전송 뒤 삭제됐거나 손상돼 정리됐어도, 앱을 다시 켜거나 같은 준비 메시지를 다시 받아도 시작을 막는다. 센서 시작이 실패해 기록이 진행되지 않은 경우에만 다시 시도할 수 있다.
- 시작한 `runId`는 원본과 별도로 사용 표시를 남긴다. 사용 표시는 원본 삭제 뒤에도 유지하고 탈퇴 때 원본과 함께 지운다.
- 전송 실패는 `TRANSFER_PENDING`을 유지한다.
- phone의 001 저장 성공 확인 뒤에만 `TRANSFERRED`로 바꾸고 원본을 삭제할 수 있다.
- `WearCheckpoint`에 선택 필드 `currentContinuousDistanceMeters`·`maxContinuousDistanceMeters`를 보관한다. 필드 없는 이전 파일도 읽는다. 앱 공백 뒤 이어 달리기는 현재 구간을 끝내고 최장값은 보존하며, 이어 가지 않으면 마지막 저장 지점의 최장값으로 완료를 확정한다.
- 미확정 거리는 체크포인트에 넣지 않는다. 프로세스 종료 시 마지막 성공한 저장 이후 진행분(기본 10초)과 보류 중 거리 일부는 복구되지 않을 수 있다. 속도 결측 중 보류는 정상 tick 기준 최근 최대 5초이며, 저장 실패·프로세스 정지에서는 복구 손실 범위가 더 길 수 있다.

## 12. Fake 모델

- `FakeWatchStatusProvider`: 현재 상태와 상태 전환 Flow
- `FakeWatchPrepSender`: 호출 순서, 요청·snapshot, 다음 성공·실패 결과
- `FakeWatchDataLayer`: phone↔watch 메시지, 연결/해제, ACK, 재전송 제어
- `WatchScenarios`: 실시간 정상, 3분 단절, 권한 거절 표본(WATCH 400m×5바퀴·미전송 복구 표본은 2026-11-16 "워치만" 폐기로 뺐다)
