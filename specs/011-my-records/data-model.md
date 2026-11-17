# 011 데이터 모델

001 [data-model.md](../001-foundation/data-model.md)의 타입(`Id`, `Instant`, `LocalDate`, `Kg`, `Meters`, `Pace`, `Axis`, `Goal`)과 엔티티(RunRecord, RunStartSnapshot/Judgement, CalorieEstimate, TargetDistanceMeasurement, MeasurementResult, LadderReplacementHistory, ConsentRecord, StageState)를 그대로 쓴다. 여기서는 011이 새로 소유하는 저장 엔티티와 화면용 read model만 정의한다. `?`는 null 허용, null은 미측정·해당 없음이며 0으로 바꾸지 않는다.

## 소유 범위

| 구분 | 엔티티 | 저장 위치 | 동기화 |
| --- | --- | --- | --- |
| 저장 | 체중 기록 `WeightRecord` | Room·PostgreSQL `weight_records` | outbox + cursor |
| 저장 | 누적 거리 이정표 `DistanceMilestone` | Room·PostgreSQL `distance_milestones` | outbox + cursor |
| 저장 | 결과 열람 `RunResultView` | Room `run_result_views` | 없음 |
| ~~저장~~ | ~~감량 안내 표시 `WeightPaceNotice`~~ (2026-11-16 삭제, S15P31E104-622) | ~~Room `weight_pace_notices`~~ 표 삭제 | 없음 |
| 파생 | 기록별 케이던스 요약 `RunCadenceSummary` | Room `run_cadence_summaries` | 없음(재생성 가능) |
| 서버 전용 | 학습용 기록 `TrainingRecord` | PostgreSQL `training.training_records` | 앱 노출 없음 |
| 서버 전용 | 가명 대응표 `PseudonymLink`, `PseudonymRunLink` | PostgreSQL `training_link.*` | 앱 노출 없음 |
| 서버 전용 | 수집 작업 `TrainingJob` | PostgreSQL `training_link.training_jobs` | 없음 |
| 상수 | 비교 대상 `ComparisonTarget` | `core/domain` catalog | 없음 |
| 조회 | 목록 항목·상세·주간 요약·성장 비교점·앨범 칸·체중 추이 | Room query 결과 | 없음 |

## 1. 체중 기록 — WeightRecord

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| id, userId | Id, Id | 생성 기기에서 UUIDv4. |
| measuredAt | Instant | 측정 시각. 미래 시각(서버 시각 + 5분 초과)은 거절. |
| zoneId, localDate | ZoneId, LocalDate | 측정 시점의 시간대·날짜. 직접 입력은 입력 화면의 날짜·시각과 기기 시간대, HC는 기록의 zone offset으로 정한다. 저장 후 바꾸지 않는다. |
| weightKg | Kg | 30 ≤ w ≤ 200(초안). MANUAL은 0.1kg 단위. |
| source | `MANUAL` / `HEALTH_CONNECT` | MANUAL은 011·002, HEALTH_CONNECT는 013이 만든다. |
| entryPoint | `RECORDS` / `ONBOARDING` / `GOAL_CHANGE` / `HEALTH_CONNECT`? | `addManual`은 `RECORDS`·`ONBOARDING`·`GOAL_CHANGE`만 받고, `HEALTH_CONNECT`는 `upsertFromHealthConnect`가 넣는다. 감사·테스트용이며 표시 규칙에는 쓰지 않는다. |
| externalRecordId | String? | HEALTH_CONNECT면 필수(HC metadata id). `(userId, source, externalRecordId)` unique. MANUAL은 null. |
| createdAt | Instant | 로컬 저장 시각. |
| revision, updatedAt, changeSeq | 001 서버 메타데이터 | 서버 발급. |
| syncState | 001과 같은 enum | Room 전용. |

