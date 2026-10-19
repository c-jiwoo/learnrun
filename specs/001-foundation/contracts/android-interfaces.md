# Android 공통 모듈 계약 1.1.0

1.1.0(2026-10-19): `StageRepository.selectLadder` 구현 위치, `RunRepository` 완료 이벤트·종료 뒤 tracking 보충(`supplementTracking`), 진행 중 run의 tracking 전송 보류, `PhraseRegistry`·검사기 위치, 서버 `FeedbackProvider` 시그니처(010 정의), 서버 도메인 이벤트를 더했다. 데이터 필드 추가는 [data-model.md](../data-model.md) 1.1.0을 따른다.

## 의존 방향과 표현

`feature/* → core/domain ← core/data`, `app/wear → feature + data`로 의존한다. domain은 순수 Kotlin이며 Android·Room·Retrofit 타입을 노출하지 않는다. 읽기는 `Flow<T>`, 단발 명령은 `suspend`와 `DomainResult<T>`로 표현한다. 오류는 `Unauthenticated`, `Offline`, `Validation`, `Conflict`, `ConsentRequired`, `Unavailable`로 구분한다. 취소는 coroutine 취소로 전파한다.

아래 signature는 구현 코드가 아닌 공개 port 계약이다. 데이터 타입·nullable·검증은 [data-model.md](../data-model.md), 서버 wire 형식은 [openapi.yaml](openapi.yaml)을 따른다. 모든 id·시각은 주입한 IdGenerator·Clock으로 생성하고 test에서 고정한다. 화면은 Room을 관찰하며 서버 응답을 바로 표시하지 않는다.

## Repository와 규칙 port

