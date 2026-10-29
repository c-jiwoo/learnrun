# 017 데이터 모델

서버 엔티티를 추가하지 않는다. 006 기록을 읽는 domain 모델과 SDK 없는 표시 모델을 구분한다. 아래 이름은 이번에 추가할 앱 내부 타입이며 Kakao SDK API 이름이 아니다.

## 1. LiveRoute — 진행 중 경로

위치: `android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/LiveRoute.kt`.

| 필드 | 타입 | 의미 |
| --- | --- | --- |
| runId | RunId | snapshot과 경로가 같은 달리기인지 확인하는 키 |
| points | List<LiveRoutePoint> | 엔진이 저장한 순서의 불변 경로 점 |
| gaps | List<LiveRouteGap> | SIGNAL_LOST·APP_GAP 시간 범위 |
| kilometers | List<LiveRouteKilometer> | 완료한 1km 구간의 위치·페이스 |
| current | LiveRouteCurrent | 마지막 위치와 방향·GPS 상태 |

진행 중 세션이 없으면 LiveRouteReader.liveRoute는 null이다. 시작했지만 첫 점이 없으면 points·kilometers가 비고 current.point가 null인 LiveRoute를 발행한다. 화면은 runId가 다른 snapshot과 경로를 조합하지 않는다. 경로 발행은 snapshot 1초 주기와 독립적이며 새 구독자는 최신 전체 경로를 받는다. 종료 clear 때 null로 비운다.

### LiveRoutePoint

```kotlin
data class LiveRoutePoint(
    val lat: Double,
    val lon: Double,
    val accuracyMeters: Double,
    val atEpochMs: Long,
    val paceState: PaceState?,
    val policyTag: String?,
    val weak: Boolean,
) {
    override fun toString(): String = "LiveRoutePoint(hidden)"
}
```

- lat/lon은 유한한 위경도(-90~90, -180~180), 정확도는 유한한 0 이상 값이다. 기존 엔진이 저장한 점을 투영하며 지도에서 별도의 위치 채택 판정을 하지 않는다.
- weak는 저장 당시 `accuracyMeters > config.maxAccuracyMeters`다. 현재 기본값은 20m이고 20m와 같으면 weak가 아니다. weak 점은 저장하되 거리에서 제외하는 006 규칙을 유지한다.
- paceState는 저장 당시 006의 확정 상태, policyTag는 당시 정책 표시다. 007은 WARMUP:0·FAST:n·RECOVERY:n·COOLDOWN:0·AFTER 등을 쓰므로 접두 구간과 회차를 보존한다.
- 점의 상태는 기록 당시 값이다. 나중에 현재 페이스가 바뀌어도 지난 점 전체를 새 색으로 덮지 않는다. 목표 페이스가 없으면 paceState를 임의로 만들지 않는다.
- 표시용 정렬·투영은 복사본에서 한다. 원본 좌표·순서·거리·페이스는 수정하지 않는다.

### LiveRouteGap

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| kind | SIGNAL_LOST 또는 APP_GAP | 기존 TrackSegmentKind 중 두 종류만 투영 |
| startEpochMs | Long | segments.startedAt을 epoch ms로 변환 |
| endEpochMs | Long? | 열려 있으면 null, 닫히면 시작 이상 |

열린 SIGNAL_LOST는 끝이 없는 범위로 보고 이후 점과의 연결을 막는다. 종료 시점이 정해지면 해당 범위와 겹치는 조각만 다시 계산한다. HEADWIND 같은 다른 segment는 gap으로 취급하지 않는다. APP_GAP은 복원 전 마지막 저장과 재개 사이를 그대로 남긴다.

### LiveRouteKilometer

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| kilometer | Int | 화면 표시는 1부터, 기존 Split.index + 1 |
| point | LiveRoutePoint | onSplit 시점의 마지막 저장 점 |
| paceSecPerKm | Double? | 완료한 해당 1km Split의 페이스, 전체 평균 아님 |

아직 끝나지 않은 잔여 구간에는 marker를 만들지 않는다. pace가 없으면 위치 표시는 유지하고 페이스는 기존 결측 표기를 쓴다. null을 목록에서 제거해 다음 km의 페이스가 앞 marker에 붙는 일이 없어야 한다. onLocation은 점을 저장한 뒤 onSplit을 호출하므로 새 점을 marker에 연결할 수 있다. onSplit 발행 후 같은 위치 처리에서 이전 kilometers 목록으로 덮어쓰지 않는다.