- 상태 전이: 생성 뒤 값 변경·삭제 없음(append-only). 같은 HC 기록 재수신은 기존 행을 유지하고 새 행을 만들지 않는다(013 FR-029). 탈퇴 때 001 purge로 지운다.
- 일별 대표값(`DailyWeight`)은 저장하지 않는 조회 값이다: `{localDate, weightKg, source, recordId}`. 같은 날 MANUAL 중 `measuredAt` 최신, 없으면 HEALTH_CONNECT 중 최신.
- 프로필 반영: `WeightRecordRepository`가 체중 쓰기의 유일한 원본이다. 체중 기록 insert와 같은 `core/data` Room 트랜잭션에서 `CurrentWeightPolicy`가 전체 기록 중 최신 `localDate`의 일별 대표값을 001 `UserProfile.currentWeightKg` 후보로 정하고, 값이 다를 때만 프로필을 바꾸고 profile patch를 outbox에 넣는다. 002·013은 `currentWeightKg`를 직접 patch하지 않는다. 이미 시작한 run의 `RunStartSnapshot.weightKg`·칼로리는 바뀌지 않는다.

## 2. 누적 거리 이정표 — DistanceMilestone

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| id, userId | Id, Id | |
| targetKey | String | `ComparisonTarget.key`. `(userId, targetKey)` unique. |
| catalogVersion | String | 만들 때의 catalog 버전. |
| runId | Id | 처음 넘은 러닝. 같은 계정의 run만. |
| cumulativeBeforeMeters, cumulativeAfterMeters | Meters, Meters | before < targetDistance ≤ after. |
| reachedAt | Instant | 이정표를 만든 시각. |
| celebratedAt | Instant? | 009가 축하를 보여 준 시각. null → 값으로 한 번만. |
| revision, updatedAt, changeSeq, syncState | 001과 같음 | |

- 생성 조건: 001 계약 1.1.0 `RunCompleted(runId, origin)`의 origin이 `LOCAL_FINISH`·`WATCH_TRANSFER`인 run만 평가한다. `SYNC_RESTORE`(전체 복원)·cursor로 받은 run에서는 만들지 않는다. 한 run이 여러 대상을 넘으면 대상마다 행이 생긴다.
- 상태 전이: `CREATED(celebratedAt=null) → CELEBRATED`. 되돌리지 않는다. 서버는 같은 `(userId, targetKey)`의 두 번째 생성 요청을 `DUPLICATE`로 처리하고 기존 행을 돌려준다.
- 009의 "비교 대상 축하 이력"과 같은 사실이므로 009는 이 엔티티를 읽고 `celebratedAt`만 쓴다.

## 3. 결과 열람 — RunResultView (Room 전용)

필드: `runId: Id`(PK, run FK), `firstViewedAt: Instant`, `origin: RESULT_SCREEN / RECORD_DETAIL / RESTORE`.

- 행이 없는 완료 run은 목록에서 "새 결과". 009 결과 화면·011 상세 진입 때 insert-or-ignore. `RESTORE`는 011 `RunCompletedSubscriber`가 `RunCompleted(origin = SYNC_RESTORE)`를 받을 때 넣는다.
- 서버 전체 복원 트랜잭션에서 받은 run은 `origin = RESTORE`로 함께 넣는다.

## 4. 감량 안내 표시 — WeightPaceNotice (Room 전용)

(2026-11-16 삭제, S15P31E104-622) 주간 감량 속도 안내(FR-026)를 없애 이 표도 Room 마이그레이션으로 지웠다. 아래는 이전 정의다.

필드: `userId: Id`, `belongingWeek: LocalDate`(PK 일부), `shownAt: Instant`, `lossKg: Double`. 같은 주에 행이 있으면 안내를 다시 보여 주지 않는다.

## 5. 기록별 케이던스 요약 — RunCadenceSummary (파생)

필드: `runId: Id`(PK), `avgSpm: Double`, `validMs: Long > 0`, `trackingRevision: Long`.

