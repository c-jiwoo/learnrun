package com.learnrun.app.watch

import android.content.Context
import com.learnrun.core.data.auth.AccountDeletionHook
import com.learnrun.core.data.auth.TokenStore
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.health.AndroidHealthConnectPermissionSource
import com.learnrun.core.data.health.HealthConnectAccess
import com.learnrun.core.data.health.HealthConnectHeartRateReader
import com.learnrun.core.data.health.HealthConnectPermissionStore
import com.learnrun.core.data.health.HealthConnectSyncStore
import com.learnrun.core.data.health.HealthConnectWeightReader
import com.learnrun.core.data.health.HealthWeightImportCoordinator
import com.learnrun.core.data.health.WeightImportOutcome
import com.learnrun.core.data.watch.GmsWatchDataLayerClient
import com.learnrun.core.data.watch.GmsWatchMessageChannel
import com.learnrun.core.data.watch.PendingHeartRateBackfillStore
import com.learnrun.core.data.watch.PendingWatchDeletionStore
import com.learnrun.core.data.watch.PhoneWatchConnection
import com.learnrun.core.data.watch.PhoneWatchPrepSender
import com.learnrun.core.data.watch.PhoneWatchSessionBridge
import com.learnrun.core.data.watch.WatchAccountDeletionCoordinator
import com.learnrun.core.data.watch.WatchAccountStateSender
import com.learnrun.core.data.watch.WatchAvailabilityObserver
import com.learnrun.core.data.watch.WatchBackfillCoordinator
import com.learnrun.core.data.watch.WatchClockAnchor
import com.learnrun.core.data.watch.WatchClockStore
import com.learnrun.core.data.watch.WatchHeartRateWriter
import com.learnrun.core.data.watch.WatchLatencyTrace
import com.learnrun.core.data.watch.WatchLinkStore
import com.learnrun.core.data.watch.WatchLiveDataSource
import com.learnrun.core.data.watch.WatchPermissionCoordinator
import com.learnrun.core.data.watch.WatchPrepCanceller
import com.learnrun.core.data.watch.WatchRecordImporter
import com.learnrun.core.data.watch.WatchRemoteLauncher
import com.learnrun.core.data.watch.WatchRetryCollector
import com.learnrun.core.data.watch.WatchSetup
import com.learnrun.core.domain.assessment.AssessmentRepository
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.fatigue.HeartRateBackfillNotifications
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.port.AuthRepository
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.records.WeightRecordRepository
import com.learnrun.core.domain.report.PendingReportFinalizer
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.WatchLiveData
import com.learnrun.core.domain.watch.WatchMeasurementStarter
import com.learnrun.core.domain.watch.WatchPrepSender
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.domain.watch.WatchStatusProvider
import com.learnrun.feature.foundation.watch.HealthPermissionUi
import com.learnrun.feature.foundation.watch.WatchSettingsController
import com.learnrun.feature.foundation.watch.WatchSettingsUiState
import com.learnrun.feature.tracking.engine.ActiveRunSessionHolder
import dagger.Binds
import dagger.BindsOptionalOf
import dagger.Module
import dagger.Provides
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.Optional
import java.util.logging.Logger
import javax.inject.Singleton

