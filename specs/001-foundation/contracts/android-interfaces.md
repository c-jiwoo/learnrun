# Android 공통 모듈 계약 1.1.0

1.1.0(2026-10-19): `StageRepository.selectLadder` 구현 위치, `RunRepository` 완료 이벤트·종료 뒤 tracking 보충(`supplementTracking`), 진행 중 run의 tracking 전송 보류, `PhraseRegistry`·검사기 위치, 서버 `FeedbackProvider` 시그니처(010 정의), 서버 도메인 이벤트를 더했다. 데이터 필드 추가는 [data-model.md](../data-model.md) 1.1.0을 따른다.

2026-10-20: 001 구현의 실제 port(`android/core/domain/.../port/`)에 맞췄다. 반환 타입의 `DomainResult` 감싸기, `ConsentRepository` 문구 조회·재동의 표시 정리, `PermissionStateProvider` 흐름 진행·위치 회수·행동 결과, `SyncReason`·`SyncPhase` 값, 코치 문구 등록(`PhraseSource`·`CoachPhraseSources.ALL`) 방식이다. 버전은 올리지 않는다.

## 의존 방향과 표현

`feature/* → core/domain ← core/data`, `app/wear → feature + data`로 의존한다. domain은 순수 Kotlin이며 Android·Room·Retrofit 타입을 노출하지 않는다. 읽기는 `Flow<T>`, 단발 명령은 `suspend`와 `DomainResult<T>`로 표현한다. 돌려줄 값이 없는 명령도 `DomainResult<Unit>`이다. 로컬만 읽고 쓰고 실패할 일이 없는 명령(`ConsentRepository.snapshotAtStart`·`clearReconsent`, `PermissionStateProvider` 전부, `SyncCoordinator.requestSync`)만 값을 그대로 돌려준다. 오류(`DomainError`)는 `Unauthenticated`, `Offline`, `Validation(code, field?)`, `Conflict(code)`, `ConsentRequired(kind)`, `Unavailable(retryAfter?)`로 구분한다. 서버 오류 코드는 `Validation`·`Conflict`의 `code`에 그대로 담는다. 취소는 coroutine 취소로 전파한다.

아래 signature는 구현 코드가 아닌 공개 port 계약이다. 데이터 타입·nullable·검증은 [data-model.md](../data-model.md), 서버 wire 형식은 [openapi.yaml](openapi.yaml)을 따른다. 모든 id·시각은 주입한 IdGenerator·Clock으로 생성하고 test에서 고정한다. 화면은 Room을 관찰하며 서버 응답을 바로 표시하지 않는다.

## Repository와 규칙 port