- run의 tracking revision이 이 값과 다르면 다시 계산한다. cadence sample이 없거나 유효 시간이 0이면 행을 만들지 않는다.
- 유효 시간: 연속 sample 간격 ≤ 10초(임시)이고 일시정지 구간 밖인 간격의 합. `avgSpm = Σ(spm × 간격) / validMs`.

## 6. 비교 대상 — ComparisonTarget (상수)

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| key | String | 영문 대문자 상수, catalog 안에서 unique. 이정표가 참조하므로 바꾸지 않는다. |
| name | String | 화면 이름(예 "에펠탑 높이"). |
| distanceMeters | Meters | > 0. spec 초안 표. |
| unit | `COUNT`(개) / `TIMES`(번) / `LAPS`(바퀴) | |
| category | `HEIGHT` / `ROUTE` / `COURSE` | |

목록(버전 `2026-11-11`, DEC-011-15): `EIFFEL_TOWER` 330m, `HALLASAN` 1,950m, `EVEREST` 8,850m, `MARIANA_TRENCH` 10,994m, `PANAMA_CANAL` 82,000m, `LONGEST_BRIDGE` 164,800m, `JEJU_OLLE` 437,000m, `CAMINO_DE_SANTIAGO` 800,000m, `SAHARA_CROSSING` 1,800,000m, `USA_CROSSING` 3,940,000m, `KOREA_COASTLINE` 4,544,000m, `EARTH_CORE` 6,371,000m, `GREAT_WALL` 8,852,000m, `TRANS_SIBERIAN` 9,289,000m, `POLE_TO_POLE` 20,004,000m, `GEO_SATELLITE` 35,786,000m, `EARTH_LAP` 40,075,000m, `MOON` 384,400,000m. 서버 이정표 허용 목록과 같아야 한다. 2026-10-19 초안 key(`LOTTE_WORLD_TOWER`, `HALF_MARATHON`, `FULL_MARATHON`, `SEOUL_DULLE_GIL`, `SEOUL_DAEJEON`, `SEOUL_BUSAN`, `HAN_RIVER`)로 이미 저장된 이정표는 지우지 않는다.

서버의 현재 버전 허용 목록은 위 18개다. 업데이트 전 outbox 호환 예외로 `draft-2026-10-19` CREATE는 당시 고정 key·거리 기준으로 별도 검증한다. 요청 필드로 생성 당시 앱 상태를 증명할 수 없어 구버전 앱이 새로 만든 요청도 받는다. 구버전 key도 원래 `catalogVersion`과 함께 저장·조회하며 새 앱의 비교 문구·장면 대상에는 넣지 않는다. 기존 행이나 outbox를 재작성하지 않고 DB migration도 하지 않는다. 호환 종료일은 현재 미정이고 자동 만료는 없다. 구버전 앱 강제 업데이트와 대기 outbox 처리 확인 후 별도 변경으로 종료한다(DEC-011-15 보완).

장면에 마지막으로 보여 준 누적 거리(`lastShownCumulativeMeters`)는 이 기기 사용자별 설정 값으로만 두고 서버에 올리지 않는다(FR-019a). 세션 초기화와 저장값 조회가 끝나기 전에는 진입 연출과 저장을 시작하지 않는다. 조회 실패는 저장값 없음과 구분해 재시도를 안내하고, 저장값을 덮어쓰지 않는다.

비교 문구 read model `ComparisonPhrase`: `{targetKey, ratio: Double, form: MULTIPLE_INT / MULTIPLE_ONE_DECIMAL / HALF / ONE_THIRD / PERCENT, displayValue: String}`.

## 7. 화면 read model

모두 Room query + `core/domain` 규칙으로 만든 조회 값이며 저장하지 않는다.

### 7.1 목록 항목 — RecordListItem

`runId`, `startedAt`, `localDate`, `kind`, `distanceMeters`, `movingMs`, `isNewResult: Boolean`(RunResultView 없음), `notUploaded: Boolean`(syncState ≠ SYNCED), `assessment: {type: FIRST/REASSESSMENT, valid, invalidReason?, ladderChoice?}?`(측정일 때 MeasurementResult와 LadderReservation에서), `verdict: PENDING/PASSED/FAILED?`.

