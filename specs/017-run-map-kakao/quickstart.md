# 017 검증 시나리오

구현 후 실행할 절차다. 이번 plan 단계에서 테스트를 실행했거나 SDK 동작을 확인했다는 뜻은 아니다. 모델은 [data-model.md](data-model.md), 화면·모듈 경계는 [contracts/live-route-map.md](contracts/live-route-map.md)를 따른다.

## 1. 로컬 설정

JDK 21과 Android SDK 37, ARM Android 실기기(minSdk 28 이상)를 준비한다. core/domain의 jvmToolchain은 21이고 바이트코드 target은 17이다. 일반 JVM·Robolectric·x86_64 에뮬레이터 검증은 키 없이 fallback으로 실행한다.

009 quickstart와 같은 키를 `android/local.properties`에 넣는다. 파일·키는 커밋하지 않는다.

```properties
learnrun.kakaoNativeAppKey=<네이티브 앱 키>
learnrun.kakaoMapEnabled=true
```

같은 이름의 Gradle property가 있으면 local.properties보다 우선한다. 설정을 바꾼 뒤 다시 빌드한다. 기본 플래그는 false다. 001 결정 전 release는 입력값에 관계없이 false·빈 키라 모든 사용자가 배경 없는 실제 경로 fallback을 본다. app benchmark 변형도 release 의존성을 쓰므로 Kakao 성능 검증에 사용하지 않는다.

카카오 개발자 콘솔에 앱의 Android 패키지와 사용하는 서명의 키 해시를 등록한다. 콘솔 절차·약관·쿼터는 구현 전에 확인한다. 키·플래그를 켠 로컬 debug 빌드만 실제 지도 검증에 쓴다. 설정의 소유 모듈은 이번 구현에서 feature/report에서 core/map으로 이동한다.

## 2. 테스트 명령

Android library는 variant별 testDebugUnitTest, 순수 JVM domain은 test를 사용한다. 아래 core:map 명령은 새 모듈과 release 테스트 설정을 옮긴 뒤 실행한다. 현재 저장소에 이미 있는 태스크라고 가정하지 않는다. report의 기존 release BuildConfig 테스트 활성화와 필터를 core:map 패키지로 옮겨야 한다.

```bash
cd android
./gradlew :core:domain:test
./gradlew :core:map:testDebugUnitTest :core:map:testReleaseUnitTest
./gradlew :feature:tracking:testDebugUnitTest :core:designsystem:testDebugUnitTest :feature:report:testDebugUnitTest
./gradlew :feature:tracking:connectedDebugAndroidTest :core:designsystem:connectedDebugAndroidTest
```

Windows PowerShell에서는 `./gradlew` 대신 `.\gradlew.bat`를 쓴다. tracking·designsystem·report의 현재 build.gradle.kts에는 Android library·JUnit5·Robolectric/Compose 설정이 있다. 실제 기기의 Compose UI 검증은 connectedDebugAndroidTest로 구분한다. 신규 모듈 구현 후 `:core:map:tasks --all`로 variant 태스크를 확인한다.

| 테스트 범위 | 기대 결과 |
| --- | --- |
| LiveRoute 조립·발행 | store 점, weak 조기 반환, 1km 완료, tick 신호 끊김·회복, 복원·clear에서 최신 값 발행. snapshot에 목록 없음 |
| 조각 분리 | gap 중첩·열린 gap·APP_GAP·10초 초과 분리. 정확히 10초 경계 확인. 끊긴 구간 연결선 0개 |
| 색·weak | paceState·정책 구간 경계 보존, 목표 없는 기본색, 연속 weak 점선, 정확도 20m/초과 경계 |
| 1km | 완료 구간만 marker, onSplit 마지막 점에 연결, 해당 구간 페이스, null 페이스로 marker 순서가 밀리지 않음 |
| 현재 상태 | SEARCH·RUN·PAUSE·AUTO_PAUSE·WEAK·LOST·GOAL·NONE 매핑, LOST 회색·마지막 위치 유지 |
| 선택·오류 | 공용 조건 행렬, release false·빈 키 고정, onMapError 후 같은 run latch 유지, 새 run 초기화 |
| 복원 | 저장 경로·gap·APP_GAP·이후 점 추가. 1km 위치·페이스가 종료 전과 같고 복원 전 구간은 기본 경로색 |
| 개인정보 | 모든 중첩 좌표 타입 toString 숨김. 정상·오류 경로의 Log/Timber 출력에 좌표 없음 |
| Compose/Robolectric | 상태별 fallback, 접근성 문장, 지도 오류 때 다른 블록과 조작 유지, 빈 경로·한 점 |
| 009 회귀 | 초기화·선택·release 정책·빈 경로·출발/도착·기존 gap 표시·오류 fallback 동일 |

