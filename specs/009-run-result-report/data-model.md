# 009 데이터 모델

001 [data-model.md](../001-foundation/data-model.md)의 `RunRecord` report 영역(`perceivedExertion`, `inRangeTimeRatio`, `passed`, `recommendation`과 계약 1.1.0의 `splitPaceCv`, `improvement`, `gapSource`, `elevationProfile`), `CalorieEstimate`, `TargetDistanceMeasurement`, 계약 1.6.0의 `FixedTimeDistanceMeasurement`, `RunStartSnapshot / Judgement`를 다시 정의하지 않고 009가 채우는 규칙과 추가 항목만 적는다. `?`는 null 허용이다.

## 1. 결과 리포트 — Report

### 001 필드에 대한 009 규칙

| 001 필드 | 009 규칙 |
| --- | --- |
| `inRangeTimeRatio?` | 0~1 원값. 목표 페이스가 없거나(측정), 짧은 기록, 판정 창 시간이 0이면 null. |
| `splitPaceCv?` (1.1.0 새 필드) | 1km GAP 구간 변동계수 0~1. 완주 구간 2개 미만이면 null. 통과에 쓰지 않는다. |
| `splitPaceVariationSecPerKm?` (1.1.0 deprecated) | 009는 쓰지 않는다(null). 초/km 필드에 0~1 값을 넣지 않는다. |
| `improvement` (1.1.0) | 아래 `Improvement`. 항상 하나. |
| `gapSource` (1.1.0) | `DEM` / `DEVICE` / `NONE`. 종료 처리에서 확정한 `gapSplits`의 고도 출처([contracts/gap-elevation.md](contracts/gap-elevation.md)). |
| `elevationProfile?` (1.1.0) | 아래 2절 `ElevationProfile`. DEM 조회가 실패하면 null. |
| `paceCollapsed?` (1.7.0, 쓰지 않음) | (2026-11-16, S15P31E104-622) 만들지 않았다. 깊이 가드는 판정 때 계산해 `passed`에만 반영하고, 화면은 저장된 기록으로 다시 계산한다(FR-003). 이전 설계: Boolean?. 깊이 가드에 걸렸으면 true, 걸리지 않았으면 false, 판정하지 않았으면 null. 화면은 저장값을 읽고 1.7.0 전 report의 null만 기존 소거법으로 추정한다. |
| `passed?` | 공통(기록 유지·기록 도전 같음, FR-003): 006 `completed=true` + `ratio ≥ 0.70` + 깊이 가드 통과(판정 구간 5분 이동 평균이 느린 쪽 경계 + 30초/km보다 느린 적 없음). 비율이 null이면 null. 여정별로 더하는 조건(2026-11-06): 줄이기 여정 `REDUCE`(1.6.0 전 `RECORD` 기록 포함): `TargetDistanceMeasurement` 존재 + 그 러닝 목표(`goalSnapshot.goal`)에 `targetTimeMs`가 있으면 `movingMs ≤ targetTimeMs`(FR-035. 기록 유지도 2026-11-05부터 같은 조건이라 `challengeGoal`이 아니라 그 러닝 목표를 본다). 늘리기 여정 `EXTEND`: `FixedTimeDistanceMeasurement` 존재 + `distanceMeters ≥ goalSnapshot.goal.distanceMeters`(report-1.3.0부터, FR-043. 2026-11-16 S15P31E104-622로 경사 보정 거리·0.99 여유 폐기). 버티기 여정 `HOLD`: 공통 조건만. |
| `perceivedExertion?` | 1~5. 결과 화면·011에서 바꿀 수 있다. 무효 측정은 항상 null. |
| `calories` | `MetCalorieEstimator` 결과, `metVersion = met-1.0.0`. 이동 시간 0이면 null. |
| `targetDistanceMeasurement` | 거리 고정 기록(줄이기 여정·거리 고정 측정, 1.6.0 전 `RECORD` 축 포함)에서 목표 거리를 채웠을 때만. |
| `fixedTimeDistanceMeasurement` (1.6.0) | 늘리기 여정 기록에서 이동 시간이 고정 시간에 닿았을 때만(FR-042). 출발부터 그 시점까지 실제 거리 `distanceMeters`를 저장하고 판정·표시에 이 값만 쓴다. 001 openapi 1.7.0의 `gapDistanceMeters`는 쓰지 않는다(deprecated, 2026-11-16 S15P31E104-622). 측정에서는 만들지 않는다. 종료 처리에서 한 번만 쓰고 다시 계산하지 않는다. |
| `recommendation` | `kind` = `MAINTENANCE` / `CHALLENGE` / `NONE`. `reason` = 억제 사유 코드를 `,`로 이은 문자열(`FATIGUE_SIGNAL`, `RPE_HIGH`, `CHECKIN_FATIGUE_HIGH`, `BELOW_THRESHOLD`, `NOT_CHALLENGE`) 또는 null. `userChoice` = `ACKNOWLEDGED` 또는 null. `chosenAt`은 `userChoice`와 함께 채운다. (1.6.0) `levelGuidance?` = 결과 수준 안내(FR-044) `{kind: CAN_CLEAR_HIGHER / TRY_AGAIN, stageNumber?}`. 004 `ResultLevelGuide`(kind·levelStageNumber)를 그대로 옮기며 `NONE`이면 null이다. 다음 러닝 추천과 같은 자리라 이 필드에 둔다. 있으면 `kind=CHALLENGE`, `reason=null`이고 화면은 추천 문구 대신 이 안내를 보인다. 억제 사유가 하나라도 있으면 null이고 기존 규칙대로 `MAINTENANCE`다. `CAN_CLEAR_HIGHER`의 `stageNumber`는 같은 여정 안 번호이고 현재 스테이지(승급했으면 새 현재)보다 커야 한다. `TRY_AGAIN`은 기록 도전 실패에만 쓰고 `stageNumber=null`이다. |
| `ruleVersion` | `report-1.3.0`(`shared/rules/report-rules.json`). 2026-11-09에 계획한 `report-1.4.0`(거리 여유·GAP 거리·처짐 저장)은 2026-11-16 폐기해 만들지 않았다(S15P31E104-622). 이전 버전 기록은 다시 판정하지 않는다. |

