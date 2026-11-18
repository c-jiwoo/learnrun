# Android 나의 기록 계약 1.0.0

001 [android-interfaces.md](../../001-foundation/contracts/android-interfaces.md)의 표현 규칙을 따른다. 읽기는 `Flow<T>`, 단발 명령은 `suspend`와 `DomainResult<T>`, 시각·id·난수는 주입한 `Clock`·`IdGenerator`·`Random`으로 만든다. 아래 port는 `core/domain/records`에 두고 구현은 `core/data/records`가 한다. 다른 feature는 이 port만 의존하고 `feature/records`를 가져오지 않는다. 타입은 [data-model.md](../data-model.md)를 따른다.

## 011이 제공하는 port

| 인터페이스 | 주요 signature | 사용 spec·책임 |
| --- | --- | --- |
| `WeightRecordRepository` | `observeAll(): Flow<List<WeightRecord>>`, `observeDaily(range: LocalDateRange): Flow<List<DailyWeight>>`, `observeLatest(): Flow<WeightRecord?>`, `addManual(input: ManualWeightInput, entryPoint: WeightEntryPoint): DomainResult<WeightRecord>`, `upsertFromHealthConnect(items: List<HealthConnectWeight>): DomainResult<HcImportResult>` | 002(온보딩·목표 변경 입력), 011(직접 입력), 013(HC 읽기). 체중 쓰기의 유일한 원본. 011 Foundational에서 구현. 아래 "체중 기록 쓰기 규칙". |
| `DistanceMilestoneRepository` | `observeForRun(runId: Id): Flow<List<MilestoneForRun>>`, `markCelebrated(runId: Id, targetKey: String): DomainResult<Unit>`, `observeCumulative(): Flow<CumulativeDistanceCard>`, `phrasesFor(totalMeters: Double, previousFirstKey: String?): List<ComparisonPhrase>` | 009(결과 화면 축하, 카드 비교 문구). 아래 "이정표·비교 문구 규칙". |
| `ResultSeenRepository` | `markSeen(runId: Id, origin: ViewOrigin)`, `observeNewResultIds(): Flow<Set<Id>>` | 009 결과 화면 진입, 011 상세 진입. 001 복원 처리. |
| `RecordsReadRepository` | `pagedList(): Flow<PagingData<RecordListItem>>`, `observeDetail(runId): Flow<RecordDetail?>`, `observeWeeklySummary(): Flow<WeeklySummary>`, `observeGrowth(axis: Axis?, targetDistanceMeters: Double?, fixedDurationMs: Long? = null): Flow<GrowthView>`(1.6.0 `fixedDurationMs`는 시간 고정 늘리기 계열 선택), `observeAlbumMonths(): Flow<List<YearMonth>>`, `observeAlbumPage(month: YearMonth, page: Int): Flow<AlbumPage>`, `observeWeightTrend(): Flow<WeightTrend>` | 011 화면 전용. 다른 feature는 쓰지 않는다. |
| `MilestoneDetector` (pure) | `detect(before: Double, after: Double, catalog: ComparisonTargetCatalog, existing: Set<String>): List<String>` | 011 data가 `RunCompleted`(`LOCAL_FINISH`·`WATCH_TRANSFER`)를 받은 뒤 호출. 009 테스트도 같은 함수로 기대값을 만든다. |
| `ComparisonPhraseFormatter` (pure) | `format(totalMeters: Double, target: ComparisonTarget): ComparisonPhrase` | 009 기록 카드 문구와 011 상단 카드가 같은 결과를 낸다. |
| ~~`WeightPaceNoticeRepository`~~ | ~~`prepareNotice(): DomainResult<WeightPaceNoticeCandidate?>`, `markShown(candidate): DomainResult<Unit>`~~ | (2026-11-16 삭제, S15P31E104-622: 주간 감량 속도 안내를 없앴다.) 011 체중 안내. 준비는 이력을 쓰지 않으며 실제 표시 뒤 계정·주에 한 번 기록한다. |

