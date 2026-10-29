# 017 기술 결정

기준일: 2026-10-28. 017 spec과 현재 코드 기준. 공통 설정은 [009 research.md](../009-run-result-report/research.md) 5절을 따른다. SDK 확인 항목은 구현 때 검증할 기능이며 지원이 확인됐다는 뜻이 아니다.

## 1. 실시간 경로는 별도 port로 전달한다

- **Decision**: core/domain/tracking에 `LiveRouteReader { val liveRoute: StateFlow<LiveRoute?> }`를 추가하고 production 구현은 ActiveRunSessionHolder 하나로 둔다. RunEngine은 onLocation에서 outcome.store인 점을 저장한 직후, onSplit에서 1km 확정 뒤, SIGNAL_LOST 시작·종료, 이어 달리기 복원 뒤에 발행한다. weak 점은 counted=false 조기 반환 전에 발행해야 한다. 위치가 없을 때 tick에서 발생하는 끊김도 발행 대상이다. 시작은 빈 경로, 종료 clear는 null로 맞춘다. 1초 snapshot과 분리한다.
- **Rationale**: RunSessionReader는 app simulator·watch·fatigue·interval·fixtures 등 구현/fake가 10개 이상이다. 지도 때문에 기존 구현을 모두 바꾸지 않는다. snapshot은 매초 비교·복사하므로 긴 목록을 넣지 않는다. 2시간 약 7,200점은 새 점마다 불변 목록을 만드는 방식으로 시작할 수 있다. 구현 시 계측에 따라 append-only 구조와 size/version 변경 알림으로 바꿀 여지는 남긴다. 구독을 놓쳐도 StateFlow 최신 전체 경로로 복귀한다.
- **Alternatives considered**: snapshot 목록은 매초 비용과 변경 범위를 늘린다. RunSample에 좌표를 넣으면 buffer 120을 넘어 놓친 구간을 복원할 수 없다. Room 중간 저장 관찰은 최대 10초 늦어 SC-001에 맞지 않는다.

## 2. 원본과 표시용 경로를 분리한다

- **Decision**: LiveRoute는 좌표·정확도·epoch ms·paceState·policyTag·weak를 가진 점, SIGNAL_LOST/APP_GAP 시간 범위, 완료한 1km 위치와 그 구간 페이스, 현재 점·방향·GPS 상태를 가진다. tracking 변환기가 SDK 없는 designsystem LiveRouteMapData로 바꾼다. RouteMapData.from처럼 인접 점 사이에 gap이 겹치거나 시각 차가 10초를 넘으면 끊는다. 연속 weak 점은 점선, 색은 paceState와 007 WARMUP/FAST/RECOVERY/COOLDOWN policyTag로 정한다. 목표 페이스가 없으면 기본색이다. 원본 점을 수정하지 않는다.
- **Rationale**: LocationFilter는 정확도가 config.maxAccuracyMeters(현재 20m)를 넘는 점도 저장하지만 거리에서는 제외한다. 지도는 거리·GPS 판정을 다시 하지 않는다. 현재 009 RouteCanvas는 gap을 점선으로, KakaoRouteMap은 회색 선으로 잇는다. 017 FR-003은 연결 자체를 금지하므로 분리 기준만 재사용하고 gap 연결선은 그리지 않는다. 009 동작은 그대로 둔다.
- **Alternatives considered**: 거리로 가상 경로를 만들면 FR-001 위반이다. 009 renderer를 그대로 쓰면 gap 연결과 현재 위치·1km 표시가 요구와 다르다. 원본 축약은 기록·복원에 영향을 준다.

## 3. GPS 끊김과 약함을 구분한다

- **Decision**: mapDotOf의 signalLost→WEAK를 고친다. 권한 없음·위치 서비스 꺼짐은 NONE, 첫 점 전은 SEARCH로 우선 처리한다. 위치가 있으면 filter.signalLost는 마지막 위치의 LOST(회색), 끊김이 아니면서 마지막 저장 점이 weak면 WEAK(주황·넓은 정확도 원)다. 그 외 PREPARING→SEARCH, PAUSED→PAUSE/AUTO_PAUSE, 목표 달성→GOAL, RUNNING→RUN을 유지한다. 방향이 없거나 이동 중이 아니면 부채꼴을 숨긴다.
- **Rationale**: FR-004와 screens/DESIGN의 회색은 끊김에만 쓰는 규칙을 맞춘다. 이번 변경에는 006 화면 동작 변경도 포함한다. 위치 권한·서비스 문제에 따른 기록 중단은 006이 결정하며 지도 선택과 무관하다.
- **Alternatives considered**: 기존 매핑 유지로는 SC-007을 통과할 수 없다. SDK GPS 판정을 따로 쓰면 엔진과 화면 상태가 어긋난다.

## 4. 공용 Kakao 모듈

