# 017 실시간 경로 지도 계약 1.0.0

006 엔진이 발행하는 경로와 작은 지도·펼친 지도가 읽는 값을 정한다. 서버 API 계약은 추가하지 않는다. 모델 상세는 [data-model.md](../data-model.md), 결정 근거는 [research.md](../research.md)를 따른다. 아래 신규 함수 이름은 앱 내부 계약 초안이다.

## 1. LiveRouteReader — core/domain/tracking

```kotlin
interface LiveRouteReader {
    val liveRoute: StateFlow<LiveRoute?>
}
```

production 구현은 ActiveRunSessionHolder만 둔다. RunSessionReader에는 필드를 추가하지 않는다. Hilt에서 같은 holder 인스턴스를 두 port에 연결한다. RunEngine만 경로를 발행하고 화면은 수정할 수 없다.

| 항목 | 계약 |
| --- | --- |
| LiveRoute 필드 | runId, points, gaps, kilometers, current |
| LiveRoutePoint 필드 | lat, lon, accuracyMeters, atEpochMs, paceState: PaceState?, policyTag: String?, weak: Boolean |
| gaps | SIGNAL_LOST·APP_GAP epoch-ms 범위. 열린 종료는 null |
| kilometers | 완료한 1km 번호·onSplit 시점 마지막 저장 좌표·해당 Split 페이스 |
| current | 마지막 점·heading·GPS 상태. 첫 점 전에는 좌표 없음 |
| null | 활성 run 없음. 시작은 빈 경로, 종료 clear 때 null |
| 발행 시점 | onLocation store, onSplit, 신호 끊김 시작/종료, 이어 달리기 복원 |
| 원본 보호 | 불변 목록, 원본 좌표·거리·페이스 변경 없음. UI는 GPS 판정을 새로 하지 않음 |
| 개인정보 | 모든 좌표 보유 타입 toString 숨김. 로그·서버 DTO 금지 |

weak는 accuracyMeters가 config.maxAccuracyMeters(현재 20m)를 넘는 저장 점이다. 거리 계산에서 제외하지만 표시에는 남긴다. 복원은 restored.routePoints·segments와 APP_GAP을 사용한다. 새 저장은 두지 않는다. 1km 지점은 저장 점을 위치 필터로 다시 돌려 구하고, 복원 전 점은 paceState·policyTag가 null이라 기본 경로색이다(data-model 5절).

## 2. 표시 변환 — tracking/ui/map → designsystem

LiveRouteMapData는 pieces·gaps·색 span·weak 점선·1km marker·current·bounds를 가진다. 인접 점 시간 차가 10초 초과이거나 gap과 겹치면 조각을 끊는다. gap에는 어떤 연결선도 그리지 않는다. 점선은 연속 weak 구간에만 적용한다. 색은 저장 당시 paceState와 policyTag를 따르고, 목표가 없으면 기본색이다. 원본 경로는 변경하지 않는다.

009 RouteMapData의 분리 기준만 공유한다. 009 RouteCanvas·KakaoRouteMap의 gap 연결선 표시를 017에 가져오지 않으며 009 동작도 이번에 바꾸지 않는다.

## 3. LiveRouteMap — 작은 지도·펼친 지도 공용 진입점

소유: feature/tracking/ui/map. 공용 그리기 요소와 LiveRouteMapData는 designsystem에 둔다. renderer가 달라도 호출 계약은 같다.

```kotlin
@Composable
fun LiveRouteMap(
    route: LiveRouteMapData,
    dot: RunMapDot,
    tag: String?,
    contentDescription: String,
    mode: LiveRouteCameraMode,
    padTop: Dp,
    padBottom: Dp,
    padSide: Dp,
    showKilometerBubbles: Boolean,
    gesturesEnabled: Boolean,
    locateEmphasized: Boolean,
    onLocateClick: () -> Unit,
    onModeChange: (LiveRouteCameraMode) -> Unit,
    onMapError: () -> Unit,
    modifier: Modifier = Modifier,
)
```

mode는 FOLLOW/FREE/FIT_ALL이다. 화면 state가 모드를 소유하고 renderer는 변경 요청만 보낸다. renderer 선택과 run 오류 latch는 이 composable보다 위에서 공유한다. SDK 객체를 ViewModel에 보관하지 않는다.

| 입력·동작 | 계약 |
| --- | --- |
| 작은 지도 | FOLLOW, gesturesEnabled=false, showKilometerBubbles=false. 카드에 가리지 않는 영역 가운데 현재 점 |
| 펼친 지도 진입 | FIT_ALL, 제스처 허용, 완료한 1km 표시·말풍선. 위 흐린 띠·아래 시트 밖에 전체 경로 맞춤 |
| 손동작 | FREE 요청. 새 위치가 와도 카메라를 자동 이동하지 않음 |
| 내 위치 | onLocateClick으로 FOLLOW·일시적 넓은 정확도 원 요청 |
| 접기 | FOLLOW로 복귀 |
| 화면 꺼짐·켜짐 | 모드 유지. FOLLOW만 최신 위치 추종, FIT_ALL은 최신 전체 경로 맞춤, FREE는 기존 시점 유지 |
| 찾는 중 | 주황 점선 원, 점·말풍선·가짜 경로 없음. 첫 좌표 수신 시 해당 위치로 맞춤 |
| 한 점 | 점만 표시. 선·가짜 1km 없음 |
| 말풍선 | 기존 문구 유지. 현재 말풍선이 km 말풍선과 겹치면 비켜 배치 |
| 접근성 | contentDescription 뒤 기존 GPS 상태 문장을 붙임. 좌표를 읽거나 semantics에 노출하지 않음 |
| 권한 없음·위치 꺼짐 | dot=NONE, 006 중단 이유 유지. fallback 전환으로 기록 재개 금지 |

