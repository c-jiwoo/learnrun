# 005 검증 가이드

구현 후 spec의 인수 시나리오와 SC를 확인하는 순서다. 환경 준비는 001 quickstart를 따른다. 004·006 없이 001 fixture와 004 샘플 시나리오만으로 검증한다(US1 Independent Test).

## 1. 순수 규칙 단위 검증

```bash
cd android
./gradlew :core:domain:test --tests "com.learnrun.core.domain.prerun.*"
```

| 케이스 | 기대 | 근거 |
| --- | --- | --- |
| fix 정확도 25m → 18m(나이 1초) | SEARCHING → READY | FR-017, FR-018 |
| 정확도 18m지만 fix 나이 30초(캐시) | SEARCHING | research §1 |
| READY 뒤 정확도 30m 8초 / 12초 | READY 유지 / SEARCHING | research §1 |
| 60초 동안 READY 못 됨 | SLOW, Start 비활성 | FR-020, US3-4 |
| pain 없음·fatigue 없음 | 진행 불가 | FR-006, US1-5 |
| pain 있음·부위 없음·fatigue 3 | 진행 가능 | Edge Cases |
| 체크인 완료 29분 / 31분 뒤 읽기 | 유지 / 만료 | FR-009, US1-6 |
| INTERVAL·측정에서 기본값 WATCH | WATCH 잠금, 펼친 상태 | FR-015, US2-7·9 |
| PHONE·`defaultPhonePosition` null·draft 위치 미선택 | Start 비활성, 시작 요청 생성 거부 | FR-002, FR-012, SC-003 |
| 날씨 fetchedAt 59분 / 61분 | 재사용 / 재요청, 실패 시 Unavailable | FR-027, Edge Cases |
| 질의 위치와 fix가 9km / 11km | 재사용 / 재요청 | FR-028 |
| 풍속 [3.2, 5.0, 4.1] | 강풍 안내 대상 | FR-024 |

## 2. 날씨 서버

```bash
cd server
./gradlew test --tests "com.learnrun.weather.*"
```

기대 결과:
- 서울시청(37.57, 126.98) → 기상청 격자 (60, 127).
- WireMock 기상청 응답의 `WSD`·`VEC`가 `hours[].windSpeedMps`·`windDirectionDegrees`로 정시 오름차순 3개.
- 같은 격자 두 번째 요청은 외부 호출 없이 캐시 응답.
- 외부 503·타임아웃 → 503, 격자 범위 밖 좌표 → 422 `OUT_OF_COVERAGE`.
- 요청 로그에 lat·lon 원문이 남지 않는다.
- 응답이 [contracts/weather-api.yaml](contracts/weather-api.yaml)과 일치.

로컬 수동 확인(서비스 키가 있을 때):

```bash
curl -H "Authorization: Bearer $TOKEN" "http://localhost:8080/api/v1/weather/wind?lat=37.57&lon=126.98"
```

기대 결과: 200, `hours` 3개, `attribution` 포함.

## 3. 화면 시나리오 (debug 앱, fakeDebug)

```bash
cd android
./gradlew :app:installFakeDebug
```

debug 메뉴에서 004 샘플(`STAGE_WEEK_3X_FRESH` 등), `FakeLocationUpdates`(정확도·지연·위치 서비스 켜짐·꺼짐), FakeWeatherApi(성공·실패·지연), 워치 상태를 고른다.