- **Decision**: 새 Android library :core:map에 KakaoMapInitializer, RouteMapSelector.choose의 조건 판정, 키·플래그 BuildConfig, kakao-maps 의존성, consumer ProGuard를 옮긴다. release의 false·빈 키 고정도 이동한다. MapView resume/pause/finish 연결은 공용 helper로 추출한다. report·tracking이 사용하며 LearnRunApplication의 기존 143행 초기화는 core.map을 호출한다. KakaoMapBuildConfigTest·KakaoMapInitializerTest와 release 테스트 활성화·패키지 필터도 함께 옮긴다.
- **Rationale**: 009와 017의 사용 조건과 release 차단 지점이 하나여야 한다. flag off·키 없음·ABI 미지원이면 초기화와 MapView 생성을 생략한다. report selector는 공용 결과를 결과 화면 renderer로 매핑한다. 009 빈 경로·출발/도착·gap·오류 전환은 기존 회귀 테스트로 지킨다.
- **Alternatives considered**: designsystem에 넣으면 모든 소비 모듈·Preview·Robolectric으로 네이티브 SDK가 번진다. report에 유지하면 tracking→report 의존이 생긴다. 복제하면 조건과 release 차단이 갈라진다.

## 5. KakaoRunMap의 경로와 overlay

- **Decision**: feature/tracking/ui/map/KakaoRunMap은 RouteLine으로 경로를 그린다. 끝난 조각과 N점에 도달한 청크를 고정하고 늘어나는 마지막 청크만 재구성한다. N은 500점 초안이다. 연속 청크는 경계 점 하나를 공유하되 gap은 공유하지 않는다. 색·weak 경계·1km 지점은 보존한다. 점·방향·정확도 원·현재 말풍선·1km 말풍선은 SDK label 대신 Compose overlay로 둔다. RunMap의 점·태그·말풍선 그리기를 designsystem 공용 함수로 추출한다.
- **Rationale**: 매 새 점마다 SDK에 넘기는 양을 제한해 2시간 경로에서도 일반 갱신 비용을 일정하게 유지한다(SC-002). 뒤늦게 열린 gap은 해당 청크만 무효화하고 복원은 한 번 전체 구성한다. 불변 목록 복사·최초 표시까지 O(1)이라고 주장하지 않으며 함께 계측한다. Compose overlay는 기존 상태 모양·접근성·겹침 회피를 공유한다.
- **Alternatives considered**: 009처럼 준비 시 한 번만 그리면 실시간 경로가 갱신되지 않는다. 매번 전체 RouteLine 생성은 긴 기록에 불리하다. LabelOptions는 기존 결과 화면에서 쓰지만 이번 말풍선은 Compose로 통일한다.

**확인 필요(구현 때 2.15.2 문서로 확인)**: RouteLine 마지막 청크 갱신·교체·이전 객체 제거, 색 span·weak 점선 표현. 저장소의 RouteLineOptions/Segment/Style(s) 생성 코드로 갱신 API까지 확정하지 않는다. 지원 방식에 맞춰 마지막 청크를 제거·재생성할 수 있으나 고정 청크는 유지한다.

## 6. 카메라와 가려지지 않는 영역

- **Decision**: 화면 composable state 또는 작은 holder가 follow/free/fit-all을 소유한다. ViewModel에 카메라 객체를 두지 않는다. 작은 지도는 follow·제스처 off, 펼칠 때 fit-all, 손동작 때 free, 내 위치 때 follow와 일시적인 넓은 정확도 원, 접을 때 follow다. fit-all은 새 경로에도 유지한다. 화면 꺼짐·켜짐은 모드를 보존한다. 전체 맞춤은 CameraUpdateFactory.fitMapPoints를 쓰며 위 흐린 띠·아래 시트·옆 여백을 반영한다.
- **Rationale**: follow에서 현재 점 overlay는 가려지지 않는 영역 가운데 고정한다. free/fit-all에서는 지도 좌표를 화면 좌표로 바꾸고 카메라 이동마다 다시 배치한다. 현재 말풍선은 1km 말풍선과 겹치면 비켜 놓는다. 로고·저작권도 카드·시트 밖에 남긴다.
- **Alternatives considered**: 뷰 중심 고정만으로는 비대칭 padTop/padBottom을 반영하지 못한다. free에서 새 점마다 카메라를 옮기면 FR-008 위반이다. ViewModel 소유는 MapView 수명과 화면 상태를 엮는다.

**확인 필요(구현 때 2.15.2 문서로 확인)**: 좌표→화면 변환과 카메라 이동 listener, 사용자 제스처와 프로그램 이동 구분, 작은 지도 제스처 비활성화, 로고·저작권 위치 조절. 비대칭 여백을 반영할 camera padding 또는 center offset도 확인한다. 현재 fitMapPoints 호출은 단일 padding만 쓰므로 비대칭 지원 근거가 아니다.

## 7. 배경 없는 실제 경로 fallback