### 009 기기 보조값 (ReportDetail)

저장: Room `run_report_details`(PK/FK `runId`)만. 서버로 보내지 않는 기기 보조값이다. 결과 화면이 쓰는 확정 값은 모두 001 report 영역에 있으므로, 다른 기기에서는 이 행이 없어도 화면을 그린다(검증용 분자·분모만 비어 있다).

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `runId` | Id | |
| `judgementSkippedReason?` | `NO_TARGET_PACE` / `TOO_SHORT` / `NO_VALID_TIME` | 비율이 null인 이유. `TOO_SHORT`는 사용자가 "보관"했거나 답하지 않은 짧은 기록이다. "버리기"한 기록은 행 자체가 없다(5절). |
| `inRangeMs`, `judgedMs` | Long?, Long? | 비율의 분자·분모. 손계산 검증용. |
| `fastOutMs`, `slowOutMs` | Long?, Long? | 범위보다 빠른·느린 시간. 고칠 점 선택에 쓴다. |
| `durationGoalAchieved?` | Boolean | 시간 고정(늘리기·버티기 여정, 1.6.0 전 `DURATION` 축)에서 006 값을 복사해 화면에 따로 보인다(FR-007). |
| `levelBasis?` | `{kind: CONTINUOUS_TIME / CONTINUOUS_DISTANCE / FIXED_TIME_DISTANCE / TARGET_DISTANCE_TIME, value: Double}` | (1.6.0) 결과 수준 안내 계산에 쓴 값(FR-044, 004 `ResultLevelGuide.basisValue` 복사). 손계산 검증용. 버티기 시간·거리, 늘리기 고정 시간 안 실제 거리(FR-042, 2026-11-16 변경), 줄이기 목표 거리 실측 기록 순. |
| `finalizedAt` | Instant | 비율·통과·실측 기록을 쓴 시각. |
| `recommendationClosedAt?` | Instant | 결과 화면을 떠나 추천을 확정한 시각. |

