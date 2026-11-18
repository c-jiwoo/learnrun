# 013 검증 결과와 실기기 측정 기록 (T048·T049)

2026-11-07 여정 연동(T054~T061)의 새 자동 검증 결과는 [verification.md](verification.md)에 기록했다. 해당 작업 시점에는 연결 기기가 없었으며 T048 실기기 측정은 추가로 수행하지 않았다. 아래 기록은 기존 검증 이력이다.

[quickstart.md](quickstart.md)의 자동 검증(1·2절)과 실기기 검증(3절)을 어디까지 확인했는지 적는다. 기준 시점은 2026-10-26 `origin/dev`(US1~US6 머지)에 Phase 9 작업을 더한 상태다.

이 환경에는 휴대폰 에뮬레이터(`sdk_gphone64_x86_64`, API 35) 하나만 있고 갤럭시 워치 실기기·Wear OS 에뮬레이터·Health Connect 테스트 데이터 환경이 없다. 그래서 3절 실기기 검증은 하나도 하지 못했고, 아래 "확인"은 JVM 단위 테스트·Robolectric·휴대폰 에뮬레이터 instrumentation으로 본 것이다.

## 1. 돌린 명령 (T049)

| 명령 | 결과 |
| --- | --- |
| `cd android && ./gradlew :core:domain:test :core:fixtures:test --offline` | 통과. core/domain 1,459건(건너뜀 1), core/fixtures 335건, 실패 0 |
| `cd android && ./gradlew testFakeDebugUnitTest --offline` (phone 모듈 전체) | 통과. app 112건, core/data 737건(건너뜀 2), 실패 0. 이 명령은 fake flavor가 있는 app·core/data(·wear)만 돌린다. feature 모듈은 `testDebugUnitTest`라 quickstart 명령 범위 밖이다 |
| `cd android && ./gradlew :wear:testFakeDebugUnitTest --offline` | 통과. 25건, 실패 0 |
| `cd android && ./gradlew :app:connectedFakeDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=<클래스>` (휴대폰 에뮬레이터, `WatchProtocolContractTest`·`WatchLongRunTest`·`WatchPrivacyTest`) | 통과. `WatchProtocolContractTest` 5건(워치 기록 001 저장 계약 포함), `WatchLongRunTest` 2건(packet 28,800개 보내 21,600개 반영, 7.2초, heap +2.5MB / 미전송 기록 30개를 두 번씩 재생해 30건 저장, 저장 지연 p95 1ms·최대 11ms), `WatchPrivacyTest` 3건. 세 클래스는 따로 실행했다(runner 인자에 쉼표로 여러 클래스를 주면 첫 클래스만 돌았다) |

## 2. 표 읽는 법

- **확인**: 기대 결과의 핵심을 자동 테스트로 봤다.
- **일부**: 규칙·상태 전이는 테스트로 봤지만 실제 워치·기기 화면·시간 실측은 못 봤다.
- **미확인**: 확인할 환경이 없거나 담당 구현이 아직 `dev`에 없다.

## 3. User Story와 오프라인 탈퇴 시나리오 (quickstart 2절, T049)

