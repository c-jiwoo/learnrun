# Android 나의 기록 계약 1.0.0

001 [android-interfaces.md](../../001-foundation/contracts/android-interfaces.md)의 표현 규칙을 따른다. 읽기는 `Flow<T>`, 단발 명령은 `suspend`와 `DomainResult<T>`, 시각·id·난수는 주입한 `Clock`·`IdGenerator`·`Random`으로 만든다. 아래 port는 `core/domain/records`에 두고 구현은 `core/data/records`가 한다. 다른 feature는 이 port만 의존하고 `feature/records`를 가져오지 않는다. 타입은 [data-model.md](../data-model.md)를 따른다.

## 011이 제공하는 port

| 인터페이스 | 주요 signature | 사용 spec·책임 |
| --- | --- | --- |
| `WeightRecordRepository` | `observeAll(): Flow<List<WeightRecord>>`, `observeDaily(range: LocalDateRange): Flow<List<DailyWeight>>`, `observeLatest(): Flow<WeightRecord?>`, `addManual(input: ManualWeightInput, entryPoint: WeightEntryPoint): DomainResult<WeightRecord>`, `upsertFromHealthConnect(items: List<HealthConnectWeight>): DomainResult<HcImportResult>` | 002(온보딩·목표 변경 입력), 011(직접 입력), 013(HC 읽기). 아래 "체중 기록 쓰기 규칙". |
| `DistanceMilestoneRepository` | `observeForRun(runId: Id): Flow<List<MilestoneForRun>>`, `markCelebrated(runId: Id, targetKey: String): DomainResult<Unit>`, `observeCumulative(): Flow<CumulativeDistanceCard>`, `phrasesFor(totalMeters: Double, previousFirstKey: String?): List<ComparisonPhrase>` | 009(결과 화면 축하, 카드 비교 문구). 아래 "이정표·비교 문구 규칙". |
| `ResultSeenRepository` | `markSeen(runId: Id, origin: ViewOrigin)`, `observeNewResultIds(): Flow<Set<Id>>` | 009 결과 화면 진입, 011 상세 진입. 001 복원 처리. |
| `RecordsReadRepository` | `pagedList(): Flow<PagingData<RecordListItem>>`, `observeDetail(runId): Flow<RecordDetail?>`, `observeWeeklySummary(): Flow<WeeklySummary>`, `observeGrowth(axis: Axis?, targetDistanceMeters: Double?): Flow<GrowthView>`, `observeAlbumMonths(): Flow<List<YearMonth>>`, `observeAlbumPage(month: YearMonth, page: Int): Flow<AlbumPage>`, `observeWeightTrend(): Flow<WeightTrend>` | 011 화면 전용. 다른 feature는 쓰지 않는다. |
| `MilestoneDetector` (pure) | `detect(before: Double, after: Double, catalog: ComparisonTargetCatalog, existing: Set<String>): List<String>` | 011 data가 run finish 뒤 호출. 009 테스트도 같은 함수로 기대값을 만든다. |
| `ComparisonPhraseFormatter` (pure) | `format(totalMeters: Double, target: ComparisonTarget): ComparisonPhrase` | 009 기록 카드 문구와 011 상단 카드가 같은 결과를 낸다. |

### 체중 기록 쓰기 규칙

- `ManualWeightInput = {measuredAt: Instant, zoneId: ZoneId, weightKg: Double}`. 30~200kg·0.1kg 단위가 아니면 `Validation`을 돌려주고 저장하지 않는다.
- `HealthConnectWeight = {externalRecordId: String, measuredAt: Instant, zoneOffset: ZoneOffset?, weightKg: Double}`. 30~200kg 밖은 건너뛰고 `HcImportResult.skippedOutOfRange`로 센다. 같은 `externalRecordId`는 `skippedDuplicate`로 센다(013 FR-029·FR-030).
- 저장 트랜잭션 안에서 Room insert + outbox 추가 + `CurrentWeightPolicy` 결과가 바뀌면 `ProfileRepository.patch(currentWeightKg)`까지 한 번에 처리한다. 호출하는 쪽(002·013)은 프로필 현재 체중을 따로 patch하지 않는다.
- 002가 온보딩 중 계정·프로필이 아직 없으면 프로필 저장과 같은 트랜잭션에서 `addManual(..., ONBOARDING)`을 부른다.
- 이미 시작한 run의 체중·칼로리에는 영향이 없다.

### 이정표·비교 문구 규칙

