> 과거 검증 이력: 아래 결과는 당시 구현 기준이다. 2026-11-05 인터벌 제거·2026-11-06 자동 일시정지 제거 이후의 요구사항이나 제거 완료 증거로 쓰지 않는다. 현재 기준은 각 spec.md를 따른다.

# 005 P8 검증 기록

P8 전체 완료를 뜻하는 문서가 아니다. 자동 검증, 외부 구현 대기, 기기에서 확인하지 못한 항목을 나눠 기록한다.

## 환경과 범위

- Windows, JDK 21, Android SDK. 기준 브랜치는 `005-pre-run-checkin/p8`이다.
- U5 병합 dev `e9d17222`에서 시작했고, 008 P7 병합 dev `a41055a3`까지 merge `9e4a2aa2`로 반영했다.
- 실제 위치 요청 등록은 테스트 대역으로 제어한다. Fused provider·GPS 정확도·워치 하드웨어 성능을 검증한 것은 아니다.
- `adb devices`에 연결된 기기가 없어 APK 설치·계측 테스트·실제 워치 전달은 실행하지 못했다.
- 기존 Codex integration 변경은 이번 작업에 포함하지 않는다.
- 이후 사용자 요청으로 기기 없이 가능한 013 준비 전송·보관·ACK(T063)와 003·006 측정 정책 어댑터(T069)를 P8에 추가했다(`tasks.md`의 "추가 구현 범위"). 아래 "T063·T069 추가 뒤 재검증"에 그 결과를 기록한다.

## quickstart 1~3절

| 절 | 결과 | 범위와 남은 확인 |
| --- | --- | --- |
| 1. 순수 규칙 | PASS | GPS 준비·잠금·PHONE 위치 필수·날씨 규칙과 코치 문구를 자동 검증했다. domain 전체 중 피로 라벨 데이터 없는 평가 1개는 SKIP이다. |
| 2. 날씨 서버 | PASS | `test --tests 'com.learnrun.weather.*' bootJar` 성공. 4개 클래스 19개 테스트, 실패·오류 0건. 실제 인증키로 서버 endpoint를 호출한 결과는 아니다. |
| 3. 화면 시나리오 | 자동 검증·APK·린트 PASS / 에뮬레이터 일부 PASS·미실행 남음(2026-11-02, 10-30의 FAIL 1은 21번으로 해소) | 시작 화면 12개·측정 안내 2개·실제 controller와 Room 2개를 포함한 app 전체 97개가 통과했다. phone·watch APK와 린트도 통과했다. 2026-10-30 에뮬레이터(API 36)에서 PASS 14·대체 5·FAIL 1(21 강풍 안내 반복)·미실행 13(워치·GPS 없음·20/40분 재진입 등). 표는 아래 "T066: quickstart 전체 실행"에 있다. 2026-11-02 재실행에서 21(!349 수정 확인)·3·7·9·15·18(권한)·23·26·27이 PASS, 4가 부분 PASS(프로세스 종료 뒤 재진입은 미확인)가 됐다. 남은 것은 워치 행 8개, 17·24 미실행, 4의 프로세스 종료 재진입이다. |

### 실행 명령

서버(통과):

```powershell
cd server
.\gradlew.bat test --tests 'com.learnrun.weather.*' bootJar --console=plain --max-workers=2 --no-daemon
```

Android(2026-10-25, 아래 전체 명령 성공):

```powershell
cd android
.\gradlew.bat :core:domain:test :core:fixtures:test :core:data:testFakeDebugUnitTest --tests 'com.learnrun.core.data.prerun.*' --tests 'com.learnrun.core.data.weather.*' :feature:tracking:testDebugUnitTest :feature:prerun:testDebugUnitTest :app:testFakeDebugUnitTest :app:assembleFakeDebug :wear:assembleFakeDebug :core:domain:ktlintCheck :core:fixtures:ktlintCheck :core:data:ktlintCheck :feature:prerun:ktlintCheck :app:ktlintCheck :feature:prerun:lintDebug :app:lintFakeDebug --console=plain --max-workers=2 --no-daemon
```

위 전체 명령은 7분 35초에 성공했다. 이후 PHONE_WATCH 인터벌 심박 기준을 보완하고, 영향받는 app 전체를 아래 명령으로 재실행해 2분 34초에 성공했다. 다음 건수는 이 추가 회귀 2개까지 반영한 최종 결과다.

```powershell
.\gradlew.bat :app:ktlintFormat :app:testFakeDebugUnitTest :app:assembleFakeDebug :app:ktlintCheck :app:lintFakeDebug --console=plain --max-workers=2 --no-daemon
```

로컬 실행에는 다른 Gradle daemon 중단의 영향을 피하도록 기존 임시 Gradle 사용자 디렉터리를 지정하는 옵션도 적용했다. 위 명령은 같은 검증 대상을 일반 환경에서 실행하는 형태다.