`verdict`는 결과 화면(009 `ResultHeader.verdict`)과 같은 기준으로 고른다(FR-034, DEC-011-10). 판정 규칙을 새로 만들지 않고 저장 값만 읽는다.

| run 종류 | 읽는 값 | 표시 |
| --- | --- | --- |
| 공통 | report 없음(`report_rule_version` null) 또는 기록 도전의 004 판정 `PENDING` | `PENDING`("판정 중") |
| 기록 도전 | 001 judgement.status(004) | `PASSED`("통과") / `FAILED`("실패") |
| 기록 유지 | 009 `report.passed` | `PASSED` / `FAILED`, null이면 표시 없음 |
| 측정 | 없음 | 표시 없음. `assessment.valid = false`면 목록에 "무효" 배지만 붙이고 `invalidReason`은 상세에서 보인다 |

004의 `NOT_APPLICABLE`은 표시 값으로 쓰지 않는다. "판정 대상 아님" 문구는 없다.

### 7.2 상세 — RecordDetail

001 RunRecord·start snapshot·report·judgement 값을 그대로 담는다. 추가 계산 없이 다음만 조합한다.

- `startConditions`: 당시 축·여정(`journeyId`·`journeyKind`, 001 계약 1.6.0)·현재 스테이지·선택 스테이지·도전 대상·목표(001 snapshot). 스테이지 번호는 그 여정 안 번호라 기록 상세에서는 여정 종류와 함께 보인다. 최근 러닝 목록에는 스테이지를 보이지 않고, 앨범 하루 시트 러닝 줄은 번호만 쓴다(2026-11-16). 현재 stage로 바꾸지 않는다.
- `distance`, `elapsedMs`, `movingMs`, `averagePace?`, `splits`(1km·잔여), `stepCount?`, `cadence?`(RunCadenceSummary, 없으면 "측정 안 됨"), `calories: {kcal?, weightSource}`("추정" 표시).
- `durationAxis?`: 시간 고정(늘리기·버티기 여정, 1.6.0 전 `DURATION` 축)이면 `{movingMs, maxContinuousMovingMs?, durationGoalAchieved?}`. 과거 null은 "정보 없음".
- `fixedTimeDistance?`: (1.6.0) 늘리기 여정이면 `CALCULATING`(report 없음) / `MEASURED(distanceMeters, targetDistanceMeters)` / `INCOMPLETE`(report 있고 행 없음 = 고정 시간 미달). 001 `FixedTimeDistanceMeasurement`를 읽기만 한다.
- `holdDistance?`: (1.6.0) 버티기 여정 거리 고정이면 `maxContinuousDistanceMeters`.
- `inRangeTimeRatio?`("목표 페이스를 지킨 시간"), `passed?`, `judgementStatus`, `promotionApplied`, `perceivedExertion?`.
- `verdict?`: 7.1과 같은 규칙으로 고른 판정. 상세 머리 배지와 판정 카드의 "판정" 줄에 쓴다.
- 승급 줄: 004 판정과 섞지 않고 `promotionApplied`를 따로 보인다. 기록 도전은 "승급함"·"승급 안 함"(004 판정 `PENDING`이면 줄 없음), 그 밖의 run은 "승급 대상 아님"이다.
- `targetDistance?`: `CALCULATING`(report 없음) / `MEASURED(movingMs)` / `INCOMPLETE`(report 있고 실측 행 없음).
- `feedback`: 010 상태(`READY(text)` / `HIDDEN` / `NOT_GENERATED` / `PENDING`). 감춤 문장은 담지 않는다.
- `xpEntries`: 012 해당 run 적립 내역.

### 7.3 최근 7일·주간 요약 — WeeklySummary