| 순서 | 준비 | 조작 | 기대 결과 | 근거 |
| --- | --- | --- | --- | --- |
| 1 | 현재 스테이지 5, 기록 유지 25분, 7:00~7:30 | 시작 화면 열기 | 종류·목표·페이스·"이번 주 1번째"가 첫 화면에 보임 | US1-1, FR-001 |
| 2 | 1번 | 통증 없음, 피로도 2 | 체크인 저장, 방식 요약으로 이동 | US1-2 |
| 3 | 1번 | 통증 있음 → 무릎·종아리 | 부위 목록 펼침, 복수 선택, 안내 문구 한 번, 진행 가능 | US1-3·4, FR-007 |
| 4 | 3번 | 앱 종료 후 20분 뒤 재진입 / 40분 뒤 재진입 | 값 유지 / 처음부터 | US1-6 |
| 5 | 현재 스테이지 6 | 스테이지 5 기록 유지 선택 → 시작 | 기록 시작 조건 kind=MAINTENANCE, selected=5, current=6, 목표는 스테이지 5 | US1-8, FR-032 |
| 6 | 첫 측정 전 | 스테이지 잠금 화면의 측정 시작 | 측정 모드: 맨 위 003 `FirstAssessmentGuideCard`, 체크인·종류 선택·인터벌 구역 없음, 방식 → GPS로 진행 | US1-7, FR-001·002·003 |
| 6-1 | 온보딩 미완료 / 첫 측정 전 / 측정 뒤 시작 강도 미저장 | 스테이지 시작 화면 진입 | 002로 이동 / 측정 모드 / 003 결과 화면 선택으로 이동 | FR-004 |
| 6-2 | 기록 유지에서 인터벌 선택 | 시작 화면 | 007 인터벌 구역 펼침, 기록 도전으로 바꾸면 접힘, 출발 요청 `policy = INTERVAL` | US1-1, FR-032 |
| 7 | 워치 미연결, `defaultPhonePosition` 없음(처음 사용자), GPS READY | 시작 화면 | 방식 선택 없이 주머니·암밴드·손 펼침, 기본 선택 없음, 케이던스 안내, Start 비활성 | US2-1, FR-012 |
| 7-1 | 7번 | 주머니 선택 | 다른 시작 조건을 모두 만족하면 Start 활성, PHONE 요청 `phonePosition=POCKET` | FR-002, FR-012 |
| 8 | 지난 기록 암밴드 | 시작 화면 | "휴대폰만 · 암밴드 · 자동 일시정지 켜짐" 한 줄, 눌러 펼치면 변경 가능 | US2-2, FR-002 |
| 9 | 8번에서 손 선택 → 출발 | 출발 직후 프로필, 종료 뒤 기록 확인 | 출발 성공 때 profile 기본 HAND, run.phonePosition=HAND. 준비만 하고 나가면 기본값 그대로 | US2-3, FR-013 |
| 10 | 워치 CONNECTED, 지난번 휴대폰+워치 | 방식 펼침 | 세 방식, 휴대폰+워치 선택됨, 위치 묻지 않음, "케이던스와 심박은 워치로 재요" | US2-4·5 |
| 11 | 워치 CONNECTED | 워치만 → 확인 | GPS 대기 없음, 워치로 전달, "워치에서 시작해 주세요" | US2-6, FR-016 |
| 11-1 | 11번 + RESERVED 재측정 교체 예약 | 워치만 → 확인 | 004 `prepareStart(mode = WATCH)`가 교체를 적용하고 새 사다리 목표가 워치로 감 | FR-016 |
| 12 | 오늘 인터벌 | 방식 펼침 | 워치만 잠금, "인터벌은 휴대폰을 들고 달려야 해요" | US2-7 |
| 13-1 | 워치 NO_PERMISSION | 방식 펼침 | 워치 방식 두 개 잠금, "워치에서 측정 권한을 허용해 주세요"와 설정 이동 | US2-8, FR-011 |
| 13-2 | 워치 DISCONNECTED | 방식 펼침 | 워치 방식 두 개 잠금, "워치 연결이 끊겼어요"와 설정 이동 | US2-8, FR-011 |
| 14 | 재측정, 기본값 워치만 | 측정 모드 열기 | 워치만 잠금, 펼친 상태, "실력 재기는 휴대폰을 들고 달려야 해요" | US2-9 |
| 15 | GPS 없음 | 시작 화면 | Start 잠금, "GPS를 찾는 중이에요" | US3-1 |
| 16 | 15번 | Fake fix 정확도 15m 주입 | Start 자동 활성, "잡혔어요", 첫 구간 튐 안내 한 번 | US3-2·3 |
| 17 | GPS 없음 60초 | 대기 | "하늘이 보이는 곳으로 나가 보세요", Start 잠금 | US3-4 |
| 18 | 위치 권한 NONE / 위치 서비스 꺼짐 | 스테이지·측정 시작 화면 | Start 자리에 권한 카드, 재요청·설정 이동, 뒤로 가 기록·설정 사용 가능, 허용 후 돌아오면 GPS 재탐색 | US3-5, FR-021 |
| 19 | 16번 | 뒤로 가기 | 위치 요청 해제(`FakeLocationUpdates` 구독 0) | FR-022 |
| 20 | Fake 날씨 성공 | 시작 화면 | 3시간 풍속·풍향 표시 | US4-1 |
| 21 | 풍속 6m/s 포함 | 화면 재진입 2회 | 강풍 안내는 이 준비에서 한 번만 | US4-2, SC-005 |
| 22 | 20번 | 출발 → 종료 | run.weather에 같은 시간별 값 | US4-3, FR-025 |
| 23 | Fake 날씨 실패·오프라인 | 시작 화면 → 출발 | "날씨를 못 가져왔어요", 시작 가능, run.weather 빈 목록 | US4-4, SC-007 |
| 24 | 30분 전에 받은 날씨, 오프라인 | 재진입 | 받아 둔 값 표시 | US4-5 |
| 25 | 신규 설치 | 시작 화면 | 자동 일시정지 켜짐 | US5-1 |
| 26 | 설정에서 끔 | 시작 화면 | 꺼짐 | US5-2 |
| 27 | 시작 화면에서 켬 | 출발 후 설정 확인 | run 시작 조건 autoPause=true, 설정도 켜짐 | US5-3, FR-031 |
| 27-1 | 워치 CONNECTED, PHONE_WATCH, 체크인·GPS 준비 완료 | 시작 응답을 지연한 006 controller 대역으로 출발 | 응답 대기 중 "워치 연결을 확인하고 있어요", Start 비활성. 성공·실패·취소 후 문구 해제. PHONE·미연결로 유효 방식이 PHONE인 시작에는 표시하지 않음 | FR-033, T068 |