| 인터페이스 | 주요 signature | 책임·사용 spec |
| --- | --- | --- |
| `AuthRepository` | `observeSession(): Flow<Session?>`, `signIn(GoogleCredential, SignupInput?): DomainResult<Session>`, `logout(UnsyncedPolicy)`, `requestDeletion(): DeletionChallenge`, `confirmDeletion(token)` | 001. Google 획득은 플랫폼 adapter, 검증은 서버. 로그아웃 정책은 UPLOAD_FIRST/KEEP_LOCAL. 삭제 확인은 UI 두 단계. |
| `ProfileRepository` | `observe(): Flow<UserProfile>`, `patch(ProfilePatch)`, `reserveChange(GoalChangeInput)`, `cancelChange(id)` | 002·003·004·011·012·013. 즉시 적용 필드와 월요일 적용 예약을 분리한다. |
| `StageRepository` | `observe(): Flow<StageState?>`, `observeReservations()`, `saveAssessment(MeasurementResult)`, `selectLadder(reservationId, LadderChoice): DomainResult<StageState?>`, `prepareStart(StartRequest): RunStartSnapshot`, `finalizeJudgement(runId, result)` | 003·004·005·009. 첫 유효 측정 전 null. prepareStart는 예약 적용·이력 생성·snapshot 저장을 한 로컬 트랜잭션으로 처리한다. `selectLadder`는 001 `StageRepositoryImpl`이 구현한다(1.1.0). 첫 측정 선택이면 예약 `APPLIED`, 첫 `StageState` 생성, outbox 추가를 한 Room 트랜잭션으로 하고 생성한 상태를 돌려준다. 재측정 선택은 `RESERVED`(KEEP은 `KEPT`)로만 바꾸고 null을 돌려준다. 사다리·도전 목표 계산은 `StageRuleEngine.createInitialLadder`에 맡긴다. |
| `RunRepository` | `observe(id): Flow<RunRecord?>`, `observePage(RunQuery)`, `start(StartRequest): RunId`(바깥 Room 트랜잭션 안에서 호출할 수 있다. 006 `RunStartWriter`가 `RunPolicy.initialRecord` 보충값과 한 트랜잭션으로 저장한다), `appendTracking(id, TrackingPatch)`, `finish(id, TrackingResult, origin: CompletionOrigin = LOCAL_FINISH)`, `supplementReport(id, ReportResult)`, `supplementTracking(id, TrackingSupplement): DomainResult<Unit>`, `completedEvents: Flow<RunCompleted>` | 006·013은 tracking, 009는 report, 011은 완료 이벤트. (1.1.0) `supplementTracking`은 `endedAt`이 있는 run에만 쓰는 종료 뒤 tracking 보충이며 `TrackingSupplement`는 `Gap(gapSplits, gapSource)`(009 DEM 확정, `gapSource`는 `Report.gapSource`에 저장)과 `Fatigue(fatigueSignals, fatigueEvaluation)`(008 종료 계산) 두 묶음뿐이다. 묶음별로 한 번만 받고 두 번째는 `Validation(SUPPLEMENT_ALREADY_APPLIED)`이다. 종료 뒤에는 `appendTracking`으로 tracking을 바꾸지 않는다. start 시 UUID와 조건을 저장하고 동일 transaction에서 outbox를 만든다. 이미 시작한 runId를 watch가 전달하면 새 id를 만들지 않는다. (1.1.0) 완료 저장 커밋 뒤 `RunCompleted(runId, origin)`을 한 번 낸다. `origin`은 `LOCAL_FINISH`·`WATCH_TRANSFER`(013이 `finish`에 넘김)·`SYNC_RESTORE`(전체 복원·변경분 수신으로 완료된 run을 처음 저장할 때 001 sync가 냄). 앱 프로세스 안의 hot Flow라 구독 전 이벤트는 다시 받지 못하므로 소비자는 시작할 때 Room을 한 번 훑고 runId로 중복을 거른다. |
| `ConsentRepository` | `observeEffective(): Flow<ConsentState>`, `record(kind, textVersion)`, `withdraw(consentId)`, `snapshotAtStart(): ConsentSnapshot` | 001·010·011. offline 철회는 즉시 차단하고 동기화 대기를 표시한다. 이전 run에 새 동의를 소급 적용하지 않는다. |
| `SyncCoordinator` | `requestSync(reason)`, `observeStatus(): Flow<SyncStatus>` | 001·모든 데이터 생산자. 동의→profile/기반 상태→run 순으로 보낸다. 자동 재시도·계정 격리·영역 revision 병합을 맡는다. (1.1.0) `endedAt == null`인 run의 tracking mutation은 보류하고 start mutation만 보낸다. |
| `StageRuleEngine` | `prepare(state, reservations, clock): StartDecision`, `applyJudgement(state, run): StageDecision`, `createInitialLadder(reservation, choice, clock): InitialLadder` | 004. pure function. 승급 효과는 runId 기준 한 번만 저장한다. `createInitialLadder`는 `selectLadder`가 부르며 사다리 id·첫 단계 목표·도전 목표(최고 단계면 null)·목표 페이스와 적용 주 첫 guide(004 `WeeklyRunGuide`)를 돌려준다. `selectLadder`는 이 값을 한 트랜잭션에 저장한다. 004 구현 전에는 `core/fixtures`의 fake rule을 쓴다. |
| `JudgementEngine` | `evaluate(start, tracking, ruleVersion): ReportResult` | 007·009. 일반 달리기 통과는 범위 안 비율만 사용. 인터벌 비율과 섞지 않는다. |
| `CalorieEstimator` | `estimate(startWeight, movingMs, pace, metVersion): CalorieEstimate?` | 009·011. 시작 체중과 저장 결과를 공유한다. |
| `FeedbackRepository` | `observe(runId)`, `request(runId)` | 010. 앱은 runId만 서버에 전달한다. GMS credential·prompt 조립은 앱에 없다. 실제 endpoint는 010이 추가한다. |
| `CoachPhraseRuleChecker`, `PhraseRegistry` | 아래 CoachPhraseRuleChecker 절 | 001 Foundational이 `core/domain/coach`에 만든다. 006·008·010·012가 문구를 등록한다. |