`Improvement` (001 1.1.0 `Report.improvement`)

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `kind` | `FATIGUE` / `VARIATION` / `FAST` / `SLOW` / `NONE` | spec Key Entities의 피로 / 변동 / 빠름 / 느림 / 없음. 우선순위 FR-017. `NONE`도 기본 문구 하나를 보인다. |
| `phraseKey`, `text` | String, String | `FATIGUE`는 008 `ImprovementHint.text`, 나머지는 `report.fix.*`. `NONE`은 `report.fix.none`("지금처럼 달려요"). |
| `numbers` | Map<String, Double> | 근거 숫자. `FATIGUE`는 008 값, `VARIATION`은 `splitPaceCv`, `FAST`·`SLOW`는 해당 시간 비율. |

### 상태 전이

```text
(없음) ──종료 처리──▶ FINALIZED ──화면 이탈──▶ FINALIZED + recommendationClosedAt
                │
                └─ (2026-11-16 폐기) "워치만" 기록·데이터 수신 전 ─▶ (report 없음, 004 judgement=PENDING) ──수신 완료──▶ FINALIZED
```

- FINALIZED 뒤 `inRangeTimeRatio`, `splitPaceCv`, `passed`, `paceCollapsed`(1.7.0), `targetDistanceMeasurement`, `fixedTimeDistanceMeasurement`(1.6.0), `calories`, `gapSource`, `improvement`, `elevationProfile`과 tracking의 확정 `gapSplits`는 바꾸지 않는다. 서버는 바꾸려는 mutation을 001 계약대로 409 `INVALID_TRANSITION`(reason `REPORT_FINALIZED`)으로 거절한다. 비율과 통과가 서로 어긋나는 report는 422 `INVALID_TRANSITION`(reason `REPORT_INCONSISTENT`)이다. (1.6.0) 서버는 시작 조건의 `journeyKind`로 여정별 조건도 맞춰 본다. `EXTEND`인데 `passed=true`이면서 `fixedTimeDistanceMeasurement`가 없거나 실제 거리가 목표 거리보다 짧은 report(report-1.3.0부터), `fixedTimeDistanceMeasurement.fixedDurationMs`가 목표 `durationMs`와 다른 report, `EXTEND`가 아닌데 `fixedTimeDistanceMeasurement`가 있는 report는 같은 422다. `REDUCE`의 `targetDistanceMeasurement`도 같은 방식으로 맞춰 본다. `paceCollapsed`·`gapDistanceMeters` 검사와 `report-1.4.0`은 2026-11-16 폐기해 만들지 않았다(S15P31E104-622). 1.3.0 전 report는 예전 규칙으로 검사하고 다시 판정하지 않는다.
- `perceivedExertion`은 언제든 바꿀 수 있다. `recommendation.kind`·`reason`·`levelGuidance`는 `recommendationClosedAt` 전까지만 다시 계산한다. `userChoice`는 닫힌 뒤에도 011에서 바꾸지 않는다.

## 2. 지표 그래프 데이터 — ChartData

(2026-11-16: 별도 지표 그래프 화면은 spec에서 폐기했다(FR-012·FR-022~FR-028). `HEADWIND` 띠는 맞바람 구간 저장 폐기(S15P31E104-622)로 없앴다.)