| 시나리오 | 결과 | 확인한 것 (근거) | 못 본 것 |
| --- | --- | --- | --- |
| US1 연결 흐름 | 일부 | 네 상태 전이·프로필 연결 이력(`PhoneWatchConnectionTest`, `WatchPermissionCoordinatorTest`), 005 시작 화면과 설정 화면이 같은 연결 인스턴스를 받음(`WatchStatusWiringTest`, 에뮬레이터) | 실제 워치 페어링·설치·권한 화면, SC-001 3분 실측 |
| US2 PHONE_WATCH 실시간 | 일부 | packet 수신·시각 보정·zone 경계·비정상 심박 정책(`WatchLiveDataSourceTest`, `WatchClockStoreTest`, domain `HeartRatePolicy` 테스트), 맞지 않는 version·중복 seq 무시(`WatchProtocolContractTest`, 에뮬레이터), 6시간 packet 순서·중복·메모리(`WatchLongRunTest`, 에뮬레이터) | 실제 워치 센서 지연(SC-002), 시각 오차 실측(SC-003) |
| US3 끊김 뒤 보충 | 일부 | 워치 재전송 우선 병합·Health Connect 보충·케이던스 공백(`WatchBackfillCoordinatorTest`, `WatchRetryCollectorTest`, `WatchSampleMerge` 테스트) | 3분 단절 실측(SC-005) |
| US4 체중 | 일부 | 원본 중복 제거·범위 제외·직접 입력 우선(`HealthWeightImportCoordinatorTest`, `HealthConnectStartupSyncTest`) | Health Connect 실제 데이터, 10초 반영 실측(SC-006) |
| US5 워치 꺼짐·권한 회수 | 일부 | 안내 1회·phone 기록 유지·끊김 구간 유지(`WatchAvailabilityObserverTest`, `WatchFailurePolicyTest`, `PhoneWatchStartFallbackTest`) | 실기기에서 워치 전원 끄기·권한 회수 |
| US6 WATCH 400m×5바퀴·전송 | 일부 | 재생 표본 400m×5바퀴 ±3%·복구(`WearRunEngineTest`), 전송 순서·ACK 전 보존·backoff·조각 전송(`WearRunTransferSenderTest`), 같은 runId로 001에 한 건 저장·재수신 시 새로 만들지 않음·version 불일치 REJECTED(`WatchRecordTransferTest`, app `WatchProtocolContractTest` 에뮬레이터), 미전송 기록 30개 재생 순서·중복·지연(`WatchLongRunTest` 에뮬레이터), 워치가 ACK 전까지 같은 기록을 재전송하고 ACK 뒤 원본 삭제(wear `WatchProtocolContractTest`, 컴파일만) | 실기기 400m 트랙(SC-008), 전송 전 유실 0건(SC-009), 60분 배터리(SC-010) |
| 오프라인 탈퇴 | 일부 | 삭제 확정 뒤 훅이 Health Connect 토큰과 tombstone을 남김(`AuthRepositoryImplTest`), 워치가 꺼져 있으면 tombstone이 프로세스 재시작 뒤에도 남고 재연결 때 같은 ID로 보내 ACK 뒤 지움, backoff 재전송, 다른 ID ACK 무시(`WatchAccountDeletionCoordinatorTest`, `WatchPrivacyTest` 에뮬레이터), 삭제 요청·tombstone에 계정 식별자·심박·체중 없음(`WatchPrivacyTest`), 삭제 ACK는 활성 워치가 아닌 node에서 와도 받음(`GmsWatchMessageChannelTest`), 워치가 같은 요청을 반복 수신해도 준비 정보·실시간 버퍼를 지운 상태로 같은 ID를 ACK하고 version 불일치는 무시(`WearAccountDeletionHandlerTest`, `WearMessageRouterTest`) | 워치 실기기 확인. wear `WatchAccountDeletionTest`(준비 정보·버퍼·미전송 기록 반복 삭제)는 컴파일만 했고 Wear OS 기기가 없어 실행하지 못했다. 단위 테스트(`WearAccountDeletionHandlerTest`)로 보관 기록 삭제까지 확인했다 |

## 4. SC-001~SC-010

| 기준 | 결과 | 근거·메모 |
| --- | --- | --- |
| SC-001 연결 3분 | 미확인 | 실기기 필요. 5절 표에 기록한다 |
| SC-002 심박 5초 도착 95% | 미확인 | 실기기 필요. 수신 경로의 처리 지연은 6시간 packet 21,600개를 5.5~7.2초(heap +0.2~2.5MB, 중복 7,200개 제외)에 처리(`WatchLongRunTest`) |
| SC-003 시각 오차 2초 99% | 미확인 | 보정 규칙은 `WatchClockStoreTest`·`WearClockSync` 테스트로 확인. 실측은 실기기 필요 |
| SC-004 워치 끊김으로 기록 유실 0건 | 일부 | phone 기록은 워치와 무관하게 계속됨(`PhoneWatchStartFallbackTest`, `WatchFailurePolicyTest`) |
| SC-005 재전송으로 심박 채움 99% | 일부 | 재전송 병합 규칙(`WatchRetryCollectorTest`, wear `WearRetrySenderTest`). 비율 실측은 실기기 필요 |
| SC-006 체중 10초 반영 | 일부 | 앱 실행 때 가져오는 경로(`HealthConnectStartupSyncTest`). 10초 실측은 실기기 필요 |
| SC-007 워치 없는 사용자에게 오류·빈 화면 0건 | 일부 | 워치 없는 에뮬레이터에서 상태 구독이 바로 값을 냄(`WatchStatusWiringTest`), 설정 화면 상태 매핑(`WatchSettingsUiStateMappingTest`) |
| SC-008 WATCH 거리 ±3% | 일부 | 재생 표본으로 ±3% 확인(`WearRunEngineTest`). 실기기 필요 |
| SC-009 전송 전 유실 0건 | 일부 | ACK 전 원본 보존·재전송·조각 전송(`WearRunTransferSenderTest`, wear `WatchProtocolContractTest`). 실기기 필요 |
| SC-010 60분 배터리 40% 이하 | 미확인 | 실기기 필요 |