| 대상 | tests | 실패 | 오류 | SKIP |
| --- | ---: | ---: | ---: | ---: |
| core:domain 전체 | 1,424 | 0 | 0 | 1 |
| core:fixtures 전체 | 335 | 0 | 0 | 0 |
| core:data의 prerun·weather | 26 | 0 | 0 | 0 |
| feature:tracking 전체 | 111 | 0 | 0 | 0 |
| feature:prerun 전체 | 113 | 0 | 0 | 0 |
| app 전체 | 97 | 0 | 0 | 0 |
| 합계 | 2,106 | 0 | 0 | 1 |

중간 실패한 실행은 이 건수에 합산하지 않았다. `FatigueLabeledEvaluationTest`의 실제 라벨 데이터가 없는 평가 1개를 SKIP으로 표시했다. 이 명령은 005 관련 회귀 검증이며 전체 저장소 CI를 실행했다는 뜻은 아니다. 다른 feature의 모든 테스트를 실행하거나 Jenkins 파이프라인·배포 상태를 확인하지 않았다.

app 린트는 오류 없이 통과했다. 공용 UI의 modifier 매개변수, 백업 규칙·미사용 리소스·리소스 축소·앱 아이콘 경고 5개는 기존 범위로 남겼다. feature:prerun 린트에는 issue가 없다.

### T063·T069 추가 뒤 재검증

2026-10-25, T063·T069 구현이 들어간 작업 트리에서 아래 두 명령을 실행해 모두 성공했다(각각 2분 21초, 2분 58초).

```powershell
cd android
.\gradlew.bat :core:domain:test :core:data:testFakeDebugUnitTest :feature:tracking:testDebugUnitTest :feature:prerun:test :wear:testFakeDebugUnitTest :app:testFakeDebugUnitTest :core:domain:ktlintCheck :core:data:ktlintCheck :feature:tracking:ktlintCheck :wear:ktlintCheck :app:ktlintCheck --console=plain --continue
.\gradlew.bat :app:assembleFakeDebug :wear:assembleFakeDebug :app:lintFakeDebug :feature:tracking:lintDebug --console=plain --continue
```

| 대상 | tests | 실패 | 오류 | SKIP |
| --- | ---: | ---: | ---: | ---: |
| core:domain 전체 | 1,438 | 0 | 0 | 1 |
| core:data 전체 | 661 | 0 | 0 | 2 |
| feature:tracking 전체 | 113 | 0 | 0 | 0 |
| feature:prerun 전체 | 113 | 0 | 0 | 0 |
| wear 전체 | 6 | 0 | 0 | 0 |
| app 전체 | 99 | 0 | 0 | 0 |
| 합계 | 2,430 | 0 | 0 | 3 |

새로 들어간 테스트는 `AssessmentRunPolicyTest` 11개, `AssessmentMovingTimeTest` 3개, `RunRecoveryTest`의 실제 측정 정책 2개, `WatchPrepTransferTest` 12개, `StoredWatchPrepStoreTest` 2개, `WearMessageRouterTest`의 준비 보관 2개, `AssessmentStartIntegrationTest`·`WatchPrepIntegrationTest` 각 1개다. core:data SKIP 2개는 이전부터 있던 것이다. phone·watch fakeDebug APK가 만들어졌고(`AssessmentPolicyModule`·`WatchPrepSender` 주입을 포함한 Hilt 그래프 확인), app 린트는 오류 0·기존 경고 5, feature:tracking 린트는 오류 0·기존 경고 1이다. core:fixtures 테스트와 서버 테스트는 이번 변경이 건드리지 않아 다시 돌리지 않았다.

## 태스크별 검증 범위

| 태스크 | 확인할 내용 |
| --- | --- |
| T061 | 실제 004 선택 패널·003 안내 카드·007 인터벌 구역을 app slot에 연결한다. 인터벌 선택·도전 전환 화면을 검증한다. |
| T062 | 실제 005 ViewModel·초안 저장소 → 004 계획·시작 확정 → 006 controller·IntervalPolicy → Room을 연결한다. 위치 등록 확인 전 준비 GPS 유지, 성공 뒤 추적 구독만 유지, 등록 실패 시 초안·재시도 보존을 확인한다. |
| T064 | 유효한 종류·방식·위치·autoPause 조합의 시작값을 실제 Room에 저장·조회한다. 측정 checkIn은 null, 다른 종류는 painAreas·fatigue를 복원한다. |
| T065 | 날씨·GPS Flow가 값을 내지 않아도 로컬 준비 상태가 나온다. 선택 완료까지 시간을 GPS와 별도로 재고, 기본값 유지 여부는 성공 때 한 번 기록한다. |
| T068 | PHONE_WATCH 요청 대기 문구·버튼 비활성·성공/실패/취소 후 해제·PHONE 미표시를 검증한다. 실제 10초 대기는 013·006의 책임이다. |
| T063 | `PhoneWatchPrepSender`가 전송 완료가 아니라 워치의 보관 ACK(같은 runId, 호환 protocol)까지 기다린다. 워치 `WatchPrepReceiver`는 `StoredWatchPrepStore`에 원자 저장한 뒤에만 ACK하고, 저장 실패는 ACK 없이 다음 메시지를 처리한다. `WatchPrepIntegrationTest`로 실제 `SendToWatch`·004 `prepareStart`(WATCH) 재측정 교체 목표 전달, ACK 누락 시 초안 유지, 같은 runId 재시도 성공 뒤 정리를 확인한다. ACK 대기 10초는 주입값이다. |
| T069 | `AssessmentRunPolicy`가 003 `AssessmentEndPolicy`·`AssessmentPlanFactory.fromStart`를 006 `RunPolicy`로 감싼다. `RunContext.policyInput`이 ASSESSMENT일 때만 저장된 목표 snapshot으로 입력을 만들어 시작·복구·엔진 tick에 같은 경로를 쓴다. 목표 도달·안전 상한·20초 멈춤 종료, 음성 안내 중복 방지, 복구 후 저장된 제외 구간 반영, 측정 `completed=null`을 검증한다. `AssessmentStartIntegrationTest`로 `NoPolicyInput` 측정 요청이 실제 controller에서 시작·종료되는 것을 확인한다. |