| 필드 | 타입 | 출처·규칙 |
| --- | --- | --- |
| window | `{from: LocalDate, to: LocalDate}` | to = 현재 시간대 오늘, from = to − 6 |
| runCount | Int | window 안 완료 기록 수. 0이면 "최근 7일 기록이 없어요" |
| avgDistanceMeters, avgMovingMs | Double?, Double? | 값이 있는 기록의 산술 평균 |
| aggregatePaceSecPerKm | Double? | Σmoving ÷ Σdistance(둘 다 유효) |
| weightedCadenceSpm, cadenceValidMs | Double?, Long | RunCadenceSummary 가중 평균 |
| splitPaces | List<`{index, paceSecPerKm, sampleCount}`> | 완성 구간이 있는 index만 |
| weekStart | LocalDate | 현재 시간대 이번 주 월요일 |
| dailyDistances | 7 × `{date, meters}` | belongingWeek = weekStart, 측정 포함, 없는 날 0 |
| weeklyCompleted, weeklyTarget | Int?, Int? | 004 주간 러닝 안내. stage 없으면 null(안내는 띄우지 않음, DEC-011-11) |
| weeklyCaloriesKcal, caloriesMissingCount, defaultWeightUsed | Double, Int, Boolean | belongingWeek = weekStart |

### 7.4 성장 비교점 — GrowthPoint / GrowthSeries

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| seriesKey | `{axis, metric, targetDistanceMeters?, fixedDurationMs?, configuration?}` | 같은 key끼리만 선 연결. (1.6.0) `fixedDurationMs`는 `FIXED_TIME_DISTANCE`의 고정 시간 |
| metric | `ASSESSMENT_SUSTAINED` / `CHALLENGE_MOVING` / `FIXED_TIME_DISTANCE` / `DISTANCE` / `RECORD_ACTUAL` / `RECORD_ESTIMATE` | RECORD_ESTIMATE는 선 없이 점만. (1.6.0) `FIXED_TIME_DISTANCE`는 늘리기 여정의 고정 시간 안 거리(m), `DISTANCE`는 새 스테이지 규칙 전 버전의 달리는 거리 축 기록에만(`ruleVersion`으로 판단). 코드 값 `RECORD_*`는 이름만 남기고 거리 고정 축을 뜻한다 |
| sourceRunId, measurementId? | Id, Id? | 원본 참조 |
| at | Instant | 시작 시각 |
| localDate, zoneId | LocalDate?, ZoneId? | 시작 당시 snapshot의 날짜·시간대. 성장 그래프와 점 상세에서 현재 기기 시간대나 UTC 날짜로 바꾸지 않는다. 표시 근거가 없으면 정보 없음으로 둔다. |
| value | Double? | ms 또는 m. null이면 valueState로 사유 표시 |
| valueState | `VALUE` / `CALCULATING` / `INCOMPLETE` / `MISSING_MEASUREMENT_INFO` | VALUE만 선에 연결 |
| judgementState | `PENDING`("판정 중") / `PASSED` / `FAILED` / `NOT_APPLICABLE` | 001 judgement 그대로. 화면에서 `NOT_APPLICABLE`은 판정 문구 없이 승급 줄만 "승급 대상 아님"으로 보인다(DEC-011-10) |
| isFirstValid, isLatestValid | Boolean, Boolean | 계열 안 최초·최근 유효 측정 |
| ladderId, stageNumbers | Id?, `{current, selected, challenge}`? | 당시 snapshot |
| journeyId, journeyKind | Id?, `EXTEND` / `REDUCE` / `HOLD`? | (1.6.0) 당시 snapshot. 1.6.0 전 run은 null |
| ruleVersion | String? | (1.6.0) run 시작 조건·측정 결과에 저장된 스테이지 규칙 버전. 거리 축 기록이 새 거리 고정인지 이전 달리는 거리인지 가르는 데만 쓴다. 없으면 이전 버전으로 본다 |
| estimateSourceDistanceMeters | Meters? | RECORD_ESTIMATE일 때 측정 거리. 값(`value`)은 001 계약 1.1.0 `MeasurementResult.estimatedTargetTimeMs`(003 저장)를 그대로 쓰고, null이면 점을 만들지 않는다 |