저장하지 않는 파생 값이다. `ChartSeriesBuilder`가 001 기록과 아래 고도 프로필로 매번 만든다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `series` | Map<Metric, Series> | `Metric` = `PACE`, `GAP`, `CADENCE`, `ELEVATION`, `HEART_RATE`. 값이 없는 지표는 빠진다. |
| `Series.display` | List<(at: Instant, value: Double)> | 페이스는 5초 이동 평균 후 LTTB 600점 이하. |
| `Series.raw` | List<(at: Instant, value: Double)> | 커서 값 조회용 원본. 심박은 `trusted` 샘플만. |
| `Series.gaps` | List<TimeRange> | 값이 없는 구간(심박 끊김, `SIGNAL_LOST`·`APP_GAP`). 선을 끊는다. |
| `bands` | List<Band> | `Band(kind, start, end)`. `kind` = `TARGET_RANGE`(페이스 차트 y 범위 띠), `FIRST_KM`, `AFTER_FATIGUE`, `PAUSE`. |
| `timeAxis` | `(start: Instant, end: Instant)` | 모든 차트 공용. 시작 ~ 종료 경과 시각. 심박 시각은 013이 휴대폰 기준으로 보정해 저장한 값을 그대로 쓰고 009가 다시 보정하지 않는다(FR-027). |

띠 원천: `FIRST_KM`는 누적 거리 1000m 도달 시각까지, `AFTER_FATIGUE`는 첫 `FATIGUE` 신호 `startedAt`부터 종료까지, `PAUSE`는 001 `pauses`와 `Tracking.segments`의 `STOPPED_EXCLUDED`.

### 고도 프로필 — ElevationProfile (저장)

저장: 001 계약 1.1.0 `Report.elevationProfile`. DEM 결과를 재열람·다른 기기에서 다시 조회하지 않기 위해서다. 009 전용 Room 표는 두지 않는다.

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
| `stageNumber?` | Int | 시작 조건의 선택 스테이지. 측정은 null. |
| `elapsedMs` | Long | 달린 시간 표시값. |
| `inRangeRatioPercent?` | Int | 비율 내림 정수. 비율이 null이면 카드에서 그 줄을 뺀다. |
| `comparisonText?` | String | 011 RC-07 문구. 사용자가 켰을 때만. |
| `imagePath` | String | 앱 내부 경로. 기록을 합성한 카드 이미지. 공유·원본 보기에 쓴다. |
| `createdAt`, `sharedAt?` | Instant, Instant? | `sharedAt`은 공유 시트를 연 마지막 시각. |

사진만 담은 이미지(011 DEC-011-16): `PHOTO`를 저장할 때 기록 글자 없이 사진만 1080×1350으로 다시 그린 파일을 `files/cards/{id}-photo.webp`에 함께 쓴다. 경로는 카드 id로 정하므로(`CardPhotoFiles`) 표에 열을 두지 않는다. 011 앨범 칸이 쓰고, 파일이 없으면(이 규칙 전 카드·쓰기 실패) 앨범은 섬을 그린다. 카드를 바꾸거나 기록을 지우면 합성 이미지와 함께 지우고, 앱 시작 정리는 같은 id의 합성 이미지가 남아 있으면 이 파일도 남긴다.

검증: 카드 데이터에는 좌표·경로·닉네임·사진 EXIF가 없다(FR-031). `imagePath`와 사진만 담은 이미지는 앱 내부 저장소만. 사진만 담은 이미지도 Bitmap으로 다시 그려 EXIF를 남기지 않는다.

상태 전이: `PREVIEW(메모리) → SAVED → SHARED`. 사진을 고르지 않고 결과 화면을 나가면 `AUTO`를 바로 `SAVED`로 만든다.

## 4. 비교 대상 축하 이력

따로 저장하지 않는다. spec의 "비교 대상 축하 이력"은 011의 **누적 거리 이정표**(`DistanceMilestone`, 011 data-model 2절)와 같은 사실이라 그 엔티티 하나를 쓴다. 011이 대상·처음 넘은 러닝을 정해 행을 만들고, 009는 축하를 보인 뒤 `celebratedAt`만 채운다. 서버 반영은 011의 `POST /me/distance-milestones:sync`(`MARK_CELEBRATED`)로 하며, 서버는 `celebratedAt`이 이미 있으면 기존 값을 유지하고 `DUPLICATE`를 돌려준다.

