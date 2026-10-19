# 009 데이터 모델

001 [data-model.md](../001-foundation/data-model.md)의 `RunRecord` report 영역(`perceivedExertion`, `inRangeTimeRatio`, `splitPaceVariationSecPerKm`, `passed`, `recommendation`), `CalorieEstimate`, `TargetDistanceMeasurement`, `RunStartSnapshot / Judgement`를 다시 정의하지 않고 009가 채우는 규칙과 추가 항목만 적는다. `?`는 null 허용이다.

## 1. 결과 리포트 — Report

### 001 필드에 대한 009 규칙

| 001 필드 | 009 규칙 |
| --- | --- |
| `inRangeTimeRatio?` | 0~1 원값. 목표 페이스가 없거나(측정), 짧은 기록, 판정 창 시간 0, 인터벌이면 null. |
| `splitPaceVariationSecPerKm?` | 1km GAP 구간 변동계수 0~1을 넣는다(이름은 001 1.1.0에서 `splitPaceCv`로 개명 요청). 완주 구간 2개 미만이면 null. 통과에 쓰지 않는다. |
| `passed?` | 일반: `ratio ≥ 0.70`. RECORD 축 `CHALLENGE`: 위 조건 + `TargetDistanceMeasurement` 존재 + `movingMs ≤ challengeGoal.targetTimeMs`. INTERVAL: 007 빠른 구간 평균 달성률 ≥ 0.70. 비율이 null이면 null(인터벌 제외). |
| `perceivedExertion?` | 1~5. 결과 화면·011에서 바꿀 수 있다. 무효 측정은 항상 null. |
| `calories` | `MetCalorieEstimator` 결과, `metVersion = met-1.0.0`. 이동 시간 0이면 null. |
| `targetDistanceMeasurement` | RECORD 축 기록(측정 포함)에서 목표 거리를 채웠을 때만. |
| `recommendation` | `kind` = `MAINTENANCE` / `CHALLENGE` / `NONE`. `reason` = 억제 사유 코드를 `,`로 이은 문자열(`FATIGUE_SIGNAL`, `RPE_HIGH`, `CHECKIN_FATIGUE_HIGH`, `BELOW_THRESHOLD`, `NOT_CHALLENGE`) 또는 null. `userChoice` = `ACKNOWLEDGED` 또는 null. `chosenAt`은 `userChoice`와 함께 채운다. |
| `ruleVersion` | `report-1.0.0`. |

### 009 추가 필드 (ReportDetail)

저장: Room `run_report_details`(PK/FK `runId`). 001 1.1.0에서 `Report`에 같은 이름의 선택 필드로 추가해 동기화하도록 요청한다. 개정 전에는 Room에만 있고 다른 기기는 저장된 001 값과 같은 규칙으로 다시 만든다(확정 값은 001 필드에서 읽으므로 바뀌지 않는다).

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `runId` | Id | |
| `judgementSkippedReason?` | `NO_TARGET_PACE` / `TOO_SHORT` / `NO_VALID_TIME` / `INTERVAL` | 비율이 null인 이유. |
| `gapSource` | `DEM` / `NONE` | 판정에 GAP을 썼는지. |
| `demDataset?` | String | 예 `copernicus-glo30`. `gapSource=DEM`일 때만. |
| `inRangeMs`, `judgedMs` | Long?, Long? | 비율의 분자·분모. 손계산 검증용. |
| `fastOutMs`, `slowOutMs` | Long?, Long? | 범위보다 빠른·느린 시간. 고칠 점 선택에 쓴다. |
| `improvement` | Improvement | 항상 하나. |
| `durationGoalAchieved?` | Boolean | DURATION 축에서 006 값을 복사해 화면에 따로 보인다(FR-007). |
| `finalizedAt` | Instant | 비율·통과·실측 기록을 쓴 시각. |
| `recommendationClosedAt?` | Instant | 결과 화면을 떠나 추천을 확정한 시각. |

`Improvement`

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `kind` | `FATIGUE` / `VARIATION` / `FAST` / `SLOW` / `NONE` | spec Key Entities의 피로 / 변동 / 빠름 / 느림 / 없음. 우선순위 FR-017. |
| `phraseKey`, `text` | String, String | `FATIGUE`는 008 `ImprovementHint.text`, 나머지는 `report.fix.*`. |
| `numbers` | Map<String, Double> | 근거 숫자. `FATIGUE`는 008 값, `VARIATION`은 `splitPaceCv`, `FAST`·`SLOW`는 해당 시간 비율. |

### 상태 전이

```text
(없음) ──종료 처리──▶ FINALIZED ──화면 이탈──▶ FINALIZED + recommendationClosedAt
                │
                └─ RECORD 기록 도전·데이터 수신 전 ─▶ (report 없음, 004 judgement=PENDING) ──수신 완료──▶ FINALIZED
```

- FINALIZED 뒤 `inRangeTimeRatio`, 변동계수, `passed`, `targetDistanceMeasurement`, `calories`, `gapSource`는 바꾸지 않는다. 서버는 바꾸려는 mutation을 422 `REPORT_FINALIZED`로 거절한다.
- `perceivedExertion`은 언제든 바꿀 수 있다. `recommendation.kind`·`reason`은 `recommendationClosedAt` 전까지만 다시 계산한다. `userChoice`는 닫힌 뒤에도 011에서 바꾸지 않는다.