27-1의 대역 테스트는 013 U2 병합 전에 실행할 수 있다. 실제 워치 측정 시작 확인·최대 10초 뒤 PHONE fallback·006 러닝 화면 안내는 013 U2 병합 후 실제 어댑터로 별도 확인하며, 005가 타이머나 fallback을 중복 구현하지 않는다.

### US1 자동 검증 범위

Windows PowerShell에서 기기 없이 검증한다.

```powershell
cd android
.\gradlew.bat :feature:prerun:testDebugUnitTest :app:testFakeDebugUnitTest :core:designsystem:testDebugUnitTest :app:assembleFakeDebug
```

- `PreRunIntervalPlanTest`·`PreRunIntervalScreenTest`: 004의 인터벌 선택 해석만 fake로 주입하고 실제 007 `IntervalPlanner`로 구성 생성·도전 전환 시 제거를 확인한다. 013 심박 기준이 없는 PHONE_WATCH는 임의 값으로 보완하지 않고 오류로 막는다.
- `PreRunStartFlowTest`·`PreRunStartNavigationTest`: 실제 005 ViewModel·요청 팩토리·StartRun을 fake 006에 연결한다. 필수 응답·PHONE 위치·GPS 준비 조건, 중복 시작, 계획 재조회, 실패 보존·재시도, 성공 후 초안 삭제·화면 이동을 확인한다. 006이 먼저 화면을 전환해도 정리가 끝나는지 검증한다.
- US1 테스트에서는 GPS READY를 주입한다. 실제 앱은 US3에서 연결한 `GpsFixMonitor`(006 `LocationUpdates`)로 GPS를 판정하며, READY 전에는 시작을 허용하지 않는다. 휴대폰 위치 선택 UI는 US2 범위다.
- 실제 인터벌 선택 노출·최종 시작 조건 해석은 004 Phase 7, 실제 측정 시작은 ASSESSMENT RunPolicy 어댑터가 필요하다. 해당 스펙의 구현을 대신하지 않으며 실제 연동 검증은 Polish T061·T062에 남긴다.

### US3 독립 작업 검증 범위

U2 MR 병합을 기다리는 동안 T036·T038·T040·T041을 먼저 구현했다. 다음 명령은 Android 폴더에서 실행한다.

```powershell
.\gradlew.bat :core:domain:test --tests "com.learnrun.core.domain.prerun.*" :feature:prerun:testDebugUnitTest :app:testFakeDebugUnitTest :app:assembleFakeDebug :core:domain:ktlintCheck :feature:prerun:ktlintCheck
```