### T062 테스트 위치

`StartRunIntegrationTest`는 `android/app/src/test/kotlin/com/learnrun/app/navigation/`에 둔다. 다른 feature의 실제 controller와 core:data를 함께 사용하므로 feature:prerun에 두면 모듈 의존 규칙을 어기기 때문이다. Robolectric에서 실행하며 계측 테스트를 실행했다고 표시하지 않는다.

### 성과 로그

- `PreRunMetric` 태그로 로컬 로그를 남긴다. 계정 식별자·좌표·통증/피로도 답변은 포함하지 않는다.
- `SelectionReady.elapsedMs`: 로컬 준비 상태가 처음 나온 때부터 체크인·방식 필수값이 처음 갖춰질 때까지. GPS 준비 여부와 무관하게 종료하고 화면 밖 시간은 제외한다. 이후 GPS를 기다리는 시간은 더하지 않는다.
- `Started`: 실제 시작 또는 워치 전달 성공 때 초기 프로필 기본값과 방식·PHONE 위치가 같은지 한 번 기록한다. 실패·중복 시작은 기록하지 않는다.
- 로그를 추가한 것만으로 SC-001 평균 30초·SC-006 80%를 달성했다고 판정하지 않는다. 두 번째 러닝 이후 사용자 표본과 운영 집계는 별도 확인해야 한다. 외부 분석 서버·업로드는 추가하지 않는다.

## 완료 처리하지 않는 항목

### T063·T069의 기기 확인

`MainActivity`가 실제 `WatchStatusProvider`·`WatchPrepSender`를 주입받아 `LearnRunNavHost`에 넘긴다. 013의 `PhoneWatchConnection` 싱글턴을 설정 화면과 함께 사용한다. 화면 테스트로 CONNECTED에서 PHONE_WATCH 요청·대기 문구, DISCONNECTED 전이 뒤 시작 잠금을 확인했다. DI 그래프는 phone·watch APK 빌드로 확인했다.

실제 폰·워치 사이의 Data Layer 전송, 워치 재부팅 뒤 보관값 유지, ACK 대기 10초의 적정성은 기기에서 확인하지 않았다. 측정 정책도 실제 GPS 멈춤·재개와 음성 재생 타이밍은 기기 확인 대상이다. 013 US6 T038의 워치 시작 gate(오늘의 준비값과 WATCH GPS 확인)는 013에 남아 있어, 워치에서 보관값으로 측정을 시작하는 흐름 전체는 013 뒤에 본다.

### T066: quickstart 전체 실행

자동 검증 결과를 기록해도 quickstart 3절의 기기 설치·실제 워치·GPS 수동 시나리오가 모두 끝난 것은 아니다. 이 부분을 실행하기 전에는 T066과 P8 Jira 이슈를 완료 처리하지 않는다.

#### 2026-10-30 실행(에뮬레이터)

기준 dev `4b880c144`. 확인 일시 2026-10-30 10:45~11:17 KST. 에뮬레이터 `learnrun_s25plus`(API 36, `-gpu host`)에 fakeDebug, 측정 모드 일부는 같은 날 010 확인 때 serverDebug(로컬 서버)에서 봤다. quickstart가 말하는 debug 메뉴의 `FakeLocationUpdates`·`FakeWeatherApi`·워치 상태 선택은 dev에 없어(C5) 위치는 `adb emu geo fix`(속도 포함), 위치 서비스는 `cmd location set-location-enabled`, 오프라인은 비행기 모드, 스테이지 상태는 "LR 샘플 주입"의 `STAGE_WEEK_3X_FRESH`(현재 스테이지 5)로 대신했다.

1·2절 자동 테스트(WSL, `--max-workers=4`):

| 명령 | 통과 | 실패 | 건너뜀 |
| --- | ---: | ---: | ---: |
| `:core:domain:test --tests "com.learnrun.core.domain.prerun.*"` | 31 | 0 | 0 |
| `:feature:prerun:testDebugUnitTest` | 129 | 0 | 0 |
| `:app:testFakeDebugUnitTest` | 292 | 0 | 0 |
| `:core:designsystem:testDebugUnitTest` | 53 | 0 | 0 |
| `:app:assembleFakeDebug` | 성공 | - | - |
| 서버 `test --tests "com.learnrun.weather.*"`(Docker 컨테이너) | 19 | 0 | 0 |
| 로컬 서버 `GET /weather/wind?lat=37.57&lon=126.98`(dev_token 토큰) | - | - | 503 `WEATHER_UNAVAILABLE`. 기상청 서비스 키가 없어 기대 결과(200)는 확인하지 못했다 |