## 5. 짧은 기록 전송 보류 — UploadHold

저장: Room `run_upload_holds`만(서버 동기화 없음, [research.md](research.md) 15절). FR-006의 짧은 기록을 사용자가 답할 때까지 서버로 보내지 않기 위한 표다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `runId` | Id | PK, FK → run. 행이 있으면 001 sync가 그 run의 `START`를 뺀 영역 outbox 행을 보내지 않는다. |
| `heldAt` | Instant | 006 종료 저장 시각. 같은 트랜잭션에서 넣는다. |

만드는 조건: `ShortRunPolicy.shouldHold`가 true(거리 < 500m 또는 이동 < 3분, 004 배치 목표 미달성, 측정·`START_FAILED` 아님). 이동 3분 미만 기록은 그 전에 `ShortRunPolicy.shouldDiscard`로 006 종료 저장 직후 지우므로, 실제로 hold가 남는 기록은 이동 3분 이상·거리 0.5km 미만이다(spec FR-006). ("워치만" 기록 예외는 2026-11-16 "워치만" 방식 삭제로 없앴다.)

"저장할까요?"를 묻는 조건(`ResultViewModel`): hold 행이 있을 때다. hold 여부는 화면이 다시 만들어질 때마다 Room에서 읽고 캐시하지 않는다. 그래서 hold가 풀린 뒤 복원된 결과 화면에는 질문이 없다. ("워치만" 짧은 기록 예외는 2026-11-16 워치만 방식 삭제로 없앴다.) 결과 알림 진입(`entry=NOTIFICATION`)에서만 묻던 규칙은 진입 경로 구분을 빼면서 같이 뺐다(2026-11-06).

상태 전이:

```text
(006 종료 저장) ─▶ HELD ──"보관"·응답 없이 결과 화면 이탈──▶ (행 삭제, 전송)
                     ├──다음 프로세스 시작(앱이 종료됐던 경우)──▶ (행 삭제, 전송)
                     └──"버리기"──▶ (행·보내지 않은 outbox·run 집계·ReportDetail 함께 삭제)
```

- 해제는 hold 행만 지운다. report(비율·통과 null, `judgementSkippedReason=TOO_SHORT`)는 종료 처리(`FinalizeRunResultUseCase`)가 묻기 전에 이미 로컬에 썼고, 그 outbox 행이 해제와 함께 나간다.
- "버리기"는 001 "outbox 삭제는 ack 반영 트랜잭션에서만" 규칙의 유일한 예외다. 종료 tracking 영역이 이미 서버에 ack된 기록은 지우지 않고 "보관"과 같이 처리하며 "판정 없이 보관" 문구를 보인다.
- "버리기"는 `PENDING` outbox 행만 지우고 `SYNCING` 행(전송 중인 `START` 등)은 남긴다. 그 뒤 ack가 왔을 때 대상 outbox 행이나 run 행이 없으면 001 sync는 오류 없이 무시한다.
- "버리기" 뒤 서버에는 시작 영역만 있는 미종료 run이 남는다. 정리(삭제·만료) 방식은 확인 필요(001 담당, [research.md](research.md) 15절, tasks T090)다.

## 6. 001과의 관계

