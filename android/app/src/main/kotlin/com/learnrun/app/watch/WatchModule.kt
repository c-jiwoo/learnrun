package com.learnrun.app.watch

import android.content.Context
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.health.AndroidHealthConnectPermissionSource
import com.learnrun.core.data.health.HealthConnectAccess
import com.learnrun.core.data.health.HealthConnectHeartRateReader
import com.learnrun.core.data.health.HealthConnectPermissionStore
import com.learnrun.core.data.watch.GmsWatchDataLayerClient
import com.learnrun.core.data.watch.PhoneWatchConnection
import com.learnrun.core.data.watch.WatchBackfillCoordinator
import com.learnrun.core.data.watch.WatchLinkStore
import com.learnrun.core.data.watch.WatchPermissionCoordinator
import com.learnrun.core.data.watch.WatchRemoteLauncher
import com.learnrun.core.data.watch.WatchSetup
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.fatigue.HeartRateBackfillNotifications
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.watch.WatchStatusProvider
import com.learnrun.feature.foundation.watch.HealthPermissionUi
import com.learnrun.feature.foundation.watch.WatchSettingsController
import com.learnrun.feature.foundation.watch.WatchSettingsUiState
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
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

    companion object {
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
        ): WatchPermissionCoordinator =
            WatchPermissionCoordinator(connection, links, healthConnect, profiles, CoroutineScope(SupervisorJob() + Dispatchers.Default))
                .also { it.start() }

        @Provides
        @Singleton
        fun watchRemoteLauncher(
            @ApplicationContext context: Context,
        ): WatchRemoteLauncher = WatchRemoteLauncher(context)

        @Provides
        @Singleton
        fun watchBackfillCoordinator(
            @ApplicationContext context: Context,
            runs: RunRepository,
            healthConnect: HealthConnectPermissionStore,
            notifications: HeartRateBackfillNotifications,
            clock: Clock,
        ): WatchBackfillCoordinator =
            WatchBackfillCoordinator(runs, HealthConnectHeartRateReader(context), healthConnect, notifications, clock)

        // 계정 DB가 열릴 때와 기록이 끝날 때 심박 공백 보충을 건다(T026). LearnRunApplication이 install한다.
        @Provides
        @Singleton
        fun watchBackfillStartup(
            @ApplicationContext context: Context,
            databases: UserDatabaseProvider,
            runs: RunRepository,
            coordinator: WatchBackfillCoordinator,
        ): WatchBackfillStartup =
            WatchBackfillStartup(
                accounts = databases.current.map { it?.userId },
                completions = runs.completedEvents,
                backfill = { coordinator.backfill(it) },
                backfillRecent = { coordinator.backfillRecent() },
                scheduleRetry = { WatchSyncWorker.enqueue(context, it) },
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            )

        @Provides
        fun coordinatorWatchSettingsController(coordinator: WatchPermissionCoordinator): CoordinatorWatchSettingsController =
            CoordinatorWatchSettingsController(coordinator)
    }
}

/** Activity 밖에서 같은 인스턴스를 꺼낼 때 쓴다. 연결 테스트가 005 경계와 설정 화면이 같은 구현을 받는지 본다. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface WatchEntryPoint {
    fun watchStatusProvider(): WatchStatusProvider

    fun phoneWatchConnection(): PhoneWatchConnection

    fun watchPermissionCoordinator(): WatchPermissionCoordinator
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