3절 화면 시나리오:

| 순서 | 결과(PASS/FAIL/대체/미실행) | 방법(기기·대체 수단) | 메모 |
| --- | --- | --- | --- |
| 1 | PASS | fakeDebug, 샘플 스테이지 5 | 종류(기록 유지·기록 도전·인터벌)·목표 18분·페이스 6'24"~7'41"·"이번 주 1번째 러닝"가 첫 화면에 보인다 |
| 2 | PASS | fakeDebug | 통증 없음·피로도 2 → "답했어요", 저장된 run의 `check_ins`에 `pain=0, fatigue=2` |
| 3 | 대체 | fakeDebug | 통증 있음 → 부위 목록 펼침, 무릎·종아리 복수 선택 확인. 부위 선택 뒤 안내 문구는 화면에서 찾지 못했다 |
| 4 | 미실행 | - | 20분/40분 대기·시계 변경을 하지 않았다 |
| 5 | PASS | fakeDebug, 샘플 현재 스테이지 5 | 스테이지 4 기록 유지로 출발 → run `kind=MAINTENANCE`, `start_selected_stage_number=4`, `start_current_stage_number=5`, `goal_snapshot_goal_duration_ms=960000`(스테이지 4 16분). 러닝 화면 연속 구간 카드는 "목표 22:00"을 보였다(아래 발견 사항) |
| 6 | PASS | fakeDebug·serverDebug 새 계정 | 측정 모드: 맨 위 "첫 측정 안내" 카드, 체크인·종류 선택·인터벌 구역 없음, 방식 → GPS 바 |
| 6-1 | 대체 | 002 T089 확인 | 온보딩 완료 직후 측정 모드로 간다. 온보딩 미완료 진입·시작 강도 미저장 분기는 따로 보지 않았다 |
| 6-2 | PASS | fakeDebug | 인터벌 → "빠르게 1분 + 천천히 2분 × 6" 구역 펼침, 기록 도전으로 바꾸면 사라짐. 출발 요청 `policy`는 보지 않았다 |
| 7 | PASS | serverDebug 새 계정 | 워치 미연결·위치 기본값 없음: 주머니·암밴드·손 펼침, 기본 선택 없음, "두는 곳에 따라 케이던스 값이 달라져요" |
| 7-1 | PASS | serverDebug | 주머니 선택 뒤 출발 → run `phone_position=POCKET` |
| 8 | PASS | fakeDebug·serverDebug | 지난 기록이 주머니인 계정: "휴대폰만 · 주머니 · 자동 일시정지 켜짐" 한 줄과 "바꾸기" |
| 9 | 미실행 | - | 손 선택 출발은 하지 않았다 |
| 10·11·11-1·12·13-1·13-2·14 | 미실행 | - | 워치 CONNECTED·NO_PERMISSION·DISCONNECTED는 에뮬레이터로 만들 수 없다(4-C 실제 워치 세션) |
| 15·17 | 미실행 | - | 에뮬레이터 GNSS는 새 위치를 넣지 않아도 마지막 fix를 계속 내보내 "GPS 없음"이 안 된다. 위치 넣기를 멈추고 65초 기다려도 "잡혔어요" 유지 |
| 16 | 대체 | `adb emu geo fix`(정확도 조절 불가) | 위치를 넣으면 "GPS 잡혔어요"·"바로 출발하면 첫 100~200m 기록이 튈 수 있어요" 한 번 |
| 18 | PASS(위치 서비스) / 미실행(권한 NONE) | `cmd location set-location-enabled false` | 시작 자리에 "위치 서비스를 켜야 시작할 수 있어요"와 "위치 설정 열기", 다시 켜면 GPS 다시 잡힘. 권한 회수는 프로세스를 죽여 따로 보지 않았다 |
| 19 | PASS | `dumpsys location` | 시작 화면에서 뒤로 가면 gps `ProviderRequest[OFF]` |
| 20 | PASS | fakeDebug fake 날씨 | "서풍 3.2 m/s", "오전 1:00 서풍 5.0 · 오전 2:00 서풍 4.1", "출처: 기상청" |
| 21 | FAIL | fakeDebug | 강풍 안내 "바람이 강해요"가 시작 화면에 들어갈 때마다(재진입 2회 모두) 다시 뜬다. 기대는 이 준비에서 한 번 |
| 22 | PASS | fakeDebug | 출발한 run의 `run_weather`가 화면과 같은 3개 값(3.2/270°, 5.0/280°, 4.1/290°) |
| 23 | 대체 | serverDebug·로컬 서버(기상청 키 없음 → 503) | "날씨를 못 가져왔어요"가 보이고 출발 가능. run.weather 빈 목록은 보지 않았다 |
| 24 | 미실행 | - | fakeDebug 날씨는 fake라 비행기 모드 영향을 받지 않아 "받아 둔 값 표시"를 구분할 수 없다 |
| 25 | PASS | fakeDebug 새 설치 | 자동 일시정지 켜짐 |
| 26 | PASS | fakeDebug | 설정에서 끄면(`auto_pause=0`) 시작 화면 요약 "자동 일시정지 꺼짐" |
| 27 | 대체 | fakeDebug | 켜진 상태로 출발한 run `auto_pause=1`. 시작 화면에서 켜는 경로는 보지 않았다 |
| 27-1 | 미실행 | - | 워치 필요 |

