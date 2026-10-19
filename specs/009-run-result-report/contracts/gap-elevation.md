# GAP·고도 계약 1.0.0

006(달리는 중 GAP, 1km `gapSplits`), 008(GAP 1분 페이스), 009(판정·그래프), 011(상세)이 같은 GAP 계산을 쓰기 위한 계약이다. 계산은 `core/domain/report/gap`, 고도 조회는 `core/data/elevation`에 둔다.

## 순수 함수

| signature | 규칙 |
| --- | --- |
| `GradeAdjustedPace.gapDistance(segmentMeters: Double, grade: Double): Double` | Minetti 비용식 `C(i)`로 `segmentMeters × C(i) ÷ C(0)`. `grade`는 ±0.30으로 자른다. |
| `GradeAdjustedPace.profileGrades(profile: List<ElevationPoint>, smoothingMeters = 30, segmentMeters = 20): List<GradeSegment>` | 거리 이동 평균 후 구간 경사. null 고도 구간은 경사 0이 아니라 "GAP 없음" 구간으로 표시한다. |
| `GradeAdjustedPace.splits(route: List<RoutePoint>, pauses: List<Pause>, grades: List<GradeSegment>?): List<Split>` | 1km와 마지막 잔여 구간의 GAP 페이스. `grades`가 null이면 빈 목록. |
| `MinutePaceSeries.build(route, pauses, grades?): List<MinutePace>` | 이동 시간 1분 창. `MinutePace(startAt, endAt, movingMs, distanceMeters, gapDistanceMeters?)`. 008·009 공용. |

## 고도 출처

| 시점 | 출처 | 사용 |
| --- | --- | --- |
| 달리는 중 | 006이 정한 기기 고도(GPS·기압계). 없으면 GAP 없음 | 006 실시간 표시, 008 판정(`gapDistanceMeters`) |
| 종료 처리 | 서버 DEM(`POST /elevation:lookup`, [openapi.yaml](openapi.yaml)) | 009 판정·그래프, 최종 `tracking.gapSplits` |

종료 처리에서 DEM 조회가 성공하면 `FinalizeRunResultUseCase`가 DEM GAP으로 1km `gapSplits`를 다시 계산해 tracking 영역에 한 번 쓴다(001 tracking 영역 작성자는 기록 장치이므로 같은 기기에서 쓴다). 실패하면 006이 쓴 `gapSplits`를 그대로 두고 009 판정은 원 페이스로 한다(`gapSource=NONE`). 008의 달리는 중 신호는 다시 판정하지 않는다.

이 계약은 006 plan의 GAP 결정과 맞춰야 한다. 006이 다른 계산식을 고르면 이 문서와 `GradeAdjustedPace`를 함께 바꾼다.

## ElevationRepository

`lookup(runId: Id, samples: List<LatLng>): DomainResult<ElevationProfile>`. 10m 간격 최대 4,000점, timeout 1.5초, 재시도 없음. 결과는 `run_elevation_profiles`에 저장하고 같은 기록으로 다시 부르면 저장값을 돌려준다. 오프라인·timeout·5xx는 `Unavailable`. 요청 좌표를 로그에 남기지 않는다.