- `MilestoneForRun = {targetKey, targetName, distanceMeters, celebratedAt: Instant?}`. 009는 `celebratedAt == null`인 항목만 축하하고, 화면에 보여 준 직후 `markCelebrated`를 부른다. 여러 개면 무엇을 보여 줄지는 009가 정하되 보여 주지 않은 항목도 `markCelebrated`해서 다시 뜨지 않게 한다.
- 이정표 행은 `RunRepository.finish`가 이 기기에서 run을 처음 완료 저장한 뒤 만들어진다. 서버 복원·cursor로 받은 run에는 생기지 않는다. 따라서 009가 결과 화면을 열 때 `observeForRun`이 빈 목록이면 축하하지 않는다.
- `phrasesFor`는 최대 2개를 돌려준다. `previousFirstKey`를 넘기면 후보가 2개 이상일 때 그 대상을 첫 자리에 두지 않는다. 누적 0이면 빈 목록이며 화면이 "첫 달리기를 하면 비교가 시작돼요"를 쓴다.
- 009 기록 카드의 "비교 문구 넣기"는 카드 만들 때의 `observeCumulative()` 값으로 문구를 고정해 카드에 저장한다. 카드 재열람 때 다시 고르지 않는 것은 009 소유다.

### "새 결과" 규칙

- 009 결과 화면이 열리면 `markSeen(runId, RESULT_SCREEN)`, 011 상세가 열리면 `markSeen(runId, RECORD_DETAIL)`. 이미 있으면 무시한다.
- 001 전체 복원(cursor 없는 `GET /me/runs`) 결과를 Room에 반영하는 트랜잭션에서 `RESTORE`로 함께 넣는다. 이 호출은 001 `RunSyncAdapter`가 한다.

## 011이 의존하는 port

아래 이름은 011이 필요한 동작을 적은 것이다. 실제 이름·signature는 담당 spec plan을 따르며, 동작이 다르면 담당 spec과 011을 같이 고친다.

| 필요한 동작 | 제공 spec | 011 사용 |
| --- | --- | --- |
| 주별 완료 수와 그 주의 주간 빈도 N 관찰 (`observeWeeklyGuide(week: LocalDate)`) | 004 | 이번 주 N/M. 012와 같은 값. 011이 다시 세지 않는다. |
| run별 기록 카드 종류·원본 열기 (`observeCards(runIds): Flow<Map<Id, CardKind>>`) | 009 | 앨범 칸 종류, 카드 원본 화면 이동. |
| 지표 그래프 화면 destination (`ReportGraphDestination(runId)`) | 009 | 상세 "그래프 보기". |
| 체감 강도 후속 수정 (`updatePerceivedExertion(runId, value)`) | 009 | 상세 입력. report 영역 보충만 하고 판정·승급·사다리 선택을 바꾸지 않는다. 측정이면 003 흐름 이어 가기 신호를 돌려준다. |
| 측정 결과의 미완료 사다리 선택 이어 가기 destination | 003 | 상세·빈 화면 안내. |
| 기록 줄이기 예상 기록 계산 (`RecordEstimator.estimate`) | 003 | 예상 점 표시(research §8). |
| run별 피드백 상태·문장 (`FeedbackRepository.observe(runId)`) | 010 | 상세 표시. `request`는 부르지 않는다. |
| 누적 XP·현재/최고 연속 기록, run별 적립 내역 | 012 | 상단 카드·상세. 조회만 한다. |
| HC 체중 읽기 트리거 | 013 | 013이 앱 진입 때 읽고 `upsertFromHealthConnect`를 부른다. |
| 001 run·측정·사다리 이력·동의 | 001 | `RunRepository`, `StageRepository`, `ProfileRepository`, `ConsentRepository`를 그대로 읽는다. |

## 화면 진입점

`RecordsDestinations`는 `records/list`, `records/detail/{runId}`, `records/growth`, `records/album/{yyyy-MM}`, `records/weight`를 노출한다. 001 하단 탭 records가 `records/list`를 연다. 009 결과 화면은 `records/detail/{runId}`로 들어오지 않고, 011 상세가 009 결과·그래프로 나간다(009 FR-037의 돌아가기 규칙).

## 테스트 fixture

`core/fixtures/records`의 `RecordsScenarios`는 001 `SampleRunGenerator` bundle에 체중·이정표·카드·주간 안내 fake를 더한다. 같은 seed·clock은 같은 결과를 만든다. 시나리오 목록은 [quickstart.md](../quickstart.md)에 있다.