`adb logcat -s PreRunMetric`: `SelectionReady(elapsedMs=47788)`·`Started(modeKeptDefault=true, phonePositionKeptDefault=true)` 등이 남는다.

발견 사항(고치지 않았다):

- 21: 강풍 안내가 재진입마다 다시 뜬다(SC-005).
- 5: 스테이지 4 기록 유지(16분)로 출발했는데 러닝 화면 연속 구간 카드가 "목표 22:00", "15분 11초만 더"를 보이고, 시작 30초 뒤 "최고 연속 06:49"처럼 실제보다 긴 연속 시간을 보인다. 저장된 목표는 16분이다(010 T075 기록의 3번과 같은 현상).
- 결과 화면에서 하단 "홈" 탭을 눌러도 이동하지 않는다. 시스템 뒤로로만 나간다.

T066은 미실행·실패 항목이 남아 완료하지 않는다.

#### 2026-11-02 재실행(에뮬레이터)

21번(!349 수정 확인)과 에뮬레이터로 대신할 수 있는 미실행 행만 다시 돌렸다. 1·2절 자동 테스트는 같은 날 앞선 재실행에서 통과를 확인했다(아래 명령은 다시 돌리지 않았다).

- 기준 dev `7293ea6c3`(11:00 KST 머지분)에서 WSL로 빌드한 fakeDebug APK. `./gradlew :app:assembleFakeDebug :app:assembleServerDebug -Plearnrun.apiBaseUrl=http://10.0.2.2:8080/api/v1/ --max-workers=4`.
- 기기: 에뮬레이터 `learnrun_s25plus`(API 36, `-gpu host`), `pm clear com.learnrun.fake` 뒤 새 계정 가입·온보딩(가끔 달려요·10~20분·시간 목표·주 3회). 스테이지 모드는 "LR 샘플 주입" `STAGE_WEEK_3X_FRESH`(현재 스테이지 5) + 기준 시각 "실제 시각".
- 확인 일시 2026-11-02 11:30~11:45 KST. 이후 노트북 재부팅으로 에뮬레이터가 꺼져 남은 행은 아래 "재부팅 뒤 이어서"에 적는다.

| 순서 | 결과 | 방법 | 메모 |
| --- | --- | --- | --- |
| 3 | PASS | fakeDebug 샘플 스테이지 5 | 통증 있음 → 부위 8개 펼침, 무릎·종아리 복수 선택. 피로도를 고르면 "오늘은 가볍게 가요" 안내 대화상자가 한 번 뜨고, 확인 뒤 "러닝 시작" 활성. 피로도를 3 → 2로 다시 바꿔도 안내는 다시 뜨지 않는다. 2026-10-30에 못 찾은 안내 문구는 체크인 저장 때 뜨는 대화상자다 |
| 6 | PASS | fakeDebug 새 계정 | 온보딩 직후 측정 모드: "첫 측정 안내" 카드, 체크인·종류 선택 없음 |
| 15 | PASS | fakeDebug 새 설치 첫 진입 | 위치를 받기 전 "GPS 찾는 중"·"GPS를 찾는 중이에요", "러닝 시작" 비활성 |
| 16 | 대체 | 에뮬레이터 기본 GNSS fix(정확도 조절 불가) | fix가 들어오면 "GPS 잡혔어요"·"바로 출발하면 첫 100~200m 기록이 튈 수 있어요" |
| 17 | 미실행 | - | 에뮬레이터가 65초 안에 스스로 fix를 넣어 "GPS 없음 60초" 상태를 만들지 못했다(2026-10-30과 같은 한계) |
| 18(권한 NONE) | PASS | `pm revoke ... ACCESS_FINE_LOCATION`·`ACCESS_COARSE_LOCATION` 뒤 측정 시작 화면 | 시작 자리에 "위치를 쓸 수 없어요"·"위치 권한이 있어야 시작할 수 있어요"·"위치 권한 확인". 버튼 → 시스템 권한 대화상자 → "앱 사용 중 허용" 뒤 "GPS 찾는 중" → "GPS 잡혔어요"로 다시 탐색. 뒤로 가면 홈 탭 사용 가능. 날씨는 권한 복구 뒤에도 "날씨를 못 가져왔어요"로 남았다(화면을 다시 열면 다시 받는지는 보지 않았다) |
| 21 | PASS | fakeDebug fake 날씨(5.0 m/s 포함) | 측정 모드: 첫 진입에 "바람이 강해요" 한 번 → 뒤로 → 재진입 2회, 앱 강제 종료 뒤 재진입 1회 모두 다시 뜨지 않음. 스테이지 모드(샘플 공간 새 초안): 첫 진입에 한 번 → 재진입 2회 다시 뜨지 않음. !349 수정 확인 |