## 3. 화면 시나리오

두 renderer에 같은 위치·시각·상태 입력을 넣고 지도 없는 기록 결과와 비교한다. 테스트 대역으로 오류를 주입할 수 있게 해 키 인증 실패만으로 모든 오류를 재현하지 않는다.

| 시나리오 | 입력·방법 | 기대 결과 / 기준 |
| --- | --- | --- |
| flag on | 키·지원 ARM·초기화 성공인 debug | 실제 지도, 새 위치 1초 이내 경로·점 반영(SC-001) |
| flag off / 키 없음 | 각각 분리해 재빌드 | SDK 초기화·MapView 생성 없이 BLANK 실제 경로 |
| release | 로컬 설정 true인 상태에서 release BuildConfig 테스트 | false·빈 키, 항상 fallback. 001 승인 전 차단 유지 |
| 에뮬레이터 | x86_64, 키·flag on 조합도 확인 | fallback, 네이티브 로딩 실패로 앱 종료 없음 |
| 초기화·인증 실패 | initializer 대역 실패 / 실제 잘못 등록된 키 | 1초 이내 fallback, 나머지 화면을 기다리게 하지 않음(SC-003) |
| 달리는 중 map error | 정상 표시 후 onMapError 주입 | 지도만 교체. 펼침·접기·화면 꺼짐·켜짐 후에도 같은 run은 fallback |
| 첫 위치·한 점 | 빈 경로 후 한 점 | SEARCH에서 위치 점·말풍선·가짜 경로 없음. 첫 점 이후 그 위치 표시, 선·km 없음 |
| 상태별 표시 | 정상·직접/자동 일시정지·약함·끊김·목표 달성 | 기존 모양·태그·접근성 일치, 끊김만 회색(SC-007) |
| 작은 지도 | 드래그·핀치 시도 | follow 유지, 가려지지 않는 영역 가운데 점 |
| 펼친 지도 | 3km 이상 경로, 열기→조작→내 위치→접기 | fit-all→free→follow→follow. 실제 완료 km와 그 구간 페이스, 겹친 현재 말풍선 회피 |
| 업체 표기 | 작은/펼친 화면·큰 글꼴·좁은 화면 | 로고·저작권을 카드·시트·말풍선이 가리지 않음(FR-014) |
| 화면 off | 화면 끄고 입력 계속, 다시 켜기 | off 중 지도 그리기 0회, 누적 경로 반영·이전 모드 유지(SC-005) |
| offline | 지도 준비 후 네트워크 차단·위치 입력 유지 | 타일이 없어도 경로·점 갱신. SDK가 오류를 내면 fallback에서 계속(FR-016) |
| resumed run | checkpoint 뒤 프로세스 종료→006 이어 달리기 | 저장 점·상태 복원, APP_GAP 연결선 없음, 이후 점 추가(FR-017) |
| 권한 회수·위치 off | 기록 중 OS 설정 변경 | 006 기록 중단·이유 안내, 위치 숨김. 지도 fallback이 기록을 재개하지 않음(FR-018) |
| 인터벌 | 015 interval-run | WARMUP/FAST/RECOVERY/COOLDOWN 색과 gap 분리, 기존 코칭 유지 |
| 2시간 simulation | 약 7,200점 후 1Hz 입력·지도 조작 | 1초 이상 멎음·1초 초과 조작 지연 0건(SC-002) |

오류 전후 거리·시간은 같은 입력의 지도 없는 실행과 같아야 하고 코칭 누락·러닝 조작 실패는 0건이어야 한다. 수치 표시뿐 아니라 pause/resume/finish 호출과 이벤트도 비교한다. 일시정지 중 지도 때문에 거리나 경로를 임의로 늘리지 않는다.

## 4. 015 재현 시나리오와 ARM 수동 확인

기존 자원은 `android/core/simulator/src/main/resources/scenarios/normal-run.json`, `gps-outage.json`, `interval-run.json`이다. 입력·재생은 core/simulator와 `android/app/src/debug/kotlin/com/learnrun/app/simulator/`의 SimulatorScreen·SimulatorInputBridge·SimulatorSession을 사용한다. RunSessionReader에 경로를 추가하는 대신 실제 엔진이 ActiveRunSessionHolder에 발행한 LiveRoute를 화면에 연결했는지 확인한다. RunDemo의 가짜 kilometerPaces는 실측 검증에 쓰지 않는다.