`observeWeightTrend()`는 체중 기록과 비교 결과만 돌려준다. 체중 추이 영역의 기본 접힘과 사용자의 펼침은 011 화면 상태에서 관리하며 러닝 스테이지 축으로 결정하지 않는다. 주간 칼로리는 체중 입력 여부와 관계없이 저장된 추정값을 표시한다.

(2026-11-16 삭제, 위 `WeightPaceNoticeRepository`와 함께 없앴다.) `WeightPaceNoticeCandidate`는 준비 당시 사용자·주 시작일·비교 결과를 담는다. 화면이 RESUMED 상태에서 안내를 실제로 배치한 첫 프레임 뒤 `markShown`을 호출한다. 표시 전에 이탈하거나 앱이 종료되면 이력을 쓰지 않아 재진입 시 다시 준비할 수 있다. 저장소는 현재 계정과 주를 다시 확인하고 기존 `weight_pace_notices`에 멱등 기록한다. 비교 기준과 Room 스키마는 바꾸지 않는다.

체중 동기화의 전체 재수신은 계정별 `sync_cursors`의 로컬 `weights_rescan` 표시로 진행을 보존한다. 첫 승인 때 표시 생성과 `weights` 커서 초기화를 한 트랜잭션으로 처리하고, 표시가 남아 있으면 페이지 한도·네트워크 중단·프로세스 재시작 뒤에도 저장한 커서에서 이어 받는다. 표시 행은 서버로 보내지 않으며 마지막 페이지 반영·커서 갱신과 같은 트랜잭션에서 지운다. canonical 원본 반영과 해당 outbox 삭제도 같은 트랜잭션으로 유지한다. 기존 표를 사용하며 Room 스키마와 서버 API는 바꾸지 않는다.

### 체중 기록 쓰기 규칙

- `ManualWeightInput = {measuredAt: Instant, zoneId: ZoneId, weightKg: Double}`. 30~200kg·0.1kg 단위가 아니거나 측정 시각이 현재+300초를 초과하면 `Validation`을 돌려주고 저장하지 않는다.
- `addManual`의 `entryPoint`는 `ONBOARDING`(002 온보딩), `GOAL_CHANGE`(002 목표 변경), `RECORDS`(011 체중 화면) 중 하나다. `HEALTH_CONNECT`를 넘기면 `Validation`이다. HC 값의 entryPoint는 `upsertFromHealthConnect`가 넣는다.
- `HealthConnectWeight = {externalRecordId: String, measuredAt: Instant, zoneOffset: ZoneOffset?, weightKg: Double}`. 30~200kg 밖이거나 측정 시각이 현재+300초를 초과하면 건너뛰고 `HcImportResult.skippedOutOfRange`로 센다. 같은 `externalRecordId`는 `skippedDuplicate`로 센다(013 FR-029·FR-030).
- 구현(`core/data`)이 Room 트랜잭션 하나에서 체중 기록 insert + outbox 추가 + `CurrentWeightPolicy` 결과가 바뀔 때 프로필 `currentWeightKg` 갱신과 profile patch outbox까지 한 번에 쓴다. 중간에 실패하면 모두 롤백한다. 호출하는 쪽(002·013)은 이 port만 부르고 프로필 현재 체중을 따로 patch하거나 별도의 체중 저장 트랜잭션을 추가하지 않는다. 002의 목표·진행 상태 저장 트랜잭션 안에서 부를 때는 같은 Room 트랜잭션에 참여한다(002 Android 계약). feature 모듈은 트랜잭션을 열지 않는다.
- 002의 후속 체중 목표 기능이 제공되면 온보딩은 프로필을 만든 뒤 체중 단계에서 `addManual(..., ONBOARDING)`을, 목표 변경은 `addManual(..., GOAL_CHANGE)`를 부른다. 현재 P1 러닝 목표 온보딩에는 체중 입력이 필수 아니다.
- 이미 시작한 run의 체중·칼로리에는 영향이 없다.

### 이정표·비교 문구 규칙