### LiveRouteCurrent

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| point | LiveRoutePoint? | 마지막 저장 위치. 끊김 중에는 최신 fix인 척 이동시키지 않음 |
| headingDegrees | Double? | 북쪽 0, 시계 방향 0 이상 360 미만. 값 없으면 부채꼴 숨김 |
| gpsState | SEARCH / AVAILABLE / WEAK / LOST / UNAVAILABLE | 엔진·위치 사용 가능 상태의 표시용 분류 |

멈춤 종류·목표 달성·현재 말풍선은 기존 snapshot 및 화면 상태에서 가져온다. 방향은 유효한 엔진 입력만 쓰며 화면에서 gap을 가로질러 방향을 추정하지 않는다. LOST 동안 마지막 표시 위치를 유지하고 신호 회복 후 현재 점을 갱신한다. 권한 없음·위치 서비스 꺼짐은 위치를 숨기며 006의 기록 중단 이유를 유지한다.

## 2. LiveRouteMapData — designsystem 표시 모델

위치: `android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/route/LiveRouteMapData.kt`. domain 타입을 designsystem에 직접 의존시키지 않고 tracking/ui/map 변환기가 값을 옮긴다. SDK 객체는 포함하지 않는다.

| 구성 | 내용 |
| --- | --- |
| pieces | 이어진 좌표 조각. 각 조각의 안정적인 식별자·원본 점 범위 유지 |
| gaps | 끊긴 이유·시간 범위. 그릴 연결선이 아니라 분리 정보 |
| colorSpans | 조각 안의 점 인덱스 범위와 의미 색, 점선 여부 |
| kilometers | 1km 번호·좌표·해당 구간 페이스 표시 값 |
| current | 표시할 마지막 좌표·정확도·방향 |
| bounds | 전체 맞춤용 경계. 빈 경로면 null |

불변식:

1. 인접 점 a, b는 `b.atEpochMs - a.atEpochMs > 10_000`이거나 gap과 겹치면 다른 조각이다. 닫힌 gap의 겹침 판정은 RouteMapData.from과 같은 `a.atEpochMs < gap.end && gap.start < b.atEpochMs`다. 열린 gap은 end를 무한대로 취급한다. 정확히 10초이고 gap이 없으면 시간 차만으로 끊지 않는다.
2. gap 앞뒤는 실선·점선 모두 그리지 않는다. 연속 weak 점 사이의 선만 점선이며 gap이 weak보다 우선한다. 정상↔weak 경계의 선은 해당 점 상태를 기준으로 나눠 정상 구간까지 점선이 번지지 않게 한다.
3. 색 span은 점의 paceState(IN_RANGE/FAST/SLOW)를 따른다. 007 policyTag가 있는 구간은 WARMUP/FAST/RECOVERY/COOLDOWN 의미색을 우선한다. 목표 페이스가 없는 일반 달리기·미확인 상태는 기본 경로색이다. AFTER·알 수 없는 태그는 임의 구간색을 만들지 않는다.
4. 실제 색은 LearnRunTheme의 페이스·인터벌 토큰으로 정한다. 없는 토큰은 구현 전에 DESIGN.md에 추가한다. hex·UI 크기 숫자를 화면 코드에 넣지 않는다.
5. 빈 경로는 찾는 중 안내만, 한 점은 점만 표시한다. 선이나 가짜 km를 만들지 않는다. 축척 계산의 폭·높이가 0이어도 안전하게 처리한다.
6. 최초에는 원본 점을 축약하지 않는다. 향후 표시 축약을 하더라도 gap·색 경계·weak 경계·km·현재 위치는 보존하고 원본은 건드리지 않는다.

fallback은 첫 점을 원점으로 동쪽 x·남쪽 y의 로컬 미터 좌표를 만든다. 경도 방향은 기준 위도의 cos를 반영해 비율을 유지한다. RunMapJumpTrack의 투영을 추출해 padTop/padBottom/padSide와 follow/free/fit-all에 맞게 적용한다. 회전된 투영을 재사용하면 방향 부채꼴에도 같은 변환을 적용한다. BLANK에서는 강·도로·건물·가상 코스가 전혀 나오지 않는다.

## 3. 화면 상태

| 상태 | 소유·전이 |
| --- | --- |
| cameraMode | 화면 state/작은 holder. 작은 지도 FOLLOW, 펼침 FIT_ALL, 사용자 조작 FREE, 내 위치 FOLLOW, 접기 FOLLOW |
| viewport | 실제 크기와 padTop/padBottom/padSide. 비대칭 여백을 뺀 영역 중심을 사용 |
| locate 강조 | 내 위치 직후만 정확도 원을 넓힘. 실제 accuracyMeters를 변경하지 않음 |
| mapFailedForRun | runId에 묶인 오류 latch. 작은 지도와 펼친 지도가 공유. 오류 후 같은 run에서는 해제하지 않음 |