| 인터페이스 | 주요 signature | 책임·사용 spec |
| --- | --- | --- |
| `AuthRepository` | `observeSession(): Flow<Session?>`, `signIn(GoogleCredential, SignupInput?): DomainResult<Session>`, `logout(UnsyncedPolicy): DomainResult<Unit>`, `requestDeletion(): DomainResult<DeletionChallenge>`, `confirmDeletion(token): DomainResult<DeletionReceipt>`, `requestDataReset(): DomainResult<DeletionChallenge>`, `confirmDataReset(token): DomainResult<DataResetReceipt>` | 001. Google 획득은 플랫폼 adapter, 검증은 서버. 로그아웃 정책은 UPLOAD_FIRST/KEEP_LOCAL. 삭제·기록 초기화 확인은 UI 두 단계. (2026-10-30, US7) 기록 초기화는 서버가 성공한 뒤에만 그 계정 DB·outbox·작업을 지우고 같은 session으로 빈 DB를 다시 열어 초기 복원한다. 오프라인이면 `Offline`으로 끝나고 아무것도 지우지 않는다. (FR-036) `AuthInterceptor`는 GET이 아닌 인증 요청에 `X-Data-Reset-At`(기기에 기억한 `dataResetAt`, 없으면 `none`)을 붙이고, `SyncCoordinator`는 `DATA_RESET_STALE`(HTTP 409 또는 run 항목 422)을 받으면 재시도하지 않고 그 outbox 행을 지운 뒤 이번 전송을 멈춘다. 새 `dataResetAt`은 기기 DB를 지운 뒤에 기억한다. 응답을 놓쳐 다음 실행에서 기기 DB를 지웠으면 `GET /me/profile`의 `user.dataResetAt`을 받을 때까지 헤더를 보내지 않는다. |
| `ProfileRepository` | `observe(): Flow<UserProfile>`, `patch(ProfilePatch): DomainResult<UserProfile>`, `reserveChange(GoalChangeInput): DomainResult<GoalChangeReservation>`, `cancelChange(id): DomainResult<Unit>` | 002·003·004·011·012·013. 즉시 적용 필드와 월요일 적용 예약을 분리한다. |
| `StageRepository` | `observe(): Flow<StageState?>`, `observeReservations(): Flow<List<LadderReservation>>`, `saveAssessment(MeasurementResult): DomainResult<Unit>`, `selectLadder(reservationId, LadderChoice, journeyGoal: Goal? = null, longestContinuous: ContinuousSegment? = null): DomainResult<StageState?>`, `prepareStart(StartRequest): DomainResult<RunStartSnapshot>`, `finalizeJudgement(runId, StageDecision): DomainResult<Unit>` | 003·004·005·009. 첫 유효 측정 전 null. prepareStart는 예약 적용·이력 생성·snapshot 저장을 한 로컬 트랜잭션으로 처리한다. `selectLadder`는 001 `StageRepositoryImpl`이 구현한다(1.1.0). 첫 측정 선택이면 예약 `APPLIED`, 첫 `StageState` 생성, 사다리·첫 주 guide 저장, outbox 추가를 한 Room 트랜잭션으로 하고 생성한 상태를 돌려준다. (1.6.0) `createInitialLadder`가 돌려준 첫 `Journey`도 같은 트랜잭션에 저장하고 stage·예약에 `journeyId`·`journeyKind`를 채워 foundation outbox `journeys`로 보낸다. choice는 `DEFAULT`만 받고 `EASIER`·`KEEP`과 재측정 예약(`NEXT_STAGE_RUN`)은 `Validation`이다. 재측정 예약을 `RESERVED`·`KEPT`로 바꾸던 1.1.0 경로는 없앴다. 사다리·도전 목표 계산은 `StageRuleEngine.createInitialLadder`에 맡긴다. |
| `RunRepository` | `observe(id): Flow<RunRecord?>`, `observePage(RunQuery): Flow<List<RunRecord>>`, `start(StartRequest): DomainResult<RunId>`(바깥 Room 트랜잭션 안에서 호출할 수 있다. 006 `RunStartWriter`가 `RunPolicy.initialRecord` 보충값과 한 트랜잭션으로 저장한다), `appendTracking(id, TrackingPatch)`, `appendFatigueSignals(id, List<FatigueSignal>): DomainResult<Unit>`, `finish(id, TrackingResult, origin: CompletionOrigin = LOCAL_FINISH)`, `supplementReport(id, ReportResult)`(셋 다 `DomainResult<Unit>`), `supplementTracking(id, TrackingSupplement): DomainResult<Unit>`, `completedEvents: Flow<RunCompleted>` | 006·013은 tracking, 009는 report, 011은 완료 이벤트. (1.1.0) `supplementTracking`은 `endedAt`이 있는 run에만 쓰는 종료 뒤 tracking 보충이며 `TrackingSupplement`는 `Gap(gapSplits, gapSource)`(009 DEM 확정, `gapSource`는 `Report.gapSource`에 저장)과 `Fatigue(fatigueSignals, fatigueEvaluation)`(008 종료 계산), `HeartRate(heartRateSamples)`(013 심박 공백 보충), `Cadence(cadenceSamples)`(013 워치 재전송 케이던스) 네 묶음뿐이다. `Gap`·`Fatigue`는 묶음별로 한 번만 받고 두 번째는 `Validation(SUPPLEMENT_ALREADY_APPLIED)`이다. `HeartRate`·`Cadence`는 기존 표본을 지키고 더하는 변경을 여러 번 받는다. 종료 뒤에는 `appendTracking`으로 tracking을 바꾸지 않는다. start 시 UUID와 조건을 저장하고 동일 transaction에서 outbox를 만든다. 이미 시작한 runId를 watch가 전달하면 새 id를 만들지 않는다. (1.1.0) 완료 저장 커밋 뒤 `RunCompleted(runId, origin)`을 한 번 낸다. `origin`은 `LOCAL_FINISH`·`WATCH_TRANSFER`(013이 `finish`에 넘김)·`SYNC_RESTORE`(전체 복원·변경분 수신으로 완료된 run을 처음 저장할 때 001 sync가 냄). 앱 프로세스 안의 hot Flow라 구독 전 이벤트는 다시 받지 못하므로 소비자는 시작할 때 Room을 한 번 훑고 runId로 중복을 거른다. |
| `ConsentRepository` | `observeEffective(): Flow<ConsentState>`, `record(kind, textVersion): DomainResult<ConsentRecord>`, `withdraw(consentId): DomainResult<ConsentRecord>`, `clearReconsent(kind)`, `snapshotAtStart(): ConsentSnapshot`, `observeDocuments(): Flow<List<ConsentDocument>>`, `refreshDocuments(): DomainResult<List<ConsentDocument>>` | 001·010·011. offline 철회는 즉시 차단하고 동기화 대기를 표시한다. 이전 run에 새 동의를 소급 적용하지 않는다. `refreshDocuments`는 앱 실행 때 현재 문구를 다시 받고, 버전이 바뀐 동의는 `observeEffective`에서 `RECONSENT_REQUIRED`가 된다. 못 받으면 `Offline`·`Unavailable`이고 전에 받은 문구를 그대로 둔다. `observeDocuments`는 마지막으로 받은 문구이고 아직 없으면 빈 목록이다(그동안은 버전을 비교하지 않는다). `clearReconsent`는 옛 문구라 서버가 거절해 지운 동의(동의 id 없는 `RECONSENT_REQUIRED`)의 재동의를 거절했을 때 그 표시만 지운다. 현재 문구로 `record`하면 표시는 저절로 지워진다. |
| `SyncCoordinator` | `requestSync(SyncReason)`, `observeStatus(): Flow<SyncStatus>` | 001·모든 데이터 생산자. 동의→profile/기반 상태→run 순으로 보낸다. 자동 재시도·계정 격리·영역 revision 병합을 맡는다. (1.1.0) `endedAt == null`인 run의 tracking mutation은 보류하고 start mutation만 보낸다. `SyncReason`은 `APP_FOREGROUND`·`RUN_FINISHED`·`CONNECTIVITY_RESTORED`·`LOCAL_CHANGE`·`LOGIN`·`MANUAL`이다. `CONNECTIVITY_RESTORED`(기본 네트워크가 인터넷 검증을 마칠 때 연결 하나당 한 번)와 `MANUAL`일 때만 네트워크 오류로 생긴 backoff를 건너뛴다. 서버 응답(429·5xx, Retry-After)으로 생긴 대기는 지킨다. `SyncStatus(phase, pendingCount, lastSucceededAt, lastError)`의 `SyncPhase`는 `IDLE`·`SYNCING`·`WAITING`(보낼 것이 있고 네트워크·WorkManager를 기다림)·`RETRY_SCHEDULED`·`ACTION_REQUIRED`(409 병합·422 수정·재로그인 필요)·`ACCOUNT_BLOCKED`(서버 403 `ACCOUNT_BLOCKED`. 다시 로그인하기 전까지 보내지 않음)다. |
| `StageRuleEngine` | `prepare(state, reservations, clock): StartDecision`, `applyJudgement(state, run): StageDecision`, `createInitialLadder(reservation, choice, weeklyFrequency, clock, journeyGoal: Goal? = null, longestContinuous: ContinuousSegment? = null): InitialLadder`(1.6.0 `journeyGoal`: 30단계로 최종 목표에 못 닿을 때 003 측정 결과 화면에서 고른 이번 여정 목표. null이면 004 기본값, 004가 범위 안인지 다시 검사한다. `longestContinuous`: 003이 측정 run에서 다시 계산한 가장 긴 연속 구간 `{durationMs, distanceMeters}`. 처음 달려요(WALK_RUN) 측정은 필수, 004 stage-interfaces §1·§5) | 004. pure function. 승급 효과는 runId 기준 한 번만 저장한다. `createInitialLadder`는 `selectLadder`가 저장된 사용자 프로필의 `weeklyFrequency`를 전달해 부르며 사다리 id·시작 스테이지 목표·도전 목표(최고 스테이지면 null)·목표 페이스와 적용 주 첫 guide(004 `WeeklyRunGuide`)를 돌려준다. `selectLadder`는 이 값을 한 트랜잭션에 저장한다. 004 구현 전에는 `core/fixtures`의 fake rule을 쓴다. |
| `JudgementEngine` | `evaluate(start, tracking, ruleVersion): ReportResult` | 009. 러닝 통과는 범위 안 비율과 기록 도전의 목표 기록 조건을 사용한다. |
| `CalorieEstimator` | `estimate(startWeight, movingMs, pace, metVersion): CalorieEstimate?` | 009·011. 시작 체중과 저장 결과를 공유한다. |
| `FeedbackRepository` | `observe(runId)`, `request(runId)` | 010. 앱은 runId만 서버에 전달한다. GMS credential·prompt 조립은 앱에 없다. 실제 endpoint는 010이 추가한다. |
| `CoachPhraseRuleChecker`, `PhraseRegistry` | 아래 CoachPhraseRuleChecker 절 | 001. 인터페이스는 `core/domain/port`, 구현·등록 목록은 `core/domain/coach`에 있다. 006·008·010·012가 `PhraseSource`로 문구를 등록한다. |