1. normal-run의 seed·clock·코스·입력을 고정해 두 renderer와 지도 없는 실행을 비교한다.
2. gps-outage로 신호 없음→LOST→회복을 재생한다. 열린 gap과 닫힌 gap 모두 연결선이 없어야 한다. 추가 weak 정확도 입력으로 주황 점·점선과 LOST를 구분한다.
3. 2시간용 파생 시나리오는 구현 때 만든다. endAtMs를 최소 7,200,000ms로 늘리고 조기 FINISH 이벤트·목표·코스 반복 횟수도 맞춘다. 기존 짧은 시나리오가 그대로 2시간 실행된다고 가정하지 않는다. 경로 준비는 배속으로 할 수 있지만 측정 구간은 실제 시간 1Hz로 재생한다.
4. ARM 실기기의 로컬 debug 지도에서 실제 도로·하천변을 달려 GPS 정상 경로와 점이 실제 위치에 겹치는지 확인한다. 끊김을 가로지르는 선은 0개여야 한다(SC-006). 시뮬레이터 재현만으로 실제 도로 정합을 통과 처리하지 않는다.

**확인 필요(구현 때 2.15.2 문서로 확인)**: 제스처 off·로고 위치·화면 좌표 변환·카메라 listener·비대칭 중심/여백·RouteLine 갱신과 점선. API 확인 후 위 시나리오를 ARM에서 직접 확인한다.

## 5. 성능과 화면 꺼짐 계측

성능은 Macrobenchmark 대신 실기기 Compose 계측을 사용한다. 같은 ARM 기기·OS·빌드 조건에서 Kakao on과 fallback을 각각 실행한다. 기기 모델·API·빌드·시나리오 seed·점 수를 남긴다.

- 2시간 약 7,200점 경로를 준비하고 이후 최소 5분 동안 1Hz로 추가한다. 작은 지도 갱신, 펼침, 끌기·확대, 내 위치, pause/resume을 반복한다.
- 위치 입력 시각→경로/점 표시 시각, map error→fallback 첫 표시, 터치→화면 반응을 단조 시계로 잰다. Compose draw 계측과 Android 프레임 trace를 함께 써 MapView 지연을 놓치지 않는다. 중앙값·P90·최댓값과 1초 임계값 위반 수를 남긴다. SC-001·003은 1초 이내, SC-002는 멎음 1초 이상/조작 1초 초과 0건이다.
- SDK에 재전달한 점 수와 청크 재구성 횟수를 함께 센다. 일반 append는 마지막 500점 초안 청크 이내로 제한되는지 확인한다. gap 소급 분리·복원 전체 구성은 별도 표본으로 잰다. 원본 점·색 경계·gap·km 보존도 함께 검사한다.
- SC-005는 같은 기기에서 충전선을 뺀 상태로 같은 입력을 60분 재생한다. 지도 없는 기준 실행과 지도 사용 실행을 각각 최소 3회 번갈아 측정하고 시작 배터리·온도·백그라운드 앱 조건을 맞춘다. ON_PAUSE 이후 Compose draw·overlay animation·SDK 렌더 trace가 0회인지 확인한다. 엔진 샘플·거리·시간은 계속 누적돼야 한다.
- 배터리는 Android 배터리 사용 계측으로 소모량과 반복 편차를 비교한다. 지도 렌더링의 추가 소모가 없어야 한다. 기기 계측 해상도·편차 때문에 판단할 수 없으면 미확인으로 남기며, 단순 잔량 퍼센트 동일만으로 통과 처리하지 않는다. SDK 렌더링 계측 지점 확보도 구현 검증에 포함한다.

## 6. 개인정보 검증과 결과 기록

정상·fallback·지도 오류·화면 꺼짐·복원 각각에서 앱 로그와 네트워크 기록을 확인한다. 좌표가 Log/Timber·우리 서버·지도 이외 요청에 나타난 경우는 0건이어야 한다. 지도 제공 측에도 타일의 보이는 영역 외 위치 정보가 없어야 한다(SC-004). SDK의 숨은 통계·로그 전송은 약관·문서와 실측으로 확인하고 암호화 트래픽 때문에 확인하지 못한 항목은 미확인으로 남긴다. 테스트 증거에 개인 실측 좌표를 복사하지 않는다.

구현 검증 결과는 당시 작업의 검증 기록에 명령·일시·기기·통과/실패 수·지연 최댓값·배터리 편차·미확인 항목을 적는다. 이번 문서 작업에서는 결과 파일을 추가하지 않는다. 001의 타일·실시간 위치 범위 전달 결정, SDK 약관·쿼터·R8 호환성, 복원용 로컬 메타데이터 저장 범위는 구현 전 확인 대상으로 유지한다.