mapFailedForRun은 MapView나 펼친 지도 내부 remember만으로 두지 않는다. 지도 접기·펼치기·화면 꺼짐·켜짐·화면 재생성으로 초기화되지 않도록 run 범위 holder와 저장 가능한 화면 상태를 연결한다. 같은 run 복구 시에도 오류 이력을 잃지 않게 보존 방식을 구현 때 맞춘다. 새 run에서만 초기화한다. 카메라 모드는 ViewModel에 넣지 않는다.

## 4. 발행·그리기 경계

| 사건 | 엔진·holder | 화면 |
| --- | --- | --- |
| 시작 | 빈 LiveRoute 발행 | SEARCH, 가짜 위치·말풍선 없음 |
| onLocation store | 점·현재 상태 발행, weak 조기 반환 전 처리 | SC-001 1초 이내 반영 |
| onSplit | 완료 km와 구간 페이스 추가·발행 | 실제 marker만 추가 |
| 신호 끊김 시작/종료 | gap과 current 상태 함께 발행 | LOST/회복, gap 재분리 |
| 이어 달리기 | 저장 점·segments·APP_GAP 재구성·발행 | 공백을 잇지 않고 복귀 |
| ON_PAUSE | 기록·발행 계속 | MapView.pause, Compose 그리기·애니메이션 중단 |
| ON_RESUME | 최신 StateFlow 제공 | 최신 경로, 이전 카메라 모드 |
| 종료 clear | liveRoute=null | 이전 run 좌표 제거 |

## 5. 복원에 필요한 표시 메타데이터

현재 RoutePoint는 seq·시각·좌표·고도·정확도만 저장한다. Split은 index·거리·이동 시간·페이스만 있고 완료 시각·좌표가 없다. 따라서 restored.routePoints·segments만으로 실제 경로와 gap은 복원할 수 있지만 과거 확정 paceState·policyTag·onSplit 위치를 정확히 재현할 수 있다고 가정하지 않는다.

- **Decision**: 표시용 부가정보를 따로 저장하지 않는다. core:data·Room 스키마는 바꾸지 않는다.
  - 경로·gap: restored.routePoints와 segments(SIGNAL_LOST·APP_GAP)로 그대로 복원한다.
  - 1km 지점: 저장된 점을 LocationFilter로 다시 돌려 거리 누적이 k km를 처음 넘는 점을 찾는다. TrackingFinalizer.gapPointsOf가 이미 같은 방식으로 저장 점을 다시 돌린다. 페이스는 restored.splits의 같은 index 값을 쓴다. 다시 돈 거리와 저장 거리가 어긋나 지점을 못 찾으면 그 km 표시는 만들지 않는다.
  - 페이스 색: 복원 전 점은 paceState·policyTag를 null로 두어 기본 경로색으로 그린다. 복원 뒤 새 점부터 구간 색을 칠한다.
- **Rationale**: 이어 달리기는 앱이 강제 종료됐을 때만 생긴다. 지난 구간 색 하나를 위해 checkpoint 형식·마이그레이션을 늘리지 않는다. 지도는 기록을 바꾸지 않으므로 표시가 덜 자세해도 기록은 그대로다. 과거 상태를 지금 값으로 채우지 않아 잘못된 색은 그리지 않는다.
- **Alternatives considered**: 점 seq별 paceState·policyTag와 km 완료 seq를 checkpoint에 함께 저장하는 안. 정확하지만 core:data 스키마와 마이그레이션이 늘어난다. 나중에 필요하면 이 절만 바꾼다.

복원 테스트는 경로·gap·1km 위치·페이스가 종료 전과 같고, 복원 전 구간이 기본 색인지 확인한다.

## 6. 좌표 보호

LiveRoutePoint뿐 아니라 LiveRoute·LiveRouteCurrent·LiveRouteKilometer·LiveRouteMapData·좌표·bounds·로컬 미터 track 등 좌표를 가진 모든 신규 타입은 toString에서 값을 숨긴다. 중첩 목록·오류 메시지에도 좌표가 노출되지 않게 테스트한다. 좌표를 Log/Timber에 넣거나 semantics·분석 이벤트·서버 DTO에 붙이지 않는다. 테스트 실패 메시지도 좌표 대신 인덱스·개수로 보고한다. 원본 모델의 기본 toString을 신규 경로 로그에 사용하지 않는다.