## 2. 지표 그래프 데이터 — ChartData

저장하지 않는 파생 값이다. `ChartSeriesBuilder`가 001 기록과 아래 고도 프로필로 매번 만든다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `series` | Map<Metric, Series> | `Metric` = `PACE`, `GAP`, `CADENCE`, `ELEVATION`, `HEART_RATE`. 값이 없는 지표는 빠진다. |
| `Series.display` | List<(at: Instant, value: Double)> | 페이스는 10초 이동 평균 후 LTTB 600점 이하. |
| `Series.raw` | List<(at: Instant, value: Double)> | 커서 값 조회용 원본. 심박은 `trusted` 샘플만. |
| `Series.gaps` | List<TimeRange> | 값이 없는 구간(심박 끊김, 위치 잃음). 선을 끊는다. |
| `bands` | List<Band> | `Band(kind, start, end)`. `kind` = `TARGET_RANGE`(페이스 차트 y 범위 띠), `FIRST_KM`, `AFTER_FATIGUE`, `HEADWIND`, `PAUSE`, `FAST`, `RECOVERY`. |
| `timeAxis` | `(start: Instant, end: Instant)` | 모든 차트 공용. 시작 ~ 종료 경과 시각. |

띠 원천: `FIRST_KM`는 누적 거리 1000m 도달 시각까지, `AFTER_FATIGUE`는 첫 `FATIGUE` 신호 `startedAt`부터 종료까지, `PAUSE`는 001 `pauses`, `FAST`·`RECOVERY`는 001 `intervals`. `HEADWIND`는 001에 구간 목록이 생기기 전까지 비운다(research 14절).

### 고도 프로필 — ElevationProfile (저장)

저장: Room `run_elevation_profiles`(PK/FK `runId`). 001 1.1.0 `Report.elevationProfile` 선택 필드로 동기화를 요청한다. DEM 결과를 재열람·다른 기기에서 다시 조회하지 않기 위해서다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `runId`, `dataset` | Id, String | |
| `points` | List<(distanceMeters: Double, elevationMeters: Double?)> | 10m 간격, 최대 4,000점. 바다·데이터 없음은 null. |
| `fetchedAt` | Instant | |

DEM 조회가 실패하면 행이 없고 고도 그래프는 "없음"이다.

## 3. 기록 카드 — RecordCard

저장: Room `record_cards`만(서버 동기화 없음, research 10절). 이미지 파일은 앱 내부 저장소 `files/cards/{id}.png`.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `id`, `runId`, `userId` | Id, Id, Id | |
| `kind` | `PHOTO` / `AUTO` | 기록당 `AUTO` 최대 1개, `PHOTO` 최대 1개(새로 만들면 교체). 앨범은 `PHOTO`가 있으면 그것을 보인다. |
| `stageNumber?` | Int | 시작 조건의 선택 단계. 측정은 null. |
| `elapsedMs` | Long | 달린 시간 표시값. |
| `inRangeRatioPercent?` | Int | 비율 내림 정수. 비율이 null이면 카드에서 그 줄을 뺀다. |
| `comparisonText?` | String | 011 RC-07 문구. 사용자가 켰을 때만. |
| `imagePath` | String | 앱 내부 경로. |
| `createdAt`, `sharedAt?` | Instant, Instant? | `sharedAt`은 공유 시트를 연 마지막 시각. |

검증: 카드 데이터에는 좌표·경로·닉네임·사진 EXIF가 없다(FR-031). `imagePath`는 앱 내부 저장소만.

상태 전이: `PREVIEW(메모리) → SAVED → SHARED`. 사진을 고르지 않고 결과 화면을 나가면 `AUTO`를 바로 `SAVED`로 만든다.

## 4. 비교 대상 축하 이력

따로 저장하지 않는다. spec의 "비교 대상 축하 이력"은 011의 **누적 거리 이정표**(`DistanceMilestone`, 011 data-model 2절)와 같은 사실이라 그 엔티티 하나를 쓴다. 011이 대상·처음 넘은 달리기를 정해 행을 만들고, 009는 축하를 보인 뒤 `celebratedAt`만 채운다. 서버 반영은 011의 `POST /me/distance-milestones:sync`(`MARK_CELEBRATED`)로 하며, 서버는 `celebratedAt`이 이미 있으면 기존 값을 유지하고 `DUPLICATE`를 돌려준다.

## 5. 001과의 관계

- 읽기: 시작 조건(`targetPace`, `axis`, `challengeGoal`, `weightKg`), tracking 영역 전체, 체크인, 004 `judgement`.
- 쓰기: report 영역, `CalorieEstimate`, `TargetDistanceMeasurement`. `RunRepository.supplementReport`로 쓰고 영역 revision은 001 규칙을 따른다.
- 008의 `FatigueEvaluation`과 007의 인터벌 결과는 읽기만 하고 다시 계산하지 않는다.