- `GpsReadinessEvaluatorTest`: 정확도 20m·fix 나이 5초 경계, 오래된 캐시·미래 시각·비정상 정확도 거부, READY 이탈 10초 유예, 60초 탐색 안내, 권한·서비스 복구와 화면 재진입 시 타이머 초기화를 검증한다. 시각은 elapsedRealtime 나노초를 사용하고 테스트에서는 가상 시각을 주입한다.
- `PreRunLocationAvailabilityTest`·`PreRunStartFlowTest`: 006 `LocationUpdates.availability()`의 OFF를 스테이지·측정 준비 상태에 반영하고, READY 입력이 있어도 위치 서비스 OFF에서는 시작하지 못하는지 확인한다. 서비스가 켜졌다는 이유만으로 READY를 만들지 않는다.
- `StartGateTest`·`PreRunStartFlowTest`: PHONE·PHONE_WATCH의 READY 외 모든 GPS 상태에서 요청 생성과 버튼을 차단하며, READY여도 PHONE 위치·체크인 확인이 없으면 시작하지 못하는지 검증한다.
- 실제 위치 구독·lifecycle·권한 카드·안내 UI는 T037·T039·T042~T044에서 연결했다(아래 "US3 GPS 연결 검증").
- T067에서 006 RunSession 계약 1.2.0을 보완했다. `RunSessionController.start` 성공과 `Started`는 해당 추적 구독의 실제 OS 요청 등록 완료 뒤에만 나오므로 이를 GPS 인계 신호로 쓸 수 있다. 첫 fix는 기다리지 않는다. 등록 실패·신호 없이 구독 종료·5초 시간 초과·대기 중 취소의 종료 정리와 005 실패 시 draft 보존을 단위 테스트로 확인한다. 실제 준비 GPS 해제·lifecycle 연결은 아직 T037·T042·T062에 남아 있다.

T067 검증 명령(2026-10-22, 통과):

```powershell
.\gradlew.bat :core:domain:test :feature:tracking:testDebugUnitTest :feature:prerun:testDebugUnitTest :app:testFakeDebugUnitTest :app:assembleFakeDebug :core:domain:ktlintCheck :core:fixtures:ktlintCheck :core:data:ktlintCheck :feature:tracking:ktlintCheck :feature:prerun:ktlintCheck :app:ktlintCheck --console=plain --max-workers=2 --no-daemon
```

실제 controller·Room은 앱 JVM 테스트에서 확인했고 위치 등록 응답은 fake로 제어했다. 실제 Fused provider 등록·해제와 화면 이탈 시 인계는 실기기 또는 에뮬레이터 검증 전이다.

### US3 GPS 연결 검증(T037·T039·T042~T044)

`PreRunGpsMonitor` port와 `GpsFixMonitor`(core:data)가 006 `LocationUpdates`로 GPS를 판정하고, 화면 `repeatOnLifecycle(STARTED)`에서만 준비 위치를 구독한다. 006 시작이 성공한 뒤에만 준비 구독을 끊는다. 권한이 없거나 위치 서비스가 꺼지면 위치 구독을 풀고 시작 자리에 권한 카드를 둔다. WATCH는 휴대폰 GPS를 구독하지 않는다. 검증 명령(2026-10-22, 통과):

```powershell
.\gradlew.bat :core:data:testFakeDebugUnitTest --tests "com.learnrun.core.data.prerun.location.GpsFixMonitorTest" :core:domain:test :feature:tracking:testDebugUnitTest :feature:prerun:testDebugUnitTest :app:testFakeDebugUnitTest :app:assembleFakeDebug :feature:prerun:assembleDebugAndroidTest :core:domain:ktlintCheck :core:data:ktlintCheck :feature:prerun:ktlintCheck :app:ktlintCheck --console=plain --max-workers=2 --no-daemon
.\gradlew.bat :feature:prerun:lintDebug :core:data:lintFakeDebug :core:domain:lint :app:lintFakeDebug
```