- **Decision**: RunMap에 RunMapScenery.BLANK와 실제 track 입력을 추가한다. 첫 점 기준 위경도를 동쪽 x·남쪽 y의 로컬 미터로 변환하고 RunMapJumpTrack의 미터→화면 투영을 재사용한다. 조각별로 그려 gap은 잇지 않는다. 점·말풍선·1km·fit·padTop/padBottom/padSide·접근성은 기존 RunMap 구성 요소를 쓴다. meters-only 가상 강변 모드는 출발 전·카운트다운·측정 무효 화면용으로 유지한다. 선택은 core:map availability와 run 중 onMapError로 결정하며 오류 후 같은 run은 fallback을 유지한다.
- **Rationale**: Clarifications는 배경 없는 실제 경로로 확정됐다. 001 결정 전 모든 release 사용자의 기본 화면이다. RunMapJumpTrack 전체를 쓰면 강변과 튐 표시도 나오므로 투영만 추출하고 빈 경로·한 점을 안전하게 처리한다.
- **Alternatives considered**: 가상 강변 fallback은 실제 경로와 맞지 않는다. 결과용 RouteCanvas는 현재 점·카메라 조작·말풍선 계약이 없다. 오류 후 재시도는 펼침·접기 때 renderer가 바뀌어 FR-011을 어긴다.

## 8. 화면 꺼짐·타일 미수신·복원

- **Decision**: ON_PAUSE에서 MapView.pause를 호출하고 Compose 경로 그리기·overlay 애니메이션·SDK 갱신을 멈춘다. 엔진은 계속 기록·발행한다. ON_RESUME에서 최신 경로와 기존 모드로 복귀하고 disposal에서 finish한다. 타일이 없어도 로컬 경로·overlay는 유지하며 onMapError가 오면 fallback으로 바꾼다. 복원은 RunEngine restored.routePoints·segments에서 LiveRoute를 재조립하고 APP_GAP을 추가한 뒤 발행한다.
- **Rationale**: 화면 밖 렌더링은 SC-005에 맞지 않는다. 인터넷 단절은 기록 오류가 아니다. 복원은 중간 저장에 남은 범위만 사용한다. RoutePoint에는 paceState·policyTag, Split에는 완료 좌표가 없다. 새 저장은 두지 않고, 1km 지점은 저장 점을 위치 필터로 다시 돌려 구하며 복원 전 구간은 기본 경로색으로 그린다([data-model.md](data-model.md) 5절).
- **Alternatives considered**: 화면 꺼짐 때 엔진까지 멈추면 006 기록이 끊긴다. 타일 상태로 경로를 비우면 FR-016 위반이다. RunSample replay는 유실된 과거를 복원하지 못한다.

## 9. 좌표 보호와 001 결정

- **Decision**: 좌표를 직접·간접으로 가진 모든 신규 타입은 toString에서 좌표를 숨긴다. RouteMapData처럼 개수만 남긴다. Log/Timber·예외·semantics에 좌표를 넣지 않고 테스트한다. LiveRoute는 in-process StateFlow만 사용하며 서버 DTO에 넣지 않는다. SDK에 넘긴 좌표는 로컬 그리기 전용이고 외부 위치 정보는 타일의 보이는 영역으로 제한한다.
- **Rationale**: 009와 달리 실시간 추종은 현재 위치 범위를 계속 카카오에 전달한다. 이 차이를 001 결정 범위에 추가한다(FR-013, SC-004). 이번 문서는 예외를 승인하지 않는다. release 고정 해제는 core:map 플래그 정책 한 곳에서만 하며 키 공급도 같은 모듈에서 관리한다.
- **Alternatives considered**: 좌표 로그 디버깅은 금지한다. 서버 경유 지도나 좌표 업로드는 필요 없다. feature별 release 허용 정책은 차단 누락을 만든다.

## 10. 검증과 성능 측정

- **Decision**: JVM에서 LiveRoute 조립·발행·복원, 조각 분리·색 span·weak 점선·완료 km·dot mapping·renderer 선택·toString/로그를 검증한다. Robolectric/Compose에서는 상태별 fallback, 오류 후 지도만 교체, 접근성·나머지 조작 유지·run 단위 오류 유지를 확인한다. 실제 SDK는 ARM 실기기로 확인한다. 015 core/simulator와 app debug simulator의 normal-run·gps-outage·interval-run을 활용한다. 성능 방법은 실기기 Compose 계측으로 정한다.
- **Rationale**: 기존 benchmark 변형은 release fallback을 쓰므로 SDK 성능 검증이 아니다. 로컬 debug ARM에서 7,200점·이후 1Hz 입력의 프레임·입력→반영 시간을 재고 같은 입력 fallback과 비교한다. 015로 SC-002와 신호 끊김을 재현하되 SC-006 실제 도로 정합은 실제 달리기로 확인한다. 배터리·계측 절차는 quickstart에 둔다.
- **Alternatives considered**: JVM은 SDK 렌더링 증거가 아니다. 매번 2시간 직접 달리기만으로는 재현이 어렵다. Macrobenchmark 대신 Compose 계측을 택해 release 차단을 풀지 않고 두 renderer를 같은 조건으로 비교한다.