서버 `FeedbackProvider` port는 010 정의를 그대로 쓴다: `ProviderOutcome generate(ProviderRequest request)`(Java, 동기 메서드. 2026-10-20 서버를 Java로 바꿈)([010 feedback-provider.md](../../010-ai-feedback/contracts/feedback-provider.md)). 001은 `server/src/main/java/com/learnrun/feedback/port/FeedbackProvider.java`에 port와 요청·결과 타입 선언만 두고, GMS·fake 구현, `FeedbackInput`, 동의 gate(`ConsentGate`), 설정 키(`feedback.provider`)는 010이 만든다. 전송 허용 판단의 원본은 001 `ConsentPolicyService`(시작 snapshot 동의 참조 + 서버 이력)다.

## 서버 도메인 이벤트 (1.1.0)

서버는 아래 이벤트를 Spring `ApplicationEvent`로 발행한다. 커밋 뒤에만 처리되도록 소비자는 `@TransactionalEventListener(phase = AFTER_COMMIT)`를 쓴다. 같은 mutationId 재전송(DUPLICATE)은 다시 발행하지 않는다.

| 이벤트 | 필드 | 발행 시점 | 소비 spec |
| --- | --- | --- | --- |
| `RunAreaApplied` | `userId`, `runId`, `section(start/tracking/report/judgement)`, `revision` | `POST /me/runs:sync` 항목 커밋 | 004·010·011·012 |
| `ConsentWithdrawn` | `userId`, `consentId`, `kind`, `withdrawnAt` | 동의 철회 커밋(재동의 거절로 철회 처리된 경우 포함) | 010·011 |
| `AccountDeletionRequested` | `userId`, `requestedAt` | `DELETE /me` 커밋 | 010·011·012 |