- `GpsFixMonitorTest`: 수집하는 동안에만 위치를 구독하고 취소하면 바로 해제한다. 워치만·권한 없음은 구독하지 않고 권한이 돌아오면 새로 탐색한다. 위치 요청 예외는 READY로 숨기지 않고 권한 상태와 오류로 알린다.
- `PreRunGpsLifecycleTest`: STARTED에서 구독하고 STOP에서 해제하며, 재진입해도 첫 구간 안내를 반복하지 않는다. 006이 위치 요청 등록 성공을 확인할 때까지 준비 GPS를 유지하고 성공 뒤 해제한다.
- `IntervalStartCompatibilityTest`: 실제 controller·Room·Default 엔진을 연결하므로 가상 시간을 건너뛰는 `runTest` 대신 `runBlocking`으로 등록 대기를 확인한다. 위치 등록이 100ms 늦어져도 시작하는 회귀 테스트를 포함하며 각 테스트의 실행 상한은 60초다. runner의 등록 시간 초과 처리(5초 대기를 한 번 더 기다린 뒤 실패, 두 번째 대기 안 등록은 시작)는 `RunEngineRunnerTest`에서 가상 시간으로 별도 검증한다.
- `GpsStartBarTest`(Robolectric): 찾는 중 → 잡힘 → 느림 상태에 따라 추가 조작 없이 시작 버튼이 바뀌고, 권한·위치 서비스 카드는 스테이지·측정 두 모드에서 시작만 막는다. 같은 이름의 계측 테스트(`src/androidTest`)는 APK 빌드만 확인했다.
- US2 병합 뒤 `PreRunGpsLifecycleTest`에서 `runModeSummary.mode`를 따라 GPS를 감시하는지 확인했다. 미페어링이면 저장 기본값 WATCH 대신 유효 방식 PHONE을 사용하고, WATCH에서는 휴대폰 GPS를 해제하며, PHONE_WATCH로 돌아오면 SEARCHING부터 다시 시작한다.
- `PreRunStartNavigationTest`: 실제 휴대폰 위치 선택 UI와 GPS 시작 바를 함께 연결했다. 위치를 선택해도 SEARCHING에서는 시작할 수 없고, READY가 되면 선택값으로 006 요청을 보낸다. WATCH는 휴대폰 위치 권한 없이 전송 안내를 남기며, 위치 서비스 OFF 카드의 시스템 설정 이동도 유지한다.
- 연결된 기기·에뮬레이터가 없어 계측 테스트 실행과 실제 GPS 확인은 하지 않았다.

Jenkins #56 회귀 확인(2026-10-23): 실제 위치 등록을 100ms 늦추면 기존 `runTest`가 `LOCATION_REGISTRATION_FAILED`로 실패했고, 시간 기준을 맞춘 뒤 같은 테스트가 통과했다. `IntervalStartCompatibilityTest` 6개를 별도로 재실행해 실패·오류 0건을 확인했다.

Jenkins와 같은 전체 Android 명령(`lint ktlintCheck :core:domain:test :core:fixtures:test testFakeDebugUnitTest testDebugUnitTest :app:assembleFakeDebug :wear:assembleFakeDebug`)도 실행했으나 전체 성공은 아니다. 이번에 변경하지 않은 `feature:report`의 `CardImageTest` 2개에서 FileProvider 경로와 사진 디코딩 오류가 발생했다. U3 관련 app·tracking·prerun 테스트 결과와 구분하며, Jenkins 재실행 결과는 push 후 확인한다.

관련 범위 재검증은 통과했다(app·tracking·prerun 합계 245개, 실패·오류 0건):

```powershell
.\gradlew.bat :app:testFakeDebugUnitTest :feature:tracking:testDebugUnitTest :feature:prerun:testDebugUnitTest :app:ktlintCheck :app:lintFakeDebug :app:assembleFakeDebug :wear:assembleFakeDebug --console=plain --max-workers=2 --no-daemon
```
### US2 자동 검증 범위

```powershell
cd android
.\gradlew.bat :core:domain:test --tests "com.learnrun.core.domain.prerun.*"
.\gradlew.bat :feature:prerun:testDebugUnitTest :app:testFakeDebugUnitTest :core:designsystem:testDebugUnitTest :app:assembleFakeDebug
```

