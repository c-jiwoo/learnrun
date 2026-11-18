package com.learnrun.core.data.di

import android.app.Application
import android.content.Context
import com.learnrun.core.data.auth.AccountDeletionHook
import com.learnrun.core.data.auth.AuthRepositoryImpl
import com.learnrun.core.data.auth.DataResetMarkers
import com.learnrun.core.data.auth.ForegroundActivityTracker
import com.learnrun.core.data.auth.GoogleCredentialAdapter
import com.learnrun.core.data.auth.LogoutHook
import com.learnrun.core.data.auth.NicknameCheckerImpl
import com.learnrun.core.data.auth.SharedPrefsDataResetMarkers
import com.learnrun.core.data.auth.StoredAccountOpener
import com.learnrun.core.data.auth.TokenStore
import com.learnrun.core.data.db.StorageSpace
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.fatigue.FatigueEvaluationRepositoryImpl
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.permission.AndroidPermissionStateProvider
import com.learnrun.core.data.repository.ConsentRepositoryImpl
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.stage.JudgementApplier
import com.learnrun.core.data.stage.RunFinalizedHook
import com.learnrun.core.data.stage.remote.StageOutbox
import com.learnrun.core.data.stage.remote.StageSyncHandler
import com.learnrun.core.data.sync.ConnectivitySyncTrigger
import com.learnrun.core.data.sync.ConsentDocumentStore
import com.learnrun.core.data.sync.InitialRestore
import com.learnrun.core.data.sync.OutboxSyncTrigger
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.data.sync.ReconsentMarks
import com.learnrun.core.data.sync.RegisteredMutation
import com.learnrun.core.data.sync.RestoredRunListener
import com.learnrun.core.data.sync.SessionRefresher
import com.learnrun.core.data.sync.SyncBackoff
import com.learnrun.core.data.sync.SyncCoordinatorImpl
import com.learnrun.core.data.sync.SyncScheduler
import com.learnrun.core.data.sync.SyncStep
import com.learnrun.core.data.sync.WorkManagerSyncScheduler
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.RandomIdGenerator
import com.learnrun.core.domain.fatigue.FatigueEvaluationRepository
import com.learnrun.core.domain.port.AuthRepository
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.NicknameChecker
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.core.domain.port.ProfileAvatarRepository
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.SyncCoordinator
import dagger.Binds
import dagger.BindsOptionalOf
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.Optional
import javax.inject.Singleton

/**
 * fakeDebug·serverDebug가 같이 쓰는 Room repository·동기화 주입(T054).
 * FoundationApi·SessionRefresher·GoogleCredentialAdapter는 flavor별 ApiModule이 준다(fake는 FakeFoundationApi, server는 Retrofit).
 */