## PermissionStateProvider

| signature | 설명 |
| --- | --- |
| `observe(): Flow<PermissionState>` | 현재 권한 상태. 앱 복귀·설정 복귀 때 구현체가 refresh한다 |
| `locationRevocations(): Flow<LocationRevocation>` | 위치 권한이 낮아질 때(항상→사용 중, 사용 중→없음)마다 `LocationRevocation(previous, current, observedAt)`을 한 번 보낸다. 프로세스가 죽은 사이 회수도 다음 refresh에서 보낸다. 006이 달리는 중 회수를 기록에 남긴다 |
| `suspend refresh(): PermissionState` | OS 상태를 다시 읽는다. 러닝 출발 때는 호출하는 쪽이 부른다 |
| `suspend requestNext(progress: PermissionFlowProgress = PermissionFlowProgress()): PermissionAction?` | 상태를 다시 읽고 다음 행동을 돌려준다. 더 할 것이 없으면 null. `progress`는 이번 흐름에서 이미 묻거나 건너뛴 단계(`PermissionStep`)이고, 흐름은 화면마다 새로 시작하므로 ViewModel이 들고 `progress.after(action)`으로 넘긴다. 같은 흐름에서 거절한 권한을 또 묻지 않는다 |
| `suspend onActionResult(action, canAskAgain: Boolean? = null): PermissionState` | UI adapter가 `action`을 실행했다고 알리고 다시 읽은 상태를 받는다. `canAskAgain`은 거절 뒤 OS가 다시 물을 수 있는지다(모르거나 해당 없으면 null). 흐름 진행은 기록하지 않는다 |
| `openSettings(): PermissionAction` | 설정 화면에서 여는 OS 앱 설정 행동 |