위치가 있으면 signalLost→LOST, 끊김이 아니면서 마지막 저장 점 weak→WEAK, 그 외 PREPARING→SEARCH·PAUSED→PAUSE/AUTO_PAUSE·목표 달성→GOAL·RUNNING→RUN이다. 회색은 LOST에만 쓴다. LOST는 마지막 표시 위치를 유지한다. 방향이 없거나 이동 중이 아니면 부채꼴을 숨긴다.

## 4. renderer 선택과 실패 전환

| 조건 | 선택 |
| --- | --- |
| release(001 결정 전) | 설정값에 관계없이 BLANK 실제 경로 fallback |
| flag off / 키 없음 / 지원 ABI 아님 / 초기화 실패 | fallback, SDK 초기화·MapView 생성 생략 또는 실패 즉시 전환 |
| 공용 availability=true, run 오류 없음 | KakaoRunMap |
| 인증·SDK 오류 onMapError | 1초 이내 fallback, 같은 run 종료까지 유지 |
| 타일만 미수신 | 현재 renderer에서 로컬 경로·overlay 유지. SDK 오류를 받으면 위 규칙 적용 |

작은 지도·펼친 지도가 같은 오류 latch를 읽는다. 접기·펼치기·화면 꺼짐·켜짐으로 되돌리지 않는다. 새 run에서만 초기화한다. 전환은 지도 자리만 교체하며 거리·시간·코칭·일시정지·재개·종료와 다른 블록은 유지한다. 동일 입력으로 지도 없는 엔진 결과와 같아야 한다(SC-003).

fallback은 RunMapScenery.BLANK + 실제 track으로 그린다. 강·도로·건물 같은 배경 그림은 없다. 실제 좌표를 첫 점 기준 미터로 바꿔 RunMapJumpTrack의 투영을 재사용한다. 두 renderer는 카메라 모드·padding·상태·색·gap·접근성 계약이 같다. 업체 표기·타일은 fallback에 해당하지 않는다.

## 5. :core:map 공개 API

다음은 앱 내부 공용 API의 책임이며 SDK의 새 메서드 이름을 뜻하지 않는다.

| API | 계약 |
| --- | --- |
| KakaoMapInitializer.initialize(context) | 앱 시작 때 호출. flag·키·ABI 확인 후 초기화. 실패가 앱 시작을 막지 않음 |
| KakaoMapInitializer.isInitialized | 초기화 성공 여부만 제공 |
| KakaoMapAvailability.isAvailable(...) | enabled, appKey, sdkInitialized, abis를 받아 009 choose와 같은 조건으로 Boolean 반환. 런타임 값 조회도 이 모듈에서 처리 |
| MapView 생명주기 helper | ON_RESUME→resume, ON_PAUSE→pause, dispose→finish. observer 해제와 중복 연결 방지 |

지원 ABI는 기존 armeabi-v7a·arm64-v8a다. BuildConfig.KAKAO_NATIVE_APP_KEY·KAKAO_MAP_ENABLED 소유권과 consumer ProGuard·SDK 의존성을 report에서 옮긴다. Gradle property가 local.properties보다 우선하고 키 기본값은 빈 문자열, 플래그 기본값은 false다. release는 property와 관계없이 false·빈 키로 고정한다. report selector는 공용 availability에 위임하며 결과 renderer 선택·빈 경로 처리는 유지한다. release 허용 결정은 core:map의 단일 플래그 정책 지점에서 반영한다.

## 6. SDK 구현 확인 항목

**확인 필요(구현 때 2.15.2 문서로 확인)**: 작은 지도 제스처 off, 로고·저작권 위치, 화면 좌표 변환과 카메라 이동 listener, 사용자 제스처 식별, 비대칭 camera padding/center offset, RouteLine 청크 갱신·제거·점선 표현. 필요한 기능을 확인하기 전 구체 API 이름을 계약에 추가하지 않는다.

현재 저장소의 MapView·KakaoMap·RouteLineOptions/Segment/Style(s)·LabelOptions·CameraUpdateFactory.fitMapPoints·MapLifeCycleCallback·KakaoMapReadyCallback 사용만 구현 참고로 삼는다. 001 타일·실시간 위치 범위 전달 결정과 SDK 약관·쿼터·추가 통계 전송은 별도 확인 대상이다.