/**
 * 013 워치 연결 주입(T012). 005 시작 화면과 설정 화면이 같은 [PhoneWatchConnection]을 구독하도록
 * [WatchStatusProvider]를 싱글턴 구현에 묶는다. coordinator는 만들 때 프로필 이력 복원과 연결 이력 저장을 시작한다.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class WatchModule {
    @Binds
    abstract fun watchStatusProvider(impl: PhoneWatchConnection): WatchStatusProvider

    @Binds
    abstract fun watchSettingsController(impl: CoordinatorWatchSettingsController): WatchSettingsController

    // 006이 휴대폰+워치 기록을 만들기 전에 워치 시작을 확인한다(T018). 바인딩은 빌드 타입별 WatchLiveDataModule에 있다.

    // 011 체중 기록 저장소. 011 Foundational이 바인딩하기 전까지는 비어 있고, 그동안 Health Connect 체중은 가져오지 않는다(US4).
    @BindsOptionalOf
    abstract fun weightRecordRepository(): WeightRecordRepository

    // 003 측정 후 선택 대기. 없으면 워치 결과를 바로 보여 준다(US6).
    @BindsOptionalOf
    abstract fun assessmentRepository(): AssessmentRepository

    companion object {
        private val logger = Logger.getLogger(WatchModule::class.java.name)

        @Provides
        @Singleton
        fun watchPrepSender(
            channel: GmsWatchMessageChannel,
            clock: Clock,
            databases: UserDatabaseProvider,
        ): WatchPrepSender = PhoneWatchPrepSender(channel, channel, clock, accountId = databases::currentUserId)

        @Provides
        @Singleton
        fun healthConnectPermissionStore(
            @ApplicationContext context: Context,
        ): HealthConnectPermissionStore = HealthConnectPermissionStore(AndroidHealthConnectPermissionSource(context))

        @Provides
        @Singleton
        fun watchLinkStore(
            @ApplicationContext context: Context,
        ): WatchLinkStore = WatchLinkStore(context.getSharedPreferences(WatchLinkStore.PREFS_NAME, Context.MODE_PRIVATE))

        @Provides
        @Singleton
        fun phoneWatchConnection(
            @ApplicationContext context: Context,
            links: WatchLinkStore,
            healthConnect: HealthConnectPermissionStore,
            clock: Clock,
        ): PhoneWatchConnection =
            PhoneWatchConnection(
                client = GmsWatchDataLayerClient(context),
                links = links,
                healthConnect = healthConnect.observe().map(HealthConnectAccess::toGrants),
                clock = clock,
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            )

        @Provides
        @Singleton
        fun watchPermissionCoordinator(
            connection: PhoneWatchConnection,
            links: WatchLinkStore,
            healthConnect: HealthConnectPermissionStore,
            profiles: ProfileRepository,
            channel: GmsWatchMessageChannel,
        ): WatchPermissionCoordinator =
            WatchPermissionCoordinator(connection, links, healthConnect, profiles, CoroutineScope(SupervisorJob() + Dispatchers.Default))
                .also {
                    it.start()
                    // 연결을 끊으면 워치에 남은 "워치만" 준비값을 거두게 한다(S15P31E104-598).
                    WatchPrepCanceller(links, channel, CoroutineScope(SupervisorJob() + Dispatchers.Default)).start()
                }

        @Provides
        @Singleton
        fun watchRemoteLauncher(
            @ApplicationContext context: Context,
        ): WatchRemoteLauncher = WatchRemoteLauncher(context)

        // 보낼 대상은 지금 활성 워치다. 상태를 구독하지 않는 동안에도 마지막으로 본 워치를 쓴다.
        @Provides
        @Singleton
        fun watchMessageChannel(
            @ApplicationContext context: Context,
            connection: PhoneWatchConnection,
        ): GmsWatchMessageChannel = GmsWatchMessageChannel(context) { connection.currentState.watch?.nodeId }

        @Provides
        @Singleton
        fun watchLiveDataSource(channel: GmsWatchMessageChannel): WatchLiveDataSource =
            WatchLiveDataSource(channel, WatchLatencyTrace.forBuild())

        @Provides
        @Singleton
        fun watchClockStore(
            @ApplicationContext context: Context,
        ): WatchClockStore = WatchClockStore(context.getSharedPreferences(WatchClockStore.PREFS_NAME, Context.MODE_PRIVATE))

        // 만들 때 006 이벤트 구독을 시작해 일시정지·재개·종료를 워치에 보낸다.
        @Provides
        @Singleton
        fun phoneWatchSessionBridge(
            channel: GmsWatchMessageChannel,
            live: WatchLiveDataSource,
            profiles: ProfileRepository,
            ids: IdGenerator,
            monotonic: MonotonicClock,
            reader: RunSessionReader,
            clocks: WatchClockStore,
            clock: Clock,
        ): PhoneWatchSessionBridge =
            PhoneWatchSessionBridge(
                outbox = channel,
                inbox = channel,
                live = live,
                profiles = profiles,
                ids = ids,
                elapsedRealtimeNanos = monotonic::elapsedRealtimeNanos,
                clock = clock,
                onClockSynced = { runId, sync ->
                    clocks.saveClock(runId, WatchClockAnchor(sync.offsetNanos, monotonic.elapsedRealtimeNanos(), clock.now()))
                },
            ).also { it.start(reader, CoroutineScope(SupervisorJob() + Dispatchers.Default)) }

        @Provides
        @Singleton
        fun watchBackfillCoordinator(
            @ApplicationContext context: Context,
            runs: RunRepository,
            healthConnect: HealthConnectPermissionStore,
            notifications: HeartRateBackfillNotifications,
            pending: PendingHeartRateBackfillStore,
            databases: UserDatabaseProvider,
            writer: WatchHeartRateWriter,
        ): WatchBackfillCoordinator =
            WatchBackfillCoordinator(
                runs,
                HealthConnectHeartRateReader(context),
                healthConnect,
                notifications,
                pending,
                databases::currentUserId,
                writer,
            )

        @Provides
        @Singleton
        fun pendingHeartRateBackfillStore(
            @ApplicationContext context: Context,
        ): PendingHeartRateBackfillStore =
            PendingHeartRateBackfillStore(context.getSharedPreferences(PendingHeartRateBackfillStore.PREFS_NAME, Context.MODE_PRIVATE))

        @Provides
        @IntoSet
        fun pendingHeartRateDeletionHook(pending: PendingHeartRateBackfillStore): AccountDeletionHook = pending

        // 앱이 화면에 나온 횟수를 센다. 체중 가져오기와 심박 보충을 앱을 열 때마다 건다(FR-018·FR-027). LearnRunApplication이 install한다.
        @Provides
        @Singleton
        fun appOpenTracker(): AppOpenTracker = AppOpenTracker()

        // 앱을 열 때와 기록이 끝날 때 심박 공백 보충을 건다(T026). LearnRunApplication이 install한다.
        @Provides
        @Singleton
        fun watchBackfillStartup(
            @ApplicationContext context: Context,
            databases: UserDatabaseProvider,
            appOpens: AppOpenTracker,
            runs: RunRepository,
            coordinator: WatchBackfillCoordinator,
            permissions: HealthConnectPermissionStore,
            retry: WatchRetryCollector,
        ): WatchBackfillStartup =
            WatchBackfillStartup(
                accounts = databases.current.map { it?.userId },
                opens = appOpens.opens,
                refreshGate = AppOpenSyncGate { permissions.refresh().heartRate },
                completions = runs.completedEvents,
                // 워치 재전송 값을 먼저 넣은 뒤 남은 공백만 Health Connect로 채운다(FR-020).
                backfill = {
                    retry.settle(it)
                    coordinator.backfill(it)
                },
                backfillRecent = { coordinator.backfillRecent() },
                scheduleRetry = { WatchSyncWorker.enqueue(context, it) },
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            )

        // 워치 packet에 누적 ACK를 보내고 재전송 심박을 종료 기록에 넣는다(T051). LearnRunApplication이 install한다.
        @Provides
        @Singleton
        fun watchRetryCollector(
            channel: GmsWatchMessageChannel,
            databases: UserDatabaseProvider,
            runs: RunRepository,
            clocks: WatchClockStore,
            notifications: HeartRateBackfillNotifications,
            clock: Clock,
            writer: WatchHeartRateWriter,
        ): WatchRetryCollector =
            WatchRetryCollector(
                inbox = channel,
                outbox = channel,
                runs = runs,
                completions = runs.completedEvents,
                accounts = databases.current.map { it?.userId },
                clocks = clocks,
                notifications = notifications,
                clock = clock,
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
                writer = writer,
            )

        @Provides
        fun coordinatorWatchSettingsController(coordinator: WatchPermissionCoordinator): CoordinatorWatchSettingsController =
            CoordinatorWatchSettingsController(coordinator)

        // 워치에서 넘어온 기록의 009 종료 처리·결과 알림·결과 화면(US6 T043).
        @Provides
        @Singleton
        fun watchResultCoordinator(
            @ApplicationContext context: Context,
            finalizer: PendingReportFinalizer,
            holder: ActiveRunSessionHolder,
            controller: RunSessionController,
            assessment: Optional<AssessmentRepository>,
            runs: RunRepository,
            databases: UserDatabaseProvider,
        ): WatchResultCoordinator {
            val notifier = WatchResultNotifier(context)
            return WatchResultCoordinator(
                pending = PrefsWatchResultPending(context.getSharedPreferences(PrefsWatchResultPending.PREFS_NAME, Context.MODE_PRIVATE)),
                finalizer = finalizer,
                holder = holder,
                recoveryPending = { controller.observeRecovery().first() != null },
                assessmentPending = { assessment.orElse(null)?.observePending()?.first() != null },
                notify = notifier::notify,
                currentAccount = databases::currentUserId,
                ownsRun = { runs.observe(it).first() != null },
            )
        }

        // 로그인한 계정을 워치에 알려 다른 계정의 준비값을 지우게 한다(S15P31E104-415). LearnRunApplication이 install한다.
        @Provides
        @Singleton
        fun watchAccountStateSender(
            channel: GmsWatchMessageChannel,
            auth: AuthRepository,
            connection: PhoneWatchConnection,
            tokens: TokenStore,
        ): WatchAccountStateSender =
            WatchAccountStateSender(
                outbox = channel,
                accounts = auth.observeSession().map { it?.userId },
                connected = connection.observeQuietly().map { it == WatchStatus.CONNECTED },
                // read()는 일시 오류로 비어 있던 값을 다시 풀어 세션 흐름에도 알린다.
                signedOut = { tokens.read() == null },
            )

        // 워치 기록을 같은 runId로 001에 저장하고 ACK한다(US6 T042). LearnRunApplication이 install한다.
        @Provides
        @Singleton
        fun watchRecordImporter(
            runs: RunRepository,
            results: WatchResultCoordinator,
            databases: UserDatabaseProvider,
        ): WatchRecordImporter =
            WatchRecordImporter(runs, accountId = databases::currentUserId, databases = databases) { results.onImported(it) }

        // 연결 의도가 있는 동안 화면 없이도 워치 상태 변화를 받고, 측정 중에는 폴링한다(US5 T032). LearnRunApplication이 install한다.
        @Provides
        @Singleton
        fun watchAvailabilityObserver(
            links: WatchLinkStore,
            bridge: PhoneWatchSessionBridge,
            connection: PhoneWatchConnection,
        ): WatchAvailabilityObserver =
            WatchAvailabilityObserver(
                linked = links.observe().map { it.linked },
                measuring = bridge.activeRun.map { it != null },
                connection = connection,
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            )

        @Provides
        @Singleton
        fun pendingWatchDeletionStore(
            @ApplicationContext context: Context,
        ): PendingWatchDeletionStore =
            PendingWatchDeletionStore(context.getSharedPreferences(PendingWatchDeletionStore.PREFS_NAME, Context.MODE_PRIVATE))

        // 계정 삭제 뒤 워치 보관값 삭제 요청을 ACK까지 재전송한다(Polish T047). LearnRunApplication이 install한다.
        @Provides
        @Singleton
        fun watchAccountDeletionCoordinator(
            @ApplicationContext context: Context,
            store: PendingWatchDeletionStore,
            channel: GmsWatchMessageChannel,
            links: WatchLinkStore,
            connection: PhoneWatchConnection,
            clock: Clock,
            ids: IdGenerator,
        ): WatchAccountDeletionCoordinator =
            WatchAccountDeletionCoordinator(
                store = store,
                outbox = channel,
                inbox = channel,
                // 지금 활성인 워치, 없으면 마지막으로 연결을 확인한 워치. 삭제 시점에 워치가 꺼져 있어도 대상은 남는다.
                targetNode = {
                    connection.currentState.watch?.nodeId ?: links.current.lastConnectedAt
                        .maxByOrNull { it.value }
                        ?.key
                },
                reconnects =
                    connection
                        .observeState()
                        .map { it.status }
                        .distinctUntilChanged()
                        .filter { it == WatchStatus.CONNECTED }
                        .map { },
                clock = clock,
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
                // 앱 프로세스가 없어도 다시 보내도록 남은 요청이 있는 동안만 주기 작업을 둔다.
                onPendingChanged = { pending ->
                    if (pending) WatchDeletionRetryWorker.schedule(context) else WatchDeletionRetryWorker.cancel(context)
                },
                ids = ids,
            )

        // 001 계정 삭제 확정 뒤 013 기기 저장값을 정리한다(contracts/health-connect.md 4절, watch-transfer.md 6절).
        // 훅을 둘로 나눠 토큰 삭제가 실패해도 워치 삭제 요청은 남게 한다. AuthRepositoryImpl이 훅마다 예외를 따로 잡는다.
        @Provides
        @IntoSet
        fun watchDeletionRequestHook(deletion: WatchAccountDeletionCoordinator): AccountDeletionHook =
            AccountDeletionHook { deletion.onAccountDeleted() }

        // 계정 삭제·기록 초기화 뒤 그 계정의 워치 결과 대기 항목을 지운다(S15P31E104-415). 계정 저장소와 순환하지 않게 늦게 받는다.
        @Provides
        @IntoSet
        fun watchResultDeletionHook(results: dagger.Lazy<WatchResultCoordinator>): AccountDeletionHook =
            AccountDeletionHook { userId -> results.get().onAccountDeleted(userId) }

        @Provides
        @IntoSet
        fun healthConnectTokenDeletionHook(syncStore: HealthConnectSyncStore): AccountDeletionHook =
            AccountDeletionHook { userId -> userId?.let(syncStore::clear) }

        @Provides
        @Singleton
        fun healthConnectSyncStore(
            @ApplicationContext context: Context,
        ): HealthConnectSyncStore {
            val prefs = context.getSharedPreferences(HealthConnectSyncStore.PREFS_NAME, Context.MODE_PRIVATE)
            return HealthConnectSyncStore(prefs)
        }

        // 앱을 열 때 Health Connect 체중을 011 추이로 넘긴다(T030). LearnRunApplication이 install한다.
        @Provides
        @Singleton
        fun healthConnectStartupSync(
            @ApplicationContext context: Context,
            databases: UserDatabaseProvider,
            syncStore: HealthConnectSyncStore,
            records: Optional<WeightRecordRepository>,
            permissions: HealthConnectPermissionStore,
            clock: Clock,
            appOpens: AppOpenTracker,
        ): HealthConnectStartupSync {
            val reader = HealthConnectWeightReader(context, clock)
            val coordinator =
                records
                    .map { HealthWeightImportCoordinator(reader, syncStore, it, permissions) }
                    .orElse(null)
            return HealthConnectStartupSync(
                accounts = databases.current.map { it?.userId },
                opens = appOpens.opens,
                refreshGate = AppOpenSyncGate { permissions.refresh().weight },
                importWeights = { userId ->
                    if (coordinator == null) {
                        logger.info("011 체중 기록 저장소가 아직 없어 Health Connect 체중을 가져오지 않는다")
                        WeightImportOutcome.UNAVAILABLE
                    } else {
                        coordinator.import(userId)
                    }
                },
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            )
        }
    }
}

/** Activity 밖에서 같은 인스턴스를 꺼낼 때 쓴다. 연결 테스트가 005 경계와 설정 화면이 같은 구현을 받는지 본다. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface WatchEntryPoint {
    fun watchStatusProvider(): WatchStatusProvider

    fun phoneWatchConnection(): PhoneWatchConnection

    fun watchPermissionCoordinator(): WatchPermissionCoordinator

    fun watchLiveData(): WatchLiveData

    fun watchMeasurementStarter(): WatchMeasurementStarter

    fun phoneWatchSessionBridge(): PhoneWatchSessionBridge

    fun watchLiveDataSource(): WatchLiveDataSource

    fun watchAccountDeletionCoordinator(): WatchAccountDeletionCoordinator

    fun pendingWatchDeletionStore(): PendingWatchDeletionStore
}

/** 설정 화면 port를 coordinator로 구현한다. Health Connect가 없으면 두 줄 모두 "쓸 수 없음"이다. */
class CoordinatorWatchSettingsController(
    private val coordinator: WatchPermissionCoordinator,
) : WatchSettingsController {
    override fun observe(): Flow<WatchSettingsUiState> = coordinator.observe().map(::toUiState)

    override fun connect() = coordinator.connect()

    override suspend fun disconnect() {
        coordinator.disconnect()
    }

    override suspend fun refresh() = coordinator.refresh()
}

internal fun toUiState(setup: WatchSetup): WatchSettingsUiState {
    fun permission(grant: GrantState) =
        when {
            !setup.healthConnect.available -> HealthPermissionUi.UNAVAILABLE
            grant == GrantState.GRANTED -> HealthPermissionUi.GRANTED
            else -> HealthPermissionUi.DENIED
        }
    return WatchSettingsUiState(
        issue = setup.connection.issue,
        healthConnectHeartRate = permission(setup.healthConnect.heartRate),
        healthConnectWeight = permission(setup.healthConnect.weight),
    )
}