@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides
    @Singleton
    fun idGenerator(): IdGenerator = RandomIdGenerator

    @Provides
    @Singleton
    fun userDatabaseProvider(
        @ApplicationContext context: Context,
        space: Optional<StorageSpace>,
    ): UserDatabaseProvider = UserDatabaseProvider(context, space.orElse(StorageSpace.DEFAULT))

    @Provides
    @Singleton
    fun tokenStore(
        @ApplicationContext context: Context,
    ): TokenStore = TokenStore.create(context)

    @Provides
    @Singleton
    fun reconsentMarks(
        @ApplicationContext context: Context,
    ): ReconsentMarks = ReconsentMarks(context.getSharedPreferences(ReconsentMarks.PREFS_NAME, Context.MODE_PRIVATE))

    @Provides
    @Singleton
    fun syncScheduler(
        @ApplicationContext context: Context,
    ): SyncScheduler = WorkManagerSyncScheduler(context)

    // 004 StageRuleEngine이 아직 없으면 저장만 하고 규칙이 필요한 첫 측정 선택은 Unavailable이다.
    @Provides
    @Singleton
    fun stageRepository(
        databases: UserDatabaseProvider,
        outbox: OutboxWriter,
        clock: Clock,
        ruleEngine: Optional<StageRuleEngine>,
        idGenerator: IdGenerator,
        consents: ConsentRepository,
        finalizedHooks: Set<@JvmSuppressWildcards RunFinalizedHook>,
        stageOutbox: StageOutbox,
        profiles: ProfileRepository,
    ): StageRepositoryImpl =
        StageRepositoryImpl(databases, outbox, clock, ruleEngine.orElse(null), idGenerator, consents, finalizedHooks, stageOutbox, profiles)

    @Provides
    @Singleton
    fun judgementApplier(
        databases: UserDatabaseProvider,
        engine: StageRuleEngine,
        repository: StageRepository,
        clock: Clock,
    ): JudgementApplier = JudgementApplier(databases, engine, repository, clock, CoroutineScope(SupervisorJob() + Dispatchers.IO))

    // 앱 복귀·설정 복귀 때 다시 읽도록 Activity resume에 건다(T103).
    @Provides
    @Singleton
    fun permissionStateProvider(
        @ApplicationContext context: Context,
        databases: UserDatabaseProvider,
        clock: Clock,
    ): AndroidPermissionStateProvider =
        AndroidPermissionStateProvider(
            context = context,
            databases = databases,
            clock = clock,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        ).also { provider -> (context as? Application)?.let(provider::refreshOnResume) }

    @Provides
    @Singleton
    fun syncCoordinator(
        databases: UserDatabaseProvider,
        api: FoundationApi,
        sessionRefresher: SessionRefresher,
        scheduler: SyncScheduler,
        clock: Clock,
        outbox: OutboxWriter,
        runs: RunRepositoryImpl,
        consentDocuments: ConsentDocumentStore,
        space: Optional<StorageSpace>,
        afterPassSteps: Set<@JvmSuppressWildcards SyncStep>,
        registered: Set<@JvmSuppressWildcards RegisteredMutation<*>>,
        stageSync: StageSyncHandler,
    ): SyncCoordinatorImpl =
        SyncCoordinatorImpl(
            databases = databases,
            api = api,
            sessionRefresher = sessionRefresher,
            scheduler = scheduler,
            clock = clock,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            backoff = SyncBackoff(),
            outbox = outbox,
            restoredRuns = RestoredRunListener(runs::notifyRestoredCompleted),
            consentDocuments = consentDocuments,
            space = space.orElse(StorageSpace.DEFAULT),
            afterPassSteps = afterPassSteps,
            registered = registered,
            stageSync = stageSync,
        )

    // app의 Application이 install해야 연결 복구 때 바로 보낸다(SC-006).
    @Provides
    @Singleton
    fun connectivitySyncTrigger(
        @ApplicationContext context: Context,
        sync: SyncCoordinator,
    ): ConnectivitySyncTrigger = ConnectivitySyncTrigger(context, sync)

    // app의 Application이 install해야 outbox에 쓴 로컬 변경을 커밋 뒤 바로 예약 전송한다(T188).
    @Provides
    @Singleton
    fun outboxSyncTrigger(
        databases: UserDatabaseProvider,
        sync: SyncCoordinator,
    ): OutboxSyncTrigger = OutboxSyncTrigger(databases, sync, CoroutineScope(SupervisorJob() + Dispatchers.IO))

    // app의 Application이 install해야 Credential Manager가 지금 보이는 Activity로 계정 선택을 띄운다.
    @Provides
    @Singleton
    fun foregroundActivityTracker(): ForegroundActivityTracker = ForegroundActivityTracker()

    @Provides
    @Singleton
    fun authRepository(
        api: FoundationApi,
        tokenStore: TokenStore,
        databases: UserDatabaseProvider,
        sync: SyncCoordinatorImpl,
        scheduler: SyncScheduler,
        restore: InitialRestore,
        credentials: GoogleCredentialAdapter,
        deletionHooks: Set<@JvmSuppressWildcards AccountDeletionHook>,
        logoutHooks: Set<@JvmSuppressWildcards LogoutHook>,
        resetMarkers: DataResetMarkers,
    ): AuthRepositoryImpl =
        AuthRepositoryImpl(
            api,
            tokenStore,
            databases,
            sync,
            scheduler,
            restore,
            credentials,
            CoroutineScope(SupervisorJob() + Dispatchers.IO),
            deletionHooks = deletionHooks.toList(),
            logoutHooks = logoutHooks.toList(),
            resetMarkers = resetMarkers,
        )

    // 기록 초기화 진행 중 표시·계정별 마지막 초기화 시각(001 US7). 계정 저장소와 서버 요청 헤더(AuthInterceptor)가 같이 쓴다.
    @Provides
    @Singleton
    fun dataResetMarkers(
        @ApplicationContext context: Context,
    ): DataResetMarkers =
        SharedPrefsDataResetMarkers(context.getSharedPreferences(SharedPrefsDataResetMarkers.PREFS_NAME, Context.MODE_PRIVATE))
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DataBindings {
    @BindsOptionalOf
    abstract fun stageRuleEngine(): StageRuleEngine

    // 리마인더 receiver가 화면 없이 계정 DB를 여는 계정 저장소(S15P31E104-431). app이 넣고, wear는 계정 저장소가 없어 비어 있다.
    @BindsOptionalOf
    abstract fun storedAccountOpener(): StoredAccountOpener

    // debug 앱의 015 시뮬레이터가 실행별 테스트 저장 공간을 준다. 없으면 운영 공간만 쓴다.
    @BindsOptionalOf
    abstract fun storageSpace(): StorageSpace

    // 기능별 전송 뒤 단계(012 등). 넣는 기능이 없어도 빈 목록으로 주입된다.
    @Multibinds
    abstract fun syncSteps(): Set<SyncStep>

    // 판정 확정·측정 저장 트랜잭션에서 이어 쓰는 단계(012 등).
    @Multibinds
    abstract fun runFinalizedHooks(): Set<RunFinalizedHook>

    // 계정 삭제 확정 뒤 기기 저장값을 정리하는 훅. 넣는 spec이 없으면 빈 집합이다.
    @Multibinds
    abstract fun accountDeletionHooks(): Set<AccountDeletionHook>

    // 로그아웃 때 토큰을 지우기 전에 서버의 기기별 값을 정리하는 훅(014 등). 넣는 spec이 없으면 빈 집합이다.
    @Multibinds
    abstract fun logoutHooks(): Set<LogoutHook>

    @Binds
    @Singleton
    abstract fun runRepository(impl: RunRepositoryImpl): RunRepository

    @Binds
    @Singleton
    abstract fun profileRepository(impl: ProfileRepositoryImpl): ProfileRepository

    @Binds
    @Singleton
    abstract fun consentRepository(impl: ConsentRepositoryImpl): ConsentRepository

    @Binds
    abstract fun stageRepository(impl: StageRepositoryImpl): StageRepository

    @Binds
    abstract fun permissionStateProvider(impl: AndroidPermissionStateProvider): PermissionStateProvider

    @Binds
    abstract fun syncCoordinator(impl: SyncCoordinatorImpl): SyncCoordinator

    @Binds
    abstract fun authRepository(impl: AuthRepositoryImpl): AuthRepository

    @Binds
    abstract fun nicknameChecker(impl: NicknameCheckerImpl): NicknameChecker

    @Binds
    abstract fun profileAvatarRepository(impl: com.learnrun.core.data.avatar.AvatarRepositoryImpl): ProfileAvatarRepository

    @Binds
    abstract fun fatigueEvaluationRepository(impl: FatigueEvaluationRepositoryImpl): FatigueEvaluationRepository

    @Binds
    abstract fun heartRateBackfillNotifications(
        impl: com.learnrun.core.data.fatigue.HeartRateBackfillNotificationsImpl,
    ): com.learnrun.core.domain.fatigue.HeartRateBackfillNotifications
}