같은 시각 serverDebug(arm64 설치, 카카오 콘솔에 키 해시 등록 뒤)에서 달리기 전 화면 지도에 카카오 지도 타일과 "내 위치" 핀이 떴다(005 범위 밖 참고).

##### 재부팅 뒤 이어서(14:20~15:00 KST)

노트북 재부팅 뒤 dev `56a33d71f`(14:16 KST)로 fakeDebug를 다시 빌드해(`--max-workers=2`) 덮어 설치했다. 에뮬레이터는 같은 AVD를 `-gpu host -dns-server 8.8.8.8,1.1.1.1 -memory 4096`으로 다시 띄웠다. 스테이지 모드는 다시 `STAGE_WEEK_3X_FRESH` + "실제 시각".

샘플 테스트 공간은 메모리 세션이라 앱 프로세스를 죽이면 일반 계정 공간으로 돌아온다(재진입해도 샘플 초안을 볼 수 없다). 그래서 4번의 "앱 종료"는 시작 화면을 나가 홈 키로 앱을 내리는 것으로 대신했다. 시각은 `settings put global auto_time 0` 뒤 `cmd alarm set-time <epoch ms>`로 기기 시계를 앞으로 옮겼다(앱 `Clock`은 시스템 시계를 따른다).

| 순서 | 결과 | 방법 | 메모 |
| --- | --- | --- | --- |
| 4 | 부분 PASS | 샘플 스테이지 5, 홈 키로 내림 + 기기 시계 이동 | 통증 있음(무릎·종아리)·피로도 2로 체크인(05:55 UTC) → 시작 화면 나가기·홈 키 → +20분 → 다시 열면 "답했어요", 무릎·종아리 선택 유지. 다시 +20분(체크인 40분 뒤) → 체크인이 비어 있고(없어요/있어요 미선택) 강풍 안내도 새 준비로 다시 한 번 뜬다. 프로세스 종료 뒤 재진입은 위 이유로 보지 못했다 |
| 8 | PASS | 샘플 스테이지 5 | "휴대폰만 · 주머니 · 자동 일시정지 켜짐"과 "바꾸기" |
| 9 | PASS | 샘플 스테이지 5 | 바꾸기 → 손 선택. 출발 전 `user_profiles.default_phone_position=POCKET`(준비만 해서는 그대로), 출발 직후 `HAND`, run `phone_position=HAND`, `kind=MAINTENANCE` |
| 26 | PASS | 샘플 공간 설정 탭 | 자동 일시정지 끔 → 시작 화면 요약 "자동 일시정지 꺼짐" |
| 27 | PASS | 샘플 스테이지 5 | 시작 화면 방식 펼침에서 자동 일시정지 켬 → 프로필 `auto_pause=1`(설정도 켜짐), 출발한 run `auto_pause=1` |
| 22 | 참고 | 샘플 스테이지 5 | 위 9번 run의 `run_weather`는 5.0 m/s·280°, 4.1 m/s·290° 두 시간. 기기 시계를 1시간 가까이 옮겨 첫 시간(3.2 m/s)이 지난 시간이 된 영향으로 보이며, 2026-10-30 PASS를 바꾸지 않는다 |
| 24 | 미실행 | - | fakeDebug 날씨는 fake라 오프라인과 무관하게 성공해 "받아 둔 값 표시"를 구분할 수 없다(2026-10-30과 같음) |
| 7 | PASS | fakeDebug 새 계정(002 T089 재실행 계정) | 측정 모드, 워치 미연결·위치 기본값 없음: 주머니·암밴드·손 펼침, 기본 선택 없음, "두는 곳에 따라 케이던스 값이 달라져요", "러닝 시작" 비활성 → 주머니 선택 뒤 활성 |
| 23 | PASS | serverDebug·로컬 서버(기상청 키 없음 → 날씨 실패) | 측정 시작 화면 "날씨를 못 가져왔어요"인 채로 출발 가능. 30초 뒤 끝낸 측정 run의 `run_weather` 0행(2026-10-30에 못 본 빈 목록 확인) |

9번 run 종료 때 확인한 것(005 범위 밖, 고치지 않음):

- 기록 유지(MAINTENANCE) 러닝을 목표 전에 끝내려 하면 확인 화면이 "지금 끝내면 실패로 저장돼요. 기록 도전은 18분을 한 번에 이어 달려야 승급해요."라고 기록 도전 문구를 보인다.
- 러닝 화면 연속 구간 카드는 "연속 구간 1 · 목표 18분 연속"으로 스테이지 5 목표와 맞았다(2026-10-30의 "목표 22:00"은 스테이지 4를 고른 경우라 이번엔 다시 보지 않았다).
- 결과 화면 하단 "홈" 탭을 누르면 홈으로 간다(2026-10-30에 이동하지 않던 현상은 재현되지 않았다).

