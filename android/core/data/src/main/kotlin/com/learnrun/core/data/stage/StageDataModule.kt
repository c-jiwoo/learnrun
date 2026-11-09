package com.learnrun.core.data.stage

import android.content.Context
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.stage.usecase.ObserveTodayRunPlan
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.DefaultLadderReplacementRule
import com.learnrun.core.domain.stage.DefaultLadderRules
import com.learnrun.core.domain.stage.JourneyRules
import com.learnrun.core.domain.stage.LadderReplacementRule
import com.learnrun.core.domain.stage.LadderRules
import com.learnrun.core.domain.stage.LowerStageSuggestionMarker
import com.learnrun.core.domain.stage.NextJourneyRepository
import com.learnrun.core.domain.stage.NextRunKindReader
import com.learnrun.core.domain.stage.ReassessmentJourneyRepository
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.WeeklyProgressReader
import com.learnrun.core.domain.stage.WeeklyRunGuideRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object StageDataModule {
    @Provides
    @Singleton
    fun lowerStageSuggestionMarker(implementation: LowerStageSuggestionMarkerImpl): LowerStageSuggestionMarker = implementation

    @Provides
    @Singleton
    fun clockTicker(
        @ApplicationContext context: Context,
        clock: Clock,
    ): ClockTicker = ClockTicker(context, clock)

    @Provides
    @Singleton
    fun ladderRules(): LadderRules = DefaultLadderRules()

    // 002 T187: app의 Application이 install해 예전 여정의 목표를 프로필 최종 목표로 한 번 맞춘다.
    @Provides
    @Singleton
    fun journeyGoalProfileReconciler(
        databases: UserDatabaseProvider,
        profiles: ProfileRepository,
    ): JourneyGoalProfileReconciler =
        JourneyGoalProfileReconciler(databases, profiles, CoroutineScope(SupervisorJob() + Dispatchers.IO))

    @Provides
    @Singleton
    fun ladderReplacementRule(): LadderReplacementRule = DefaultLadderReplacementRule()

    @Provides
    @Singleton
    fun stageRuleEngine(rules: LadderRules): StageRuleEngine = StageRuleEngineImpl(rules)

    // 003 첫 여정 추천·대기 제안 갱신이 쓴다. StageRuleEngineImpl 안의 기본 구현과 같은 규칙이다.
    @Provides
    @Singleton
    fun journeyRules(): JourneyRules = DefaultJourneyRules()

    @Provides
    @Singleton
    fun weeklyProgressReader(implementation: WeeklyProgressReaderImpl): WeeklyProgressReader = implementation

    @Provides
    @Singleton
    fun nextRunKindReader(implementation: NextRunKindReaderImpl): NextRunKindReader = implementation

    @Provides
    @Singleton
    fun weeklyRunGuideRepository(implementation: WeeklyRunGuideRepositoryImpl): WeeklyRunGuideRepository = implementation

    @Provides
    @Singleton
    fun todayRunPlanReader(implementation: ObserveTodayRunPlan): TodayRunPlanReader = implementation

    @Provides
    @Singleton
    fun nextJourneyRepository(implementation: StageRepositoryImpl): NextJourneyRepository = implementation

    // 003 재측정 결과 화면이 새 여정 제안을 받아들일 때 부른다(T159).
    @Provides
    @Singleton
    fun reassessmentJourneyRepository(implementation: StageRepositoryImpl): ReassessmentJourneyRepository = implementation
}