- `MilestoneForRun = {targetKey, targetName, distanceMeters, celebratedAt: Instant?}`. 009는 `celebratedAt == null`인 항목만 축하하고, 화면에 보여 준 직후 `markCelebrated`를 부른다. 여러 개면 무엇을 보여 줄지는 009가 정하되 보여 주지 않은 항목도 `markCelebrated`해서 다시 뜨지 않게 한다.
- 이정표 행은 011이 001 계약 1.1.0 `RunRepository`의 `RunCompleted(runId, origin)` Flow를 구독해, origin이 `LOCAL_FINISH`·`WATCH_TRANSFER`일 때만 만든다. `SYNC_RESTORE`(전체 복원)·cursor로 받은 run에는 생기지 않는다. 따라서 009가 결과 화면을 열 때 `observeForRun`이 빈 목록이면 축하하지 않는다.
- `phrasesFor`는 최대 2개를 돌려준다. `previousFirstKey`를 넘기면 후보가 2개 이상일 때 그 대상을 첫 자리에 두지 않는다. 누적 0이면 빈 목록이며 화면이 "첫 러닝을 하면 비교가 시작돼요"를 쓴다.
- 009 기록 카드의 "비교 문구 넣기"는 카드 만들 때의 `observeCumulative()` 값으로 문구를 고정해 카드에 저장한다. 카드 재열람 때 다시 고르지 않는 것은 009 소유다.
- 009의 축하·카드는 별도 임시 저장소 대신 `core/domain/records`의 공유 port·타입을 사용한다. 카드 문장은 formatter의 `displayValue` 그대로 전달한다. 결과 화면이 열린 동안 늦게 생성된 이정표도 관찰하며, 한 번 표시한 배너와 축하 시각의 멱등성은 유지한다.

### "새 결과" 규칙

- 009 결과 화면이 열리면 app 내비게이션의 실제 결과 화면 wrapper가 `markSeen(runId, RESULT_SCREEN)`을 부르고, 011 상세가 열리면 `markSeen(runId, RECORD_DETAIL)`을 부른다. 이미 있으면 무시한다. 결과 placeholder·로그아웃·잘못된 runId는 열람으로 기록하지 않는다.
- 001 전체 복원(cursor 없는 `GET /me/runs`)으로 들어온 run은 001이 `RunCompleted(origin = SYNC_RESTORE)`를 내고, 011 `RunCompletedSubscriber`가 이를 받아 `markSeen(runId, RESTORE)`를 부른다. 001은 011 port를 직접 부르지 않는다.

## 011이 의존하는 port

아래 이름은 011이 필요한 동작을 적은 것이다. 실제 이름·signature는 담당 spec plan을 따르며, 동작이 다르면 담당 spec과 011을 같이 고친다.