## 5. 실기기 측정 기록 (T048)

갤럭시 워치4 이후 Wear OS 기기와 Android 휴대폰으로 잰다. 2026-11-03에 5.1~5.3을 쟀고(dev `7604a6688`), 5.4~5.6은 아직 하지 않았다. 빈칸은 측정한 사람이 채운다.

- 기기: 휴대폰 1대, 갤럭시 워치 1대. phone과 watch는 같은 build flavor(`fakeDebug` 또는 `serverDebug`)를 쓴다.
- 워치 앱 설치·측정 권한·Health Connect 권한을 미리 허용한다. 배터리 최적화 제외 안내를 마친다.
- 지연·시각 오차는 phone `WatchLiveDataSource` 수신 로그와 워치 `WearLiveSender` 송신 로그(logcat `WatchLatency` 태그, debug 빌드만)로 구한다. 형식과 계산 방법은 5.2절에 있다.

### 5.1 연결 3분 (SC-001)

| 날짜 | 휴대폰 | 워치 | 워치 앱 설치 포함 소요(분:초) | 통과(3분 안) | 메모 |
| --- | --- | --- | --- | --- | --- |
| 2026-11-03 14:16~14:19 | Galaxy S24+(SM-S926N) Android 17, serverDebug | SM-R945N Android 16(API 36), wear serverDebug | 0:49(앱 설치 0:41 + 연결 0:08) | 일부 | 설치는 Play 스토어가 아니라 adb 무선 설치(41초). 워치 측정 권한·Health Connect 권한이 이미 허용돼 있어 권한 창 없이 "갤럭시 워치 연결" 뒤 8초 안에 "연결됨"(3초 간격으로 확인). 처음 설치·권한 허용을 포함한 3분 기준은 다시 재야 한다 |

### 5.2 PHONE_WATCH 지연·시각 오차 10분 (SC-002·SC-003)

debug 빌드(`fakeDebug`·`serverDebug`)만 logcat `WatchLatency` 태그에 남긴다. 심박·케이던스·좌표 값은 찍지 않고 runId·seq·시각만 찍는다. 시각은 각 기기의 단조 시각(elapsedRealtime) ms다.

| 기기 | 줄 | 형식 | 뜻 |
| --- | --- | --- | --- |
| 워치 | `collect` | `collect run=<runId> seq=<n> kind=<hr\|cadence> sampleMs=<워치 표본 시각> collectMs=<표본에 seq를 붙인 시각> hsWaitMs=<collectMs-sampleMs>` | Health Services가 표본을 앱에 넘길 때까지(S15P31E104-429) |
| 워치 | `retry` | `retry start inLive=<true\|false> atMs=<시각>`, `retry end inLive=<…> sent=<보낸 수> result=<ok\|failed\|cancelled\|error> atMs=<시각>` | 재전송 묶음. 보낼 packet이 없으면 남기지 않는다. `inLive=true`는 실시간 보내기 줄 안에서 부른 것이라 그동안 live packet이 기다린다. `failed`는 보내기 실패로 멈춘 것이다 |
| 워치 | `hs_batching` | `hs_batching standalone=<true\|false> heartRate5s=<true\|false> atMs=<시각>` | 운동을 시작하며 심박 5초 배치를 요청했는지(기기가 지원할 때만 요청) |
| 워치 | `screen` | `screen visible=<true\|false> atMs=<시각>` | 워치 앱 화면이 보이거나 가려진 때 |
| 워치 | `send` | `send run=<runId> seq=<n> sampleMs=<워치 표본 시각> sendMs=<워치 송신 시각> waitMs=<sendMs-sampleMs>` | 측정부터 Data Layer에 넘길 때까지 |
| phone | `open` | `open run=<runId> offsetMs=<워치-phone 시각 차> rttMs=<시각 보정 왕복 지연>` | run 시작·재연결 때 한 번. 보정 오차 상한은 `rttMs/2` |
| phone | `recv` | `recv run=<runId> seq=<n> sampleMs=<phone 시각으로 보정한 표본 시각> recvMs=<phone 수신 시각> delayMs=<recvMs-sampleMs>` | 처음 반영한 packet만. 중복 seq·닫힌 run은 남기지 않는다 |

러닝 시작 전에 두 기기 logcat을 비우고 모은다.

```bash
adb -s <phone> logcat -c && adb -s <phone> logcat -s WatchLatency -v raw > phone.log
adb -s <watch> logcat -c && adb -s <watch> logcat -s WatchLatency -v raw > watch.log
```