서버 `FeedbackProvider` port는 010 정의를 그대로 쓴다: `suspend fun generate(request: ProviderRequest): ProviderOutcome`([010 feedback-provider.md](../../010-ai-feedback/contracts/feedback-provider.md)). 001은 `server/.../feedback/port/FeedbackProvider.kt`에 port와 요청·결과 타입 선언만 두고, GMS·fake 구현, `FeedbackInput`, 동의 gate(`ConsentGate`), 설정 키(`feedback.provider`)는 010이 만든다. 전송 허용 판단의 원본은 001 `ConsentPolicyService`(시작 snapshot 동의 참조 + 서버 이력)다.

## 서버 도메인 이벤트 (1.1.0)

서버는 아래 이벤트를 Spring `ApplicationEvent`로 발행한다. 커밋 뒤에만 처리되도록 소비자는 `@TransactionalEventListener(phase = AFTER_COMMIT)`를 쓴다. 같은 mutationId 재전송(DUPLICATE)은 다시 발행하지 않는다.

| 이벤트 | 필드 | 발행 시점 | 소비 spec |
| --- | --- | --- | --- |
| `RunAreaApplied` | `userId`, `runId`, `section(start/tracking/report/judgement)`, `revision` | `POST /me/runs:sync` 항목 커밋 | 004·010·011·012 |
| `ConsentWithdrawn` | `userId`, `consentId`, `kind`, `withdrawnAt` | 동의 철회 커밋(재동의 거절로 철회 처리된 경우 포함) | 010·011 |
| `AccountDeletionRequested` | `userId`, `requestedAt` | `DELETE /me` 커밋 | 010·011·012 |

## PermissionStateProvider

`observe(): Flow<PermissionState>`, `refresh(): PermissionState`, `requestNext(): PermissionAction`, `openSettings(): PermissionAction`을 제공한다. Activity 실행은 UI adapter가 하고 domain은 `RequestForegroundLocation`, `ExplainBackgroundLocation`, `OpenAppSettings`, `RequestActivity`, `RequestNotification`, `ShowBatteryGuide` action만 내보낸다.

권한 설명 → 위치(사용 중) → 백그라운드 위치 안내/OS 설정 → 동작·피트니스 → 알림 → 배터리 순서다. OS 버전별 request 방식과 비적용 권한은 adapter가 처리한다. `canRequest=false`면 다시 OS dialog를 띄우지 않는다. 설정 복귀·앱 복귀·달리기 시작 때 refresh한다. 동작 권한 거절은 cadence 미수집을 한 번 알리고 달리기를 허용한다. 위치 NONE이면 시작만 막는다. 실행 중 위치 회수는 Flow 이벤트로 006에 전달하고 006은 중지·종료 사유를 저장한다. 배터리 안내는 skip 가능하며 설정의 `기록이 끊겨요`에서 재진입한다.

Health Connect·watch 연결 권한은 013 adapter가 확장 제공한다. 001의 위치·동작·알림 상태를 이들 권한과 섞지 않는다.

## 샘플 기록 생성기

`SampleRunGenerator.generate(scenario: SampleScenario, seed: Long, clock: Clock, owner: UserId): SampleBundle`을 `core/fixtures`에 둔다. bundle은 profile·stage·측정·예약·run·동의 이력을 포함하며 `seedInto(repositories)`로 저장한다. 같은 seed·clock·owner는 같은 id·수치·시각을 만든다. 시나리오 간 별도 id를 사용한다.

| 시나리오 | 검증 대상 |
| --- | --- |
| `FIRST_VALID`, `INVALID_ASSESSMENT` | 002·003 첫 stage 생성/미생성, 측정 체감 null |
| `MAINTENANCE`, `CHALLENGE_PASS`, `CHALLENGE_FAIL` | 004·005·009·012 동일 지표·인정·승급 한 번 |
| `INTERVAL`, `FATIGUE`, `HIGH_HEART_RATE` | 007·008·009·010 구간·신호·안전 문구 |
| `WATCH_ONLY`, `NO_CADENCE`, `PERMISSION_REVOKED` | 006·013 id 유지·결측·중단 사유 |
| `NO_WEIGHT`, `TARGET_DISTANCE_REACHED`, `TARGET_DISTANCE_INCOMPLETE` | 009·011 기본 체중 출처·실측/예상 구분 |
| `WEEK_BOUNDARY`, `TIMEZONE_CHANGED`, `LADDER_REPLACED` | 004·011·012 시작 당시 주·사다리·확정 결과 보존 |
| `OFFLINE_PENDING`, `DUPLICATE_MUTATION`, `SAME_TIME_DIFFERENT_IDS` | 001·011 멱등·충돌·유실 0 |
| `CONSENT_WITHDRAWN`, `CONSENT_VERSION_CHANGED`, `RECONSENTED` | 010·011 전송 차단과 과거 기록 비소급 |