계열 구성 규칙:

- 시간 고정(`DURATION`): `ASSESSMENT_SUSTAINED`는 configuration(`WALK_RUN`/`COMFORTABLE`)별로 따로(2026-11-09부터 003 처음 달려요 측정도 `COMFORTABLE`이라 같은 계열에 들어가고, `WALK_RUN` 계열은 이전 측정만 남는다), `CHALLENGE_MOVING`은 별도 영역. (1.6.0) 늘리기 여정 기록 도전은 fixedDuration별 `FIXED_TIME_DISTANCE` 계열을 더하고 값은 001 `FixedTimeDistanceMeasurement.distanceMeters`를 그대로 쓴다. 행이 없으면 report 유무에 따라 `CALCULATING`·`INCOMPLETE`다.
- 거리 고정(`ruleVersion`이 새 스테이지 규칙 버전(`stage-2.0.0`) 이상인 `DISTANCE` run·측정과 1.6.0 전 `RECORD` run): targetDistance별 `RECORD_ACTUAL` 계열과 `RECORD_ESTIMATE` 점.
- 이전 달리는 거리 축(`ruleVersion`이 새 스테이지 규칙 버전보다 낮거나 없는 `DISTANCE` run·측정): 측정·도전 모두 `DISTANCE` 한 계열로 이전 축 추이에 남긴다. 날짜나 `journeyId` 유무로 가르지 않는다(2026-11-06 사용자 결정). 체중 기록은 별도 추이로 다룬다.
- 무효 측정·기록 유지는 점을 만들지 않는다. 축·고정값·목표 거리가 바뀌면 key가 달라져 이전 계열이 따로 남는다.
- 여정 전환 표시는 001 `LadderReplacementHistory`(spec 이름 여정 전환 이력: `appliedWeek`, `reason`, `newJourneyKind`, `newStartStageNumber`)를 같은 화면의 이력 목록으로 붙인다. 1.6.0부터 새 여정은 스테이지 1에서 시작하므로 번호를 이어 붙여 보이지 않고 여정 종류와 함께 보인다.

### 7.5 누적 거리 — CumulativeDistanceCard

`totalMeters`(완료 run의 `distanceMeters` 합, id당 1회), `phrases: List<ComparisonPhrase>`(0~2개), `emptyGuide: Boolean`(total = 0).

### 7.6 앨범 칸 — AlbumDayCell

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| month | YearMonth | `localDate`의 연월 |
| localDate | LocalDate | 하루 한 칸, DESC. 그 달 전체를 한 목록으로 읽는다(DEC-011-16, 페이지 없음) |
| runIds | List<Id> | 그날 완료 run(시작 시각순) |
| cardKind | `PHOTO` / `AUTO` / `NONE` | 009 기록 카드. 사진 카드가 하나라도 있으면 PHOTO |
| photoPath? | String | PHOTO 칸 그림. 대표 사진 카드의 사진만 담은 이미지 경로(009 `CardPhotoFiles`, `cards/{id}-photo.webp`). PHOTO가 아니면 null. 파일이 없으면 화면이 섬을 그린다 |
| stageNumber | Int | AUTO·NONE 칸에 그릴 섬. 그날 첫 run의 선택 스테이지, 측정만 있으면 1 |
| distanceMeters | Double | 그날 완료 run 거리 합. 월 통계의 총 거리에 쓴다 |
| isToday | Boolean | 현재 시간대 오늘과 같은 날 |

앨범 달(`AlbumMonth`)은 `month`, `cells`(그 달 전체), 월 통계 `runDays`·`totalDistanceMeters`·`photoCards`(그 달 전체 기준)를 담는다.

### 7.7 체중 추이 — WeightTrend