- 읽기: 시작 조건(`targetPace`, `axis`, `journeyId`·`journeyKind`(1.6.0), `goalSnapshot.goal`, `challengeGoal`, `weightKg`), tracking 영역 전체, 체크인, 004 `judgement`. 결과 수준 안내(FR-044)는 004 `ResultLevelRule.evaluate`가 계산한 `ResultLevelGuide`를 받아 억제 조건만 거쳐 쓴다. 009는 스테이지 목표 목록과 비교해 결과 수준을 다시 계산하지 않는다.
- 구간: tracking의 `pauses`, `segments`(`STOPPED_EXCLUDED`·`SIGNAL_LOST`·`APP_GAP`). 멈춤·끊김은 006이 기록하고 009는 읽기만 한다. 맞바람 구간(`HEADWIND`)은 2026-11-16 저장을 없앴다(S15P31E104-622).
- 쓰기: report 영역, `CalorieEstimate`, `TargetDistanceMeasurement`, `FixedTimeDistanceMeasurement`(1.6.0), `run_upload_holds`(해제·버리기. 만들기는 006 종료 저장). `RunRepository.supplementReport`로 쓰고 영역 revision은 001 규칙을 따른다. tracking의 확정 `gapSplits`는 종료 처리에서 한 번만 쓴다(유일한 writer, [contracts/gap-elevation.md](contracts/gap-elevation.md)).
- 008의 `FatigueEvaluation`(`tracking.fatigueEvaluation`)는 읽기만 하고 다시 계산하지 않는다. `FatigueEvaluation`은 종료 처리에서 008 `FatigueFinalizer.finish(runId)`를 불러 얻는다.

### 실제 화면의 표시 보정

원본 Series.raw와 ChartSeriesBuilder의 시계열은 수정하지 않는다. UI 매핑에서 Series.display의 시각을 유지한 사본에만 시간 가중 보정값을 넣는다. 원본 지표는 커서와 판정·저장에 계속 사용한다. 표시 보정은 공백·일시정지 경계에서 분리하며 점 수를 늘리지 않는다.

### 결과 그래프의 유효 경로 (T098)

저장 Tracking은 그대로 둔다. ChartRouteValidator가 저장 seq 순서로 LocationFilter에 입력해 counted 점만 가진 계산용 복사본을 만든다. 같은/역행 시각은 제외하고 기록된 정지·신호·앱 공백 경계에서 기준점을 분리한다. 경계를 가로지른 두 점만 남으면 계산용 SIGNAL_LOST 구간을 더해 그 사이 이동을 추측하지 않는다. 이 구간은 DB에 쓰지 않으며 화면의 원래 PAUSE 띠와 별개다. ChartSeriesBuilder만 이 복사본을 사용해 페이스·GAP·고도 거리축·첫 1km를 만든다. 심박·케이던스는 원래 센서 시리즈를 유지한다. Series.raw는 이 유효 경로로 계산한 지표이며, 기존 표시선 보정 전 커서 값이다. 짧은 불량점은 건너뛰어 유효점 사이를 계산하고 유효점 사이가 10초를 넘으면 기존 그래프 공백 처리를 쓴다.

### 페이스 표시 축 (T099)

PaceChartViewport는 표시선에서 선택적인 ChartRange만 계산한다. Series.raw/display/gaps는 수정하지 않는다. 확대 여부는 화면의 저장 가능한 Boolean 상태이며 새 기록 시간축에서는 기본 확대다. 페이스·GAP만 대상이고, 전체 범위를 켜면 명시적 yRange를 해제해 기존 전체 min/max 축으로 돌아간다. 표시 축 밖 값도 커서로 조회되며 데이터에서 삭제하지 않는다.

### 점선·배경 표시 (T100)

SyncedMetricChart.bandLegend는 카드 안에 실제 표시하는 상태 띠의 색·이름을 담는 UI 모델이다. FIRST_KM·TARGET_RANGE는 ChartData.bands에 남기되 009의 timeBands/legendKinds와 y 배경에서 제외한다. 점선 bridge의 start/end/x/y는 유지하고 색·선 두께·대시 패턴만 바꾼다. Series와 커서·축 범위는 변경하지 않는다.

### 페이스 y축 방향 (T101)

ChartAxis.reversed와 ChartPlot.yReversed는 저장하지 않는 표시 옵션이다. false는 기존 큰 값 위, true는 작은 값 위다. ChartRange는 min < max를 유지하고 position의 y 투영만 바꾼다. 확대/전체 범위 선택과 원본 Series·커서는 유지한다.