SC-002는 워치가 보낸 표본(`send` seq) 가운데 phone `recv`의 `delayMs`가 5,000 이하인 비율이다. 실시간으로 오지 않고 끊김 뒤 재전송으로만 들어온 표본은 `recv`가 없으므로 늦은 것으로 센다. 로그에 run이 여럿이면 `run=`으로 먼저 거른다.

```bash
python3 -c "import re;s={m for m in re.findall(r'^send .*seq=(\d+)',open('watch.log').read(),re.M)};d=dict(re.findall(r'^recv .*seq=(\d+) .*delayMs=(-?\d+)',open('phone.log').read(),re.M));ok=sum(1 for q in s if q in d and int(d[q])<=5000);print(f'표본 {len(s)}, 5초 안 {ok} ({100*ok/len(s):.1f}%)')"
```

`send` seq에는 심박과 케이던스 표본이 섞여 있다. 심박만 세려면 워치 `collect`의 `kind=hr` seq만 남긴다.

```bash
python3 -c "import re;w=open('watch.log').read();s=set(re.findall(r'^collect .*seq=(\d+) kind=hr',w,re.M));d=dict(re.findall(r'^recv .*seq=(\d+) .*delayMs=(-?\d+)',open('phone.log').read(),re.M));ok=sum(1 for q in s if q in d and int(d[q])<=5000);print(f'심박 표본 {len(s)}, 5초 안 {ok} ({100*ok/len(s):.1f}%)')"
```

워치가 표본을 붙잡은 곳은 같은 seq의 워치 줄로 가른다(S15P31E104-429). `hsWaitMs`가 크면 Health Services가 늦게 넘긴 것(배치)이고, `collect`는 제때인데 `send`가 늦으면 보내기 줄이 막힌 것이다. 보내기 줄이 막혔으면 그 사이 `retry inLive=true` 묶음이 있었는지 본다. `hs_batching` 줄의 `heartRate5s`로 심박 5초 배치를 요청했는지도 확인한다. 케이던스는 늘 기본 배치다.

`delayMs`에는 시각 보정 오차가 섞인다. SC-003은 `open` 줄의 `rttMs/2`(보정 오차 상한)에 경로 점 간격(1초)의 절반을 더한 값이 2,000ms 안인지로 본다. `rttMs/2`가 1,500ms를 넘는 run은 SC-003 미달로 적는다.

| 날짜 | 심박 표본 수 | 5초 안 도착 비율(%) | 경로 점 시각과 2초 안 비율(%) | 통과(95% / 99%) | 메모 |
| --- | --- | --- | --- | --- | --- |
| 2026-11-03 14:22~14:29 | 821(seq 0~820) | 69.3(569/821). 지연 중앙값 2.0초, P95 60.7초, 최대 82.3초 | 2초 안(`open` rttMs 721 → 오차 상한 360+500=860ms) | SC-002 미달 / SC-003 통과 | run `c6175da4`, 약 7분이라 10분을 못 채웠다. 늦은 표본은 워치가 들고 있다 보낸 것(워치 `waitMs`≈phone `delayMs`): seq 81~152(72개, 정상 연결 중, 최대 75초)와 seq 584~700(117개, 블루투스를 끈 동안 쌓였다 재연결 뒤 송신, 최대 82초). seq 808~820은 phone 종료 뒤 송신이라 `recv` 없음. 연결 중 75초 송신 멈춤은 원인 미확인 |

### 5.3 3분 단절 복구 (SC-004·SC-005)

달리는 중 워치를 휴대폰에서 3분 멀리 두었다가 다시 가져온다.

| 날짜 | 끊긴 시간(초) | phone 기록 끊김 | 재전송으로 채운 심박 비율(%) | 남은 공백(초) | 통과 | 메모 |
| --- | --- | --- | --- | --- | --- | --- |
| 2026-11-03 14:25:50~14:28:14 | 144 | 없음(기록 계속, 심박 공백 5초 넘는 곳 0) | 재전송 `WATCH_RETRY` 107개 / 전체 심박 319개(`WATCH_LIVE` 212) | 0 | 일부 | 워치 블루투스를 끄는 방식이라 3분을 못 채웠고, 이 워치는 블루투스를 꺼도 Wi-Fi로 Data Layer를 이어 가 끈 직후 수십 초는 실시간 수신이 계속됐다(완전 단절 아님). 완전 단절은 워치 비행기 모드로 다시 재야 한다 |

### 5.4 WATCH 400m×5바퀴 (SC-008·SC-009)

휴대폰을 두고 워치만 차고 400m 트랙 5바퀴를 달린 뒤 휴대폰에 가져와 전송한다.