- `RunModePolicyTest`: 미페어링 PHONE 고정, 권한 없음·끊김의 워치 방식 잠금, 인터벌·측정의 WATCH 잠금, 위치 미선택 시 펼침을 검증한다. 잠긴 WATCH 기본값은 자동으로 다른 방식으로 바꾸지 않는다.
- `RunModeSectionTest`·`PreRunRunModeFlowTest`: 실제 ViewModel·초안 세션과 013 `FakeWatchStatusProvider`를 연결해 위치 선택 전 시작 차단, 선택값 저장, 요약 펼침, PHONE_WATCH의 위치 숨김, 잠금 이유·설정 이동, WATCH에서 인터벌로 변경할 때 다시 선택하는 흐름을 검증한다. UI 테스트는 기기 없이 Robolectric에서 실행한다.
- `StartRunPhonePositionDefaultTest`: 출발 성공 후에만 방식·위치를 patch하며, 실패·취소 시 기본값을 보존한다. PHONE_WATCH는 기존 휴대폰 위치 기본값을 지우지 않는다. 기본값 저장 실패는 이미 성공한 러닝의 재시작을 허용하지 않는다.
- `SendToWatchTest`·`PreRunStartNavigationTest`: 휴대폰 GPS·위치 권한 없이 WATCH 요청을 만들고, 004 `prepareStart`의 같은 runId·교체 반영 snapshot을 013에 전달한다. 전송 재시도는 준비값이 같으면 같은 runId·snapshot을 사용한다. 성공 후 안내를 표시하며 006 시작이나 러닝 화면 이동은 하지 않는다.
- 실제 워치 연결·전송 어댑터는 013 후속 구현 범위다. app의 `preRunWatchStatus`·`preRunWatchSender` 주입 자리를 제공하고, 어댑터가 없으면 미페어링으로 처리한다. production에 Fake를 넣지 않는다. 실제 워치 전달은 013 구현 후 T061·T062에서 확인한다.
- 휴대폰 GPS 감시는 US3의 `GpsFixMonitor`로 연결한다. UI 테스트의 READY 주입을 production 기본값으로 바꾸지 않는다. 자동 일시정지는 US2에서 현재 값을 요약하며, 설정 편집 연결은 US5에서 진행한다.

### US2·US3 통합 검증

2026-10-23에 U2 MR !120이 병합된 dev를 반영했다. domain 1,316개·tracking 109개·prerun 89개·app 69개 테스트에서 실패·오류 0건을 확인했다. 위치 등록 대기 회귀 테스트를 포함하며, 실제 GPS·워치 및 계측 테스트 실행은 이 결과에 포함하지 않는다.

## 4. 성과 지표

- SC-002: 3절 15~18번에서 READY 전 Start 활성 0건. 추가로 READY가 아닌 상태에서는 `PreRunStartRequestFactory`·`StartRun`이 시작 요청을 만들지 않는 단위 테스트.
- SC-003: PHONE + phonePosition null에서는 `PreRunStartRequestFactory`가 요청을 만들지 않는지 확인하고, 출발한 모든 fixture run에 checkIn(측정 제외, `painAreas` 목록)·mode·autoPause, PHONE이면 phonePosition이 있는지 Room 조회 테스트로 확인.
- SC-005: 안내 3종 노출 기록이 draft당 최대 1회(강풍 안내는 재진입·재요청 뒤에도 한 번).
- SC-001·SC-004·SC-006: 사용성 테스트와 운영 지표(체크인 완료까지 시간, 날씨 표시율, 방식 변경 없이 진행 비율)로 측정한다.

P8의 `PreRunMetric` 로컬 로그에는 선택 완료 시간(`SelectionReady.elapsedMs`)과 시작 성공 때 기본값 유지 여부(`Started`)가 남는다. 선택 시간은 GPS 준비 여부를 무시하고 계산하며 화면 밖 시간을 뺀다. 실패·중복 출발에는 성공 이벤트를 남기지 않는다. `adb logcat -s PreRunMetric`으로 확인한다. 사용자 식별자·좌표·체크인 답변은 기록하지 않으며, 운영 수치 달성 여부와 두 번째 러닝 이후 표본 집계는 별도 검증한다. 전체 결과와 미실행 항목은 [verification.md](verification.md)에 둔다.