Activity 실행은 UI adapter가 하고 domain은 `PermissionAction`의 `RequestForegroundLocation`, `ExplainBackgroundLocation`, `OpenAppSettings`, `RequestActivity`, `RequestNotification`, `ShowBatteryGuide`만 내보낸다.

권한 설명 → 위치(사용 중) → 백그라운드 위치 안내/OS 설정 → 동작·피트니스 → 알림 → 배터리 순서다. OS 버전별 request 방식과 비적용 권한은 adapter가 처리한다. `PermissionState.locationCanRequest=false`면 다시 OS dialog를 띄우지 않고 `OpenAppSettings`를 낸다. 설정 복귀·앱 복귀·러닝 시작 때 refresh한다. 동작 권한 거절은 cadence 미수집을 한 번 알리고 러닝을 허용한다. 위치 NONE이면 시작만 막는다. 실행 중 위치 회수는 Flow 이벤트로 006에 전달하고 006은 중지·종료 사유를 저장한다. 배터리 안내는 skip 가능하며 설정의 `기록이 끊겨요`에서 재진입한다.

Health Connect·watch 연결 권한은 013 adapter가 확장 제공한다. 001의 위치·동작·알림 상태를 이들 권한과 섞지 않는다.

## 샘플 기록 생성기

`SampleRunGenerator.generate(scenario: SampleScenario, seed: Long, clock: Clock, owner: UserId): SampleBundle`을 `core/fixtures`에 둔다. bundle은 profile·stage·측정·예약·run·동의 이력을 포함하며 `seedInto(repositories)`로 저장한다. 같은 seed·clock·owner는 같은 id·수치·시각을 만든다. 시나리오 간 별도 id를 사용한다.

| 시나리오 | 검증 대상 |
| --- | --- |
| `FIRST_VALID`, `INVALID_ASSESSMENT` | 002·003 첫 stage 생성/미생성, 측정 체감 null |
| `MAINTENANCE`, `CHALLENGE_PASS`, `CHALLENGE_FAIL` | 004·005·009·012 동일 지표·인정·승급 한 번 |
| `FATIGUE`, `HIGH_HEART_RATE` | 008·009·010 구간·신호·안전 문구 |
| `WATCH_ONLY`, `NO_CADENCE`, `PERMISSION_REVOKED` | 006·013 id 유지·결측·중단 사유 |
| `NO_WEIGHT`, `TARGET_DISTANCE_REACHED`, `TARGET_DISTANCE_INCOMPLETE` | 009·011 기본 체중 출처·실측/예상 구분 |
| `WEEK_BOUNDARY`, `TIMEZONE_CHANGED`, `LADDER_REPLACED` | 004·011·012 시작 당시 주·사다리·확정 결과 보존 |
| `OFFLINE_PENDING`, `DUPLICATE_MUTATION`, `SAME_TIME_DIFFERENT_IDS` | 001·011 멱등·충돌·유실 0 |
| `CONSENT_WITHDRAWN`, `CONSENT_VERSION_CHANGED`, `RECONSENTED` | 010·011 전송 차단과 과거 기록 비소급 |

002~014는 feature별 추가 fixture를 조합할 수 있지만 RunRecord 자체를 재정의하지 않는다. 014는 MVP2 fixture 소비자로만 남긴다. debug/test 빌드에만 포함하며 서버 sample endpoint는 만들지 않는다.

## CoachPhraseRuleChecker

`check(text, channel, rules): List<RuleViolation>`, `checkSpeech(text, synthesizedDurationMs, rules): List<RuleViolation>`를 공통 계약으로 둔다. 001 Foundational에서 만들었고 위치는 아래와 같다. domain에는 parser와 검사 규칙만 있고 UI 의존성은 없다.