T066은 워치 행(10·11·11-1·12·13-1·13-2·14·27-1)과 17·24가 남아 완료하지 않는다.

## 중간 실패와 보완

- 실제 Room을 직접 쓰는 app JVM 테스트에 기존 Room 의존성을 명시하고 Gradle이 app 잠금 파일을 재생성했다. 라이브러리 버전은 바꾸지 않았다.
- 도전 fixture의 필수 도전 스테이지, 실제 004 계획 조회에 필요한 사다리의 `appliedProfileGoal`을 보완했다. 운영의 필수값 검사는 완화하지 않았다.
- JUnit 함수 반환형과 비동기 오류·재시도 활성화·GPS 구독 해제 확인 순서를 보완했다. 타임아웃을 늘리거나 실패 검사를 삭제하지 않고 상태 전이를 기다린다.
- 위 실패 뒤 `StartRunIntegrationTest` 2개가 실패·오류 0건으로 재실행됐다. 중간 실패한 실행은 최종 성공 건수에 합산하지 않는다.
- 최종 코드 대조에서 PHONE_WATCH 인터벌의 심박 기준이 기본 null Flow로 남는 연결 누락을 찾았다. 생년 없음·있음의 화면/시작 테스트 2개로 먼저 실패를 재현했다. 005에 공식을 추가하지 않고 app 조립 지점에서 013 `HeartRatePolicy`로 007 입력을 채우도록 보완했다. 별도 주입 기준은 덮어쓰지 않는다.

## 최종 태스크 상태

- 완료: T061·T062·T063·T064·T065·T068·T069. 구현·자동 검증 결과를 커밋했다. T063·T069는 "추가 구현 범위"대로 자동 검증까지이며 실제 전송·센서 성능은 기기 검증으로 남긴다.
- 미완료: T066의 기기·실제 워치·GPS 수동 시나리오. 문서가 생겼다는 이유로 체크박스를 채우지 않는다.
- Jira 상태 변경은 이번 작업에서 하지 않았다.

## 병합 후 버그 보완 — S15P31E104-260

2026-10-26, `origin/dev`의 `f69cd60d`에서 만든 `fix/S15P31E104-260`에서 보완했다. 기존 P8 완료 이슈나 T066 체크박스는 바꾸지 않는다.

### 수정과 회귀 검증 범위

- 체크인 완료 후 화면을 30분 넘게 열어 둔 경우, 시작·워치 전달·재확인에서 오래된 답변을 새 초안으로 초기화하고 재체크인을 요구한다. 종류·단계·방식·휴대폰 위치는 유지한다. 정확히 30분인 경계, 요청 중 만료, 초기화 저장 실패와 재시도, PHONE·WATCH 재체크인 후 성공, 만료 안내와 버튼 비활성화를 검증한다.
- 워치 수신 등록 완료를 기다린 뒤 준비 메시지·시각 보정·측정 시작을 보낸다. 등록 지연 중 전송 차단, 등록 직후 즉시 ACK, 등록 실패·취소·시간 초과 시 정리, 시각 보정 송신 시각에서 등록 대기 시간 제외를 검증한다. 실제 OS 리스너 등록 지연은 테스트 대역으로 제어한다.
- handoff 계약에서 이미 구현된 측정 정책·워치 준비 전달을 미구현으로 적은 내용을 현재 코드와 맞췄다. 시작 요청 필드·메시지 형식·DB 스키마는 바꾸지 않는다.

### 실행 명령과 결과

아래 명령은 `android`에서 실행한다. 로컬 실행에서는 다른 작업의 Gradle 프로세스와 분리한 기존 임시 Gradle 사용자 디렉터리를 추가로 지정했다.

```powershell
.\gradlew.bat :core:domain:ktlintFormat :core:data:ktlintFormat :feature:prerun:ktlintFormat :core:domain:test :core:data:testFakeDebugUnitTest :feature:prerun:testDebugUnitTest :app:testFakeDebugUnitTest :wear:testFakeDebugUnitTest :app:assembleFakeDebug :wear:assembleFakeDebug :core:domain:ktlintCheck :core:data:ktlintCheck :feature:prerun:ktlintCheck :feature:prerun:lintDebug :app:lintFakeDebug --console=plain --max-workers=2 --no-daemon
```

| 대상 | tests | 실패 | 오류 | SKIP |
| --- | ---: | ---: | ---: | ---: |
| core:domain 전체 | 1,438 | 0 | 0 | 1 |
| core:data 전체 | 669 | 0 | 0 | 2 |
| feature:prerun 전체 | 120 | 0 | 0 | 0 |
| app 전체 | 99 | 0 | 0 | 0 |
| wear 전체 | 6 | 0 | 0 | 0 |
| 합계 | 2,332 | 0 | 0 | 3 |

최종 코드로 같은 명령을 다시 실행해 `BUILD SUCCESSFUL`을 확인했다(4분 34초, 700개 태스크 중 38개 실행·662개 UP-TO-DATE). 변경 없는 태스크는 앞선 성공 결과를 재사용했다. 데이터 모듈·앱 테스트와 수정한 시각 보정 회귀 테스트는 재실행했다.