`points: List<DailyWeight>`, `weeklyComparison: {thisWeekKg?, lastWeekKg?, lossKg?, state: OK / TOO_FAST / INSUFFICIENT}`, `noticeAlreadyShown: Boolean`, `emptyGuide: Boolean`. 영역의 접힘·펼침은 화면 상태이며 스테이지 축이나 체중 조회 모델에 저장하지 않는다.

## 8. 학습용 기록 — TrainingRecord (서버 `training` schema)

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| sourceRefKey | Id | PK. run마다 무작위 UUID. runId와 계산 관계 없음. |
| pseudonymKey | Id | (사용자, 학습 동의 id)마다 무작위 UUID. |
| consentTextVersion, consentAgreedAt | String, Instant | 적용 동의. |
| sequenceIndex | Int | 같은 pseudonymKey 안 시작 순번(0부터). |
| dayOfWeek, startHourLocal, daysSincePrevious | Int, Int, Int? | 날짜 대신 쓰는 상대 정보. |
| startConditions | JSONB | kind, axis, journeyKind?(1.6.0, `EXTEND`/`REDUCE`/`HOLD`), journeyRefKey?, currentStage, selectedStage, challengeStage?, goal, targetPace?, checkIn `{pain, painAreas, fatigue}`?(001 계약 1.1.0 `painAreas`). 측정과 1.6.0 전 run은 journey 값이 null |
| journeyRefKey | Id? | `startConditions` 안 여정 구분 키. 같은 pseudonymKey 안에서 원본 여정마다 무작위 UUID 하나를 만들고 `PseudonymJourneyLink`에만 대응을 남긴다. 원본 journeyId와 계산 관계 없음(`sourceRefKey`와 같은 방식) |
| outcome | JSONB | inRangeTimeRatio?, passed?, judgementStatus, promotionApplied, perceivedExertion?, distanceMeters, movingMs, splitPaces, gapSplitPaces, cadence `{avg, early, late}`?, heartRate `{avg, max, drift}`? |
| signals | JSONB | fatigue `[{kind, causes, evidence, spoken}]`, voice `[{phraseKey, triggerKind?}]`, fatigueEvaluation?(평가 여부·미평가 사유·케이던스/GAP 가용 여부·심박 기준·드리프트·과강도 합계, 원본 시각 제외) |
| recommendation | JSONB? | `{kind, userChoice?}`(009 FR-021 응답). 실제 다음 선택이 아님. |
| environment | JSONB | weather `[{windSpeedMps, windDirectionDegrees}]`(시각 없이 순서만) |
| nextRun | JSONB? | `{sourceRefKey, kind, journeyKind?, journeyRefKey?, currentStage, selectedStage, goal, inRangeTimeRatio?, passed?, perceivedExertion?}`. 연결 불가면 null. |
| supplementedAt | JSONB | 영역별(`start`, `tracking`, `report`, `judgement`, `heartRate`) 마지막 보충 시각. |
| createdAt, updatedAt, expiresAt | Instant | expiresAt = createdAt + 2년. 보충으로 바꾸지 않는다. |

- 금지 필드: userId, runId, 원본 사다리 식별자, 원본 여정 식별자(journeyId), 닉네임, 좌표·경로 점, 연락처, 사진, 원본 러닝의 절대 날짜·시각. DTO·테이블에 필드 자체가 없다. FR-039의 동의·생성·갱신·보충·만료 관리 시각은 보존한다.
- 상태 전이: `없음 → ACTIVE`(생성) → 보충은 같은 행 update → `DELETED`(행 삭제: 철회·만료·탈퇴). 삭제 뒤 같은 run 이벤트가 와도 현재 동의·계정 상태와 보관 만료 표식으로 재생성을 막는다.
- 다음 러닝 연결: 같은 pseudonymKey 안에서 `sequenceIndex` 다음 기록. 삽입·삭제 때 앞 기록의 `nextRun`을 다시 계산한다. 다른 pseudonymKey(재동의 전후)와는 잇지 않는다.

## 9. 가명 대응표 — 서버 `training_link` schema