| 날짜 | 기록 거리(m) | 오차(%) | 1km 구간 수 | 전송 시도 수 | 같은 runId로 1건 저장 | 워치 원본 삭제 | 통과 | 메모 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
|  |  |  |  |  |  |  |  |  |

### 5.5 WATCH 60분 배터리 (SC-010)

배터리 100%에서 시작해 60분 달린다. 소모는 워치 설정 > 배터리 또는 `adb shell dumpsys batterystats`로 읽는다.

| 날짜 | 시작 배터리(%) | 끝 배터리(%) | 소모(%) | 통과(40% 이하) | 메모 |
| --- | --- | --- | --- | --- | --- |
|  |  |  |  |  |  |

### 5.6 오프라인 탈퇴 (quickstart 3절 6번)

워치를 꺼 둔 채 휴대폰에서 계정을 삭제하고, 워치를 켜 재연결한다.

| 날짜 | 삭제 때 워치 상태 | 재연결 뒤 삭제 요청 수신 | 워치 준비 정보·버퍼·미전송 기록 삭제 | ACK 뒤 tombstone 제거 | 요청 두 번 받아도 같은 ACK | 메모 |
| --- | --- | --- | --- | --- | --- | --- |
|  |  |  |  |  |  |  |

## 6. 어긋난 점과 남은 일

- quickstart 1절의 `:core:fixtures:test`는 `FakeWatchContractsTest`가 탈퇴 tombstone 전이까지 본다. 2절 명령은 그대로 맞다.
- US6 머지 뒤 더한 것: 워치 탈퇴가 미전송 WATCH 기록까지 지움(`StoredWatchRunStore.clear`), wear 계약 테스트의 기록 재전송, phone `WatchRecordImporter` 기반 001 저장 계약과 미전송 기록 30개 재생.
- wear androidTest는 `:wear:assembleFakeDebugAndroidTest`로 컴파일만 확인했다. 이 환경에는 Wear OS 에뮬레이터·실기기가 없어 실행하지 못했다.
- CI와 같은 명령(`./gradlew lint ktlintCheck checkCoachPhrases :core:domain:test :core:fixtures:test testFakeDebugUnitTest testDebugUnitTest :app:assembleFakeDebug :wear:assembleFakeDebug`)을 Windows에서 돌리면 feature/report `CardImageTest` 2건만 실패한다(Robolectric FileProvider 루트가 Windows 경로를 못 찾음, EXIF 처리). 013과 무관한 환경 문제로 이 브랜치 전에도 같은 2건이 실패했다.
- 011 P2가 feature/prerun·tracking의 lock 범위를 CI가 해석하는 설정으로 맞춰 두어, 로컬에서 `:app:compileFakeDebugAndroidTestKotlin`·`:wear:assembleFakeDebugAndroidTest`를 돌리려면 그 두 lock을 `--write-locks`로 임시 확장해야 한다. CI 명령은 androidTest를 컴파일하지 않으므로 lock은 dev 그대로 두었다.
- 휴대폰 에뮬레이터는 Wear OS 노드가 없어 `WatchProtocolContractTest`·`WatchPrivacyTest`는 Data Layer 대역(`FakeWatchDataLayer`)에 코덱 바이트를 거쳐 보낸다. 실제 `MessageClient` 송수신 콜백은 `GmsWatchMessageChannelTest`(Robolectric)로 본다.
- 탈퇴 요청은 휴대폰 앱 프로세스가 종료돼 있어도 tombstone이 남아 있는 동안 WorkManager 주기 작업(`WatchDeletionRetryWorker`, 15분)이 다시 보낸다(S15P31E104-308). 작업이 앱 프로세스를 띄워 ACK 수신을 다시 걸고 30초까지 기다린다. 그래서 재연결 직후가 아니라 최대 15분 뒤에 나갈 수 있다. 실기기에서 프로세스를 종료한 상태의 재전송은 아직 확인하지 않았다.
- 삭제 요청 대상 워치는 지금 활성인 워치, 없으면 마지막으로 연결을 확인한 워치 하나다. 여러 워치를 번갈아 쓴 경우 나머지 워치의 보관값은 지우지 않는다(초안 제한).
- 워치는 측정 중(PHONE_WATCH 송신 또는 WATCH 단독 기록)에 받은 삭제 요청을 미루고 답하지 않는다. 휴대폰이 다시 보내면 측정이 끝난 뒤 지운다.
- `WatchLongRunTest`의 메모리 증가 기준(48MB)과 처리 시간 기준(60초)은 초안 값이다. 측정값은 1절 표와 logcat `WatchLongRunTest` 태그에 남는다.