기존 SKIP 3개는 피로 라벨 평가와 core:data의 기존 테스트다. 이번 버그의 새 회귀 테스트 12개는 모두 통과했다. phone·watch fakeDebug APK, 변경 모듈 ktlint, feature:prerun·app 린트도 통과했다. feature:prerun 린트는 issue가 없고 app 린트는 오류 0·기존 경고 5개다. feature:tracking·core:fixtures·서버 테스트는 이번 수정에서 다시 실행하지 않았다.

실제 기기 설치·GPS·Data Layer 통신·워치 재부팅 뒤 보관 검증은 실행하지 않았다. Figma 읽기 도구는 파일 접근 권한 오류로 실패해 기존 오류 표시 영역·레이아웃·디자인 토큰을 유지했다. Figma 원본은 수정하지 않았다. 기존 Codex integration 파일 변경도 이번 수정에 포함하지 않는다.

### 최신 dev 병합 후 통합 검증

013 U3이 들어간 `origin/dev`의 `a394af8b`를 `257157f0`으로 병합했다. `PhoneWatchSessionBridge`와 테스트는 충돌 없이 자동 병합됐으며, 013의 시각 보정 저장 콜백과 이번 등록 완료 대기를 함께 유지한다.

앞선 실행 명령에서 포맷 작업만 제외하고 같은 테스트·APK·ktlint·린트 태스크를 다시 실행했다. 테스트 결과는 아래와 같다.

| 대상 | tests | 실패 | 오류 | SKIP |
| --- | ---: | ---: | ---: | ---: |
| core:domain 전체 | 1,459 | 0 | 0 | 1 |
| core:data 전체 | 707 | 0 | 0 | 2 |
| feature:prerun 전체 | 120 | 0 | 0 | 0 |
| app 전체 | 110 | 0 | 0 | 0 |
| wear 전체 | 25 | 0 | 0 | 0 |
| 합계 | 2,421 | 0 | 0 | 3 |

테스트·phone/watch fakeDebug APK·변경 모듈 ktlint·feature:prerun/app 린트를 포함한 명령은 `BUILD SUCCESSFUL`로 끝났다(11분 32초, 668개 태스크 중 139개 실행·2개 캐시·527개 UP-TO-DATE). feature:prerun 린트는 issue가 없고 app 린트는 오류 0·기존 경고 5개다. Jenkins MR 파이프라인과 실기기 수동 검증을 실행한 결과는 아니다.

### MR !175 리뷰 보완: 실제 등록 어댑터 테스트

`GmsWatchMessageChannel`에 `MessageClient`를 주입하는 internal 생성자를 추가했다. 기존 `Context` 생성자는 그대로 유지하며 실제 앱의 `Wearable.getMessageClient` 생성·송수신 동작은 바꾸지 않는다. 새 의존성은 없다.

`GmsWatchMessageChannelTest`는 Robolectric의 main looper와 실제 Google `TaskCompletionSource`를 제어해 다음 5개 경로를 직접 검증한다. 기존 `WatchMessageInbox` 대역 테스트를 대체하지 않고 어댑터 경계의 검증을 추가한다.

- 등록 Task 완료 전에는 준비를 알리지 않고 성공 후 한 번 알린다.
- 정상 등록 후 구독 취소 시 등록했던 리스너를 해제한다.
- 등록 실패 시 준비를 알리지 않고 오류 종류·메시지를 Flow로 전달하며 리스너를 해제한다.
- 구독 취소 후 Task가 성공하면 준비를 알리지 않고 늦게 등록된 리스너를 다시 해제한다.
- Task 성공 콜백이 main looper에서 대기 중일 때 구독을 취소해도 같은 정리 규칙을 적용한다.

새 테스트 5개는 모두 통과했다. 전체 테스트 결과는 core:domain 1,459개·core:data 712개·feature:prerun 120개·app 110개·wear 25개로 총 2,426개이며 실패·오류 0, 기존 SKIP 3개다. 중간 실패한 테스트 실행을 최종 건수에 합산하지 않는다.

다음 명령은 `BUILD SUCCESSFUL`로 끝났다(5분 19초, 670개 태스크 중 38개 실행·632개 UP-TO-DATE). 변경 없는 테스트는 앞선 성공 결과를 재사용했다. phone/watch APK, core:data ktlint, feature:prerun/app 린트도 통과했다. feature:prerun 린트는 issue가 없고 app 린트는 오류 0·기존 경고 5개다. 무선 통신이나 실기기 검증을 추가로 수행한 것은 아니다.

```powershell
.\gradlew.bat :core:data:ktlintFormat :core:domain:test :core:data:testFakeDebugUnitTest :feature:prerun:testDebugUnitTest :app:testFakeDebugUnitTest :wear:testFakeDebugUnitTest :app:assembleFakeDebug :wear:assembleFakeDebug :core:data:ktlintCheck :feature:prerun:lintDebug :app:lintFakeDebug --console=plain --max-workers=2 --no-daemon
```