| 위치 | 타입 |
| --- | --- |
| `core/domain/.../port/` | `CoachPhraseRuleChecker`, `PhraseRegistry`(`register(phraseKey, text, channel)`, `find(phraseKey)`, `all()`. 같은 phraseKey를 다시 등록하면 `IllegalArgumentException`) |
| `core/domain/.../coach/` | 구현 `DefaultCoachPhraseRuleChecker`·`InMemoryPhraseRegistry`, 규칙 parser `CoachRulesParser`, 등록 단위 `PhraseSource`(`fun interface`, `registerTo(registry)`), 등록 목록 `CoachPhraseSources.ALL`, 검사 진입점 `checkRegisteredPhrases` |

문구 등록: 각 spec은 core:domain에 spec별 `PhraseSource`(예: `object TrackingPhrases : PhraseSource`)를 두고 `registerTo` 안에서 `registry.register(phraseKey, text, channel)`로 문구를 전부 등록한 뒤, `CoachPhraseSources.ALL`에 한 줄 더한다. 목록에 없으면 검사하지 않는다. 숫자가 들어가는 문구는 `{distance}km 왔어요`처럼 자리표시자를 둔 원형을 등록하고, phraseKey에는 spec 접두어(`tracking.`, `pace.`, `fatigue.`, `assessment.` 등)를 붙여 겹치지 않게 한다.

`./gradlew checkCoachPhrases`는 `:core:domain:checkCoachPhrases`(`ALL`의 문구 전부를 규칙으로 검사, 실패가 있으면 빌드 실패)와 `:app`·`:wear:checkCoachPhrases`(assets 사본의 version·sha256이 원본과 같은지)를 함께 돈다. 규칙 원본은 `shared/coach/coach-rules.json` 하나이고 빌드 때 phone/watch/server에 같은 hash·version으로 배포한다. 이 파일은 규칙 원본이라 문구를 넣지 않는다.

006·008·010·012의 모든 문구를 검사한다. 이름 불일치, 해요체 불일치, 한 발화 여러 문장, 금지 표현, 음성 3초 초과는 실패다. 20자 초과는 실측 필요 경고다. 고심박·통증에서 원인을 단정하지 않고 `멈추고 쉬어요`를 기본 안전 문구로 쓴다. AI 결과가 실패하면 그대로 노출하지 않고 010의 fallback을 사용한다. 자동 검사 통과 후에도 의료 판단 여부를 표본 검토한다.

## Fake와 실제 서버의 경계

Hilt `fakeDebug`는 Room repository + FakeFoundationApi를, `serverDebug`는 같은 Room repository + Retrofit adapter를 주입한다. pure unit test에는 InMemory repository를 사용할 수 있다. fake도 revision 충돌·401·429·timeout·부분 성공·동의 버전 변경을 재현하고 OpenAPI 예제와 같은 DTO를 쓴다.

| 서버 없이 완료할 수 있는 작업 | 실제 서버가 필요한 검증 |
| --- | --- |
| 화면·내비게이션·설정 그룹, 권한 adapter, local 저장·outbox 재시작 복구 | Google 서명·audience·nonce, 나이·가입 트랜잭션 |
| stage·판정·칼로리·예약, 샘플 리포트·기록·XP | 다중 기기 병합·cursor 복원·삭제 차단·30일 purge |
| fake AI·알림·동의 분기, 코치 checker | 동의 이력의 최종 집행·LLM payload 제한·GMS·FCM |
| watch Data Layer id 유지와 Health Connect adapter | 서버 ack까지 포함한 watch→phone→server 종단 검증 |

홈은 stage이고 최초 유효 측정 전 잠금 상태다. MVP1 탭은 stage·records·settings, friends는 MVP2다. 설정 그룹은 계정→목표·러닝→알림→연결→권한·기록 안정성→개인정보·동의→친구(MVP2) 순서로 두고 각 항목은 담당 feature destination으로 연결한다. 화면 이동은 `android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt`의 route로 하고, 설정 화면은 `android/app/src/main/kotlin/com/learnrun/app/settings/SettingsScreen.kt`에 둔다. feature 모듈끼리는 서로 참조하지 않고 화면 전환이 필요하면 app 모듈이 넘겨 주는 route 콜백을 쓴다.