| 필요한 동작 | 제공 spec | 011 사용 |
| --- | --- | --- |
| 주별 완료 수와 그 주의 주간 빈도 N 관찰 (`observeWeeklyGuide(week: LocalDate)`) | 004 | 이번 주 N/M. 012와 같은 값. 011이 다시 세지 않는다. |
| run별 기록 카드 종류·원본 열기 (`observeCards(runIds): Flow<Map<Id, CardKind>>`) | 009 | 앨범 칸 종류, 카드 원본 화면 이동. |
| ~~지표 그래프 화면 destination (`ReportRoutes.metrics(runId)`)~~ | 009 | (2026-11-16 폐기: 상세는 009 상세 모드이고 별도 지표 그래프 진입이 없다, spec FR-003·의존 표) ~~상세 "그래프 보기". app `LearnRunNavHost`가 009 `reportGraph`의 지표 화면을 열고 뒤로 가면 같은 상세로 돌아온다.~~ |
| 체감 강도 후속 수정 (`updatePerceivedExertion(runId, value)`) | 009 | 상세 입력. report 영역 보충만 하고 판정·승급·사다리 선택을 바꾸지 않는다. 측정이면 003 흐름 이어 가기 신호를 돌려준다. |
| 측정 결과의 미완료 사다리 선택 이어 가기 destination | 003 | 기록 상세의 "측정 결과에서 이어 하기". 기록 탭의 빈 화면에서는 안내하지 않는다(DEC-011-11). |
| 기록 줄이기 예상 기록 (`MeasurementResult.estimatedTargetTimeMs`, 001 계약 1.1.0) | 003이 측정 때 저장 | 예상 점 표시. 011은 다시 계산하지 않는다(research §8). |
| run별 피드백 상태·문장 (`FeedbackRepository.observe(runId)`) | 010 | 상세 표시. `request`는 부르지 않는다. |
| 누적 XP·현재/최고 연속 기록, run별 적립 내역 | 012 | 상단은 app `RecordsRewardSource` 연결로 읽는다. 상세는 app에서 `XpRepository.observeRunAward(runId)`를 011 `RecordXpReader`에 연결해 저장된 사유·금액을 읽는다. 적립 없음은 null, 보충은 Flow 갱신으로 전달하며 계산·지급하지 않는다. |
| HC 체중 읽기 트리거 | 013 | 013이 앱 진입 때 읽고 `upsertFromHealthConnect`를 부른다. |
| 001 run·측정·사다리 이력·동의 | 001 | `RunRepository`, `StageRepository`, `ProfileRepository`, `ConsentRepository`를 그대로 읽는다. |
| 완료 이벤트 `RunCompleted(runId, origin = LOCAL_FINISH / SYNC_RESTORE / WATCH_TRANSFER)` Flow | 001(계약 1.1.0) | 이정표 생성과 복원 열람 표시. |
| 서버 `RunAreaApplied`, `ConsentWithdrawn`, `AccountDeletionRequested` Spring `ApplicationEvent`(커밋 뒤 처리) | 001(계약 1.1.0) | 서버 학습용 기록 작업 등록과 철회·삭제 기한 설정. |
| 학습용 기록 출처(FR-029) | 005·006·008·009 | 서버에 저장된 run 영역을 읽기만 한다: 005 체크인(`start.checkIn`), 006 GAP(`tracking.gapSplits`)·날씨(`tracking.weather`)·음성 기록(`voiceLogs`), 008 피로(`fatigueSignals`, `fatigueEvaluation`), 009 추천 응답. |

### 성장 조회의 현행 저장 계약과 과거 형식

`observeGrowth`의 실제 저장소 경로는 001 `MeasurementResult`와 Room의 필수 `configuration`·`sustainedMs`를 읽는다. 2026-10-27 사용자 승인으로 이 현행 계약의 구현·검증을 T046 완료 범위로 분리했다. 해당 필드가 없는 과거 측정의 실제 저장소 호환은 후속 범위로 보류한 미구현·미검증 사항이다. 001 필드를 nullable로 바꾸거나 임의 값으로 채우지 않는다. FR-012의 결측 표시와 `GrowthSeriesBuilder`의 `MISSING_INFO` 처리는 유지하되, 순수 계산 테스트를 과거 DB 형식의 연동 증거로 보지 않는다.

## 011이 제공하는 그래프 기본형

`core/designsystem/chart`의 `LineChart`·`BarChart`는 011이 만들고 소유한다. 계열 key별 선 끊기, 선 없는 점 계열, 점별 marker, null 점 생략, 막대 0 값, 접근성 설명을 지원한다. 009는 이를 재사용·확장해 `SyncedMetricCharts`를 만들고, 기본형 API를 바꿀 때는 011과 함께 고친다.

## 화면 진입점

`RecordsDestinations`는 `records/list`, `records/detail/{runId}`, `records/growth`, `records/album/{yyyy-MM}`, `records/weight`를 노출한다. 001 하단 탭 records가 `records/list`를 연다. 009 결과 화면은 `records/detail/{runId}`로 들어오지 않고, 011 상세가 009 결과·그래프로 나간다(009 FR-037의 돌아가기 규칙).

## 테스트 fixture

`core/fixtures/records`의 `RecordsScenarios`는 001 `SampleRunGenerator` bundle에 체중·이정표·카드·주간 안내 fake를 더한다. 같은 seed·clock은 같은 결과를 만든다. 시나리오 목록은 [quickstart.md](../quickstart.md)에 있다.