`PseudonymLink`: `id`, `userId`, `trainingConsentId`(unique), `pseudonymKey`(unique), `createdAt`, `revokedAt?`, `purgeDueAt?`. 철회 반영 때 `revokedAt`, `purgeDueAt = 반영 시각 + 24h`. 탈퇴는 `purgeDueAt = min(기존, 001 purgeAt)`.

`PseudonymRunLink`: `runId`(unique), `pseudonymLinkId`, `sourceRefKey`(unique), `runStartedAt`. 다음 기록 연결 계산에만 쓰인다.

`PseudonymJourneyLink`(1.6.0): `pseudonymLinkId`, `journeyId`, `journeyRefKey`(unique), `createdAt`. (`pseudonymLinkId`, `journeyId`) unique라 같은 가명 키 안에서 같은 여정은 같은 키를 쓰고, 재동의로 가명 키가 바뀌면 새 키를 만든다. 철회·탈퇴로 가명 링크가 지워질 때 `PseudonymRunLink`와 같이 지운다. 2년 만료로 기록만 지울 때는 `PseudonymRunLink`처럼 남겨, 같은 여정의 기록이 모두 만료된 뒤 늦게 수집된 run도 같은 키를 쓴다.

`TrainingJob`: `id`, `runId`, `reason: RUN_SECTION_APPLIED / CONSENT_WITHDRAWN / ACCOUNT_DELETION / RETENTION_EXPIRED`, `enqueuedAt`, `attempts`, `lastError?`. 처리 성공 시 삭제.

수집 판정(모두 참일 때 생성·보충):

1. run `start.trainingConsentId`가 있고 그 동의가 지금 `GRANTED`(001 ConsentView effective)
2. `run.startedAt ≥ consent.agreedAt`
3. 사용자 `status = ACTIVE`
4. 해당 PseudonymLink가 없거나 `revokedAt = null`

## 10. 의존 데이터(다른 spec 소유)

| 데이터 | 소유 | 011 사용 |
| --- | --- | --- |
| 주간 러닝 안내(완료 수·주간 빈도) | 004 | 이번 주 N/M, 012와 같은 값 |
| 기록 카드(PHOTO/AUTO) | 009 | 앨범 칸 종류·원본 보기 |
| 체감 강도 후속 수정 | 009(report 영역) | 상세에서 입력, 009 use case 호출 |
| AI 피드백 상태·문장 | 010 | 상세 표시, 재요청 없음 |
| 누적 XP·연속 기록·run별 적립 | 012 | 상단·상세 표시 |
| HC 체중 원본 | 013 | `WeightRecordRepository`로 저장 |
| 예상 기록 `MeasurementResult.estimatedTargetTimeMs` | 003(001 계약 1.1.0 필드) | 거리 고정 예상 점. 다시 계산하지 않음(research §8) |
| 고정 시간 안 거리 `FixedTimeDistanceMeasurement` | 009(001 계약 1.6.0 필드) | 늘리기 여정 성장 점·상세. 다시 계산하지 않음 |
| 완료 이벤트 `RunCompleted(runId, origin)` | 001 | 이정표 생성(`LOCAL_FINISH`·`WATCH_TRANSFER`), 복원 열람 표시(`SYNC_RESTORE`) |
| 서버 `RunAreaApplied`, `ConsentWithdrawn`, `AccountDeletionRequested` `ApplicationEvent` | 001 | 학습용 기록 작업 등록, 철회·삭제 기한 설정 |
| 체크인 통증·피로(`start.checkIn`) | 005 | 학습용 기록 `startConditions.checkIn` |
| GAP 구간 페이스(`tracking.gapSplits`, `gapSource`)·날씨(`tracking.weather`)·음성 기록(`voiceLogs`) | 006(GAP 최종값은 009) | 학습용 기록 `outcome.gapSplitPaces`·`environment.weather`·`signals.voice` |
| 피로·과강도 신호(`fatigueSignals`, `fatigueEvaluation`) | 008 | 학습용 기록 `signals.fatigue` |
