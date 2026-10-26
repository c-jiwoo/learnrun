package com.learnrun.core.data.engagement

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.stage.RunFinalizedHook
import com.learnrun.core.data.sync.SyncStep
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import dagger.multibindings.Multibinds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.map
import javax.inject.Singleton

/** 012 core:data 구현 연결. 하위 동기화 단계는 각 User Story가 `@IntoSet`으로 더한다. */
@Module
@InstallIn(SingletonComponent::class)
abstract class EngagementDataModule {
    @Binds
    @IntoSet
    abstract fun engagementSyncStep(step: EngagementSyncStep): SyncStep

    @Multibinds
    abstract fun engagementSyncParts(): Set<EngagementSyncPart>

    @Binds
    abstract fun xpRepository(impl: DefaultXpRepository): com.learnrun.core.domain.engagement.XpRepository

    // 서버 확정 XP 행 수신(T024).
    @Binds
    @IntoSet
    abstract fun xpAwardSyncPart(part: XpAwardSyncPart): EngagementSyncPart

    // 판정 확정 직후 XP 임시 행(T021).
    @Binds
    @IntoSet
    abstract fun xpAwardWriter(writer: XpAwardWriter): RunFinalizedHook

    @Binds
    abstract fun streakRepository(impl: DefaultStreakRepository): com.learnrun.core.domain.engagement.StreakRepository

    // 주 결과 올리기·받기(T041).
    @Binds
    @IntoSet
    abstract fun streakSyncPart(part: StreakSyncPart): EngagementSyncPart

    // 판정 확정 트랜잭션에서 연속 기록을 바로 갱신한다(T039, FR-007).
    @Binds
    @IntoSet
    abstract fun streakEvaluator(evaluator: StreakEvaluator): RunFinalizedHook

    @Binds
    abstract fun reminderEnvironment(
        impl: com.learnrun.core.data.engagement.reminder.DefaultReminderEnvironment,
    ): com.learnrun.core.data.engagement.reminder.ReminderEnvironment

    @Binds
    abstract fun reminderScheduler(
        impl: com.learnrun.core.data.engagement.reminder.AlarmReminderScheduler,
    ): com.learnrun.core.domain.engagement.ReminderScheduler

    @Binds
    abstract fun notificationSettingsRepository(
        impl: DefaultNotificationSettingsRepository,
    ): com.learnrun.core.domain.engagement.NotificationSettingsRepository

    // 알림 설정 올리기·받기(T067).
    @Binds
    @IntoSet
    abstract fun notificationSettingsSyncPart(part: NotificationSettingsSyncPart): EngagementSyncPart

    // 알람 결과 기록 올리기(T059).
    @Binds
    @IntoSet
    abstract fun reminderLogSyncPart(part: com.learnrun.core.data.engagement.reminder.ReminderLogSyncPart): EngagementSyncPart

    companion object {
        // app의 Application이 install해야 앱이 꺼져 있던 동안 끝난 주를 연다(FR-012).
        @Provides
        @Singleton
        fun engagementStartup(
            databases: UserDatabaseProvider,
            evaluator: StreakEvaluator,
            cleanup: EngagementSessionCleanup,
        ): EngagementStartup = EngagementStartup(databases, evaluator, CoroutineScope(SupervisorJob() + Dispatchers.IO), cleanup)

        // 로그아웃·계정 삭제·세션 거절 때 이 기기 알림 정리(T073).
        @Provides
        @Singleton
        fun engagementSessionCleanup(
            tokens: com.learnrun.core.data.auth.TokenStore,
            scheduler: com.learnrun.core.data.engagement.reminder.AlarmReminderScheduler,
            notifications: com.learnrun.core.data.engagement.reminder.ReminderNotifications,
        ): EngagementSessionCleanup =
            EngagementSessionCleanup(
                tokens.tokens.map { it != null },
                scheduler,
                notifications::cancelShown,
                CoroutineScope(SupervisorJob() + Dispatchers.IO),
            )
    }
}