002~014는 feature별 추가 fixture를 조합할 수 있지만 RunRecord 자체를 재정의하지 않는다. 014는 MVP2 fixture 소비자로만 남긴다. debug/test 빌드에만 포함하며 서버 sample endpoint는 만들지 않는다.

## CoachPhraseRuleChecker

`check(text, channel, rules): List<RuleViolation>`, `checkSpeech(text, synthesizedDurationMs, rules)`를 공통 계약으로 둔다. 위치는 `android/core/domain/src/main/kotlin/com/learnrun/core/domain/coach/`이고 001 Foundational에서 만든다. 각 spec은 `PhraseRegistry.register(phraseKey, text, channel)`로 문구를 등록하고 `checkCoachPhrases` Gradle task가 등록된 문구 전부를 검사한다. 단일 원본은 `shared/coach/coach-rules.json`이며 빌드 때 phone/watch/server에 같은 hash·version으로 배포한다. domain에는 parser와 검사 규칙만 있고 UI 의존성은 없다.

006·008·010·012의 모든 문구를 검사한다. 이름 불일치, 해요체 불일치, 한 발화 여러 문장, 금지 표현, 음성 3초 초과는 실패다. 20자 초과는 실측 필요 경고다. 고심박·통증에서 원인을 단정하지 않고 `멈추고 쉬어요`를 기본 안전 문구로 쓴다. AI 결과가 실패하면 그대로 노출하지 않고 010의 fallback을 사용한다. 자동 검사 통과 후에도 의료 판단 여부를 표본 검토한다.

## Fake와 실제 서버의 경계

Hilt `fakeDebug`는 Room repository + FakeFoundationApi를, `serverDebug`는 같은 Room repository + Retrofit adapter를 주입한다. pure unit test에는 InMemory repository를 사용할 수 있다. fake도 revision 충돌·401·429·timeout·부분 성공·동의 버전 변경을 재현하고 OpenAPI 예제와 같은 DTO를 쓴다.

| 서버 없이 완료할 수 있는 작업 | 실제 서버가 필요한 검증 |
| --- | --- |
| 화면·내비게이션·설정 그룹, 권한 adapter, local 저장·outbox 재시작 복구 | Google 서명·audience·nonce, 나이·가입 트랜잭션 |
| stage·판정·칼로리·예약, 샘플 리포트·기록·XP | 다중 기기 병합·cursor 복원·삭제 차단·30일 purge |
| fake AI·알림·동의 분기, 코치 checker | 동의 이력의 최종 집행·LLM payload 제한·GMS·FCM |
| watch Data Layer id 유지와 Health Connect adapter | 서버 ack까지 포함한 watch→phone→server 종단 검증 |

홈은 stage이고 최초 유효 측정 전 잠금 상태다. MVP1 탭은 stage·records·settings, friends는 MVP2다. 설정 그룹은 계정→목표·달리기→알림→연결→권한·기록 안정성→개인정보·동의→친구(MVP2) 순서로 두고 각 항목은 담당 feature destination으로 연결한다. 화면 이동은 `android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt`의 route로 하고, 설정 화면은 `android/app/src/main/kotlin/com/learnrun/app/settings/SettingsScreen.kt`에 둔다. feature 모듈끼리는 서로 참조하지 않고 화면 전환이 필요하면 app 모듈이 넘겨 주는 route 콜백을 쓴다.
