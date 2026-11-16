# GAP·고도 계약 2.0.0

006(달리는 중 GAP, 기기 고도 `gapSplits`), 008(1분 GAP 페이스), 009(종료 처리·판정·그래프), 011(상세)이 같은 GAP 값을 보기 위한 계약이다. GAP 계산식은 006 `GapCalculator`(`core/domain/tracking/gap`) 하나이고 009는 별도 식을 두지 않는다. 1분 창은 009 `MinutePaceSeries`(`core/domain/report`), 고도 조회는 `core/data/elevation`에 둔다.

1.0.0에서 바뀐 점: 009 `GradeAdjustedPace`(경사 ±0.30, 20m 구간)를 없애고 006 `GapCalculator`를 쓴다. `MinutePaceSeries`가 `segments`를 받는다. `gapSource`에 `DEVICE`가 생겼다.

## 순수 함수

| signature | 규칙 |
| --- | --- |
| 006 `GapCalculator` | Minetti, 경사 ±0.25, 수평 30m 평활. 고도 목록을 받아 점 사이 GAP 거리와 1km `gapSplits`를 만든다. 정의는 006 계약을 따른다. |
| `MinutePaceSeries.build(route: List<RoutePoint>, pauses: List<Pause>, segments: List<TrackSegment>, gapDistances: List<Double?>?): List<MinutePace>` | 이동 시간 1분 창. `MinutePace(startAt, endAt, movingMs, distanceMeters, gapDistanceMeters?)`. `pauses`와 `STOPPED_EXCLUDED`는 빼고 시계를 멈춘다. `SIGNAL_LOST`·`APP_GAP`에서는 창을 끊는다. (맞바람 구간 `HEADWIND`는 2026-11-16 저장을 없앴다.) `gapDistances`는 경로 점 사이 GAP 거리(호출하는 쪽이 `GapCalculator`로 만듦)이고 null이면 원 거리만 쓴다. 008·009 공용. |
| `FinalGapResolver.resolve(run, elevation: ElevationProfile?): FinalGap` | 종료 처리용. DEM 고도가 있으면 `GapCalculator`로 `gapSplits`와 점 사이 GAP 거리를 다시 만들고 `gapSource=DEM`. 없으면 006이 쓴 `gapSplits`를 그대로 두고 기기 고도로 점 사이 GAP 거리를 만든다(`DEVICE`). 006 `gapSplits`도 비어 있으면 `NONE`과 null. |

## 고도 출처

| 시점 | 출처 | 사용 |
| --- | --- | --- |
| 달리는 중 | 006 기기 고도(기압계·GPS) → `LiveGap` | 006 실시간 표시, 008 판정. 006이 종료 때 기기 고도 `gapSplits`를 쓴다. |
| 종료 처리 | 서버 DEM(`POST /elevation:lookup`, [openapi.yaml](openapi.yaml)) | 009 판정·그래프, 최종 `tracking.gapSplits`. 실제 DEM 데이터 적재·배포는 EC2 지급 뒤라 그 전에는 조회 실패 경로(`DEVICE`/`NONE`)로 동작한다. 서버에 타일 디렉터리가 없거나 비어 있으면 503 `ELEVATION_UNAVAILABLE`, 타일은 있는데 데이터가 없는 점(바다·범위 밖)은 null이다. |

`FinalizeRunResultUseCase`가 확정 `gapSplits`의 유일한 writer다. DEM 조회가 성공하면 `FinalGapResolver` 결과를 001 `RunRepository.supplementTracking(runId, TrackingSupplement.Gap(gapSplits, gapSource = DEM))`으로 한 번 쓴다(001 tracking 영역 작성자는 기록 장치이므로 같은 기기에서 쓴다. `gapSource`는 001 1.1.0 `Report.gapSource`에 저장된다). 실패하면 006 `gapSplits`를 그대로 담아 `gapSource = DEVICE`(또는 `NONE`)로 같은 메서드를 한 번 부른다. 001은 이 묶음을 종료 뒤 한 번만 받는다. 그 뒤 누구도 `gapSplits`를 다시 쓰지 않는다. 008의 달리는 중 신호는 DEM으로 다시 판정하지 않는다.

## ElevationRepository

`lookup(samples: List<LatLng>): DomainResult<ElevationProfile>`. 10m 간격 최대 4,000점, timeout 1.5초, 재시도 없음. 오프라인·timeout·5xx(타일 미설정 503 `ELEVATION_UNAVAILABLE` 포함)와 값이 모두 null인 응답은 `Unavailable`. 요청 좌표를 로그에 남기지 않는다. 결과는 따로 캐시하지 않고 `FinalizeRunResultUseCase`가 001 1.1.0 `Report.elevationProfile`로 저장한다. report가 이미 있는 기록(재열람·다른 기기)은 저장된 `elevationProfile`을 읽고 다시 조회하지 않는다.

## 고정 시간 안 GAP 거리 (2026-11-09)

(2026-11-16 폐기, S15P31E104-622: 경사 보정 거리 판정을 없애 아래 계산은 만들지 않는다. 늘리기 판정·표시는 실제 거리 `distanceMeters`만 쓴다. GAP 페이스는 FR-001 범위 안 비율 계산에 계속 쓴다.) 이전 설계: 001 계약 1.7.0의 `FixedTimeDistanceMeasurement.gapDistanceMeters?`는 실제 거리와 같은 구간(출발부터 일시정지·멈춤을 뺀 이동 시간이 고정 시간에 처음 닿을 때까지)의 경사 보정 거리다. 009 `FixedTimeDistanceMeasurer`가 페이스 판정에 쓰는 `FinalGap`의 점 사이 GAP 거리로 계산하고 끝점은 같은 비율로 보간한다. 출처는 DEM → 기기 고도 → 없음 순서이며 고도 자료가 없으면 null이다. 실제 거리에 적용하는 총 실제 거리 상한으로 GAP 거리를 잘라서는 안 된다. 두 거리는 종료 때 함께 저장하며 재열람·동기화 수신에서 다시 계산하지 않는다. 판정 거리는 `gapDistanceMeters ?: distanceMeters`다(FR-042·FR-043).
