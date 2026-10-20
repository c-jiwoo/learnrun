package com.learnrun.core.data.stage

import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.stage.DefaultLadderRules
import com.learnrun.core.domain.stage.LadderRules
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object StageDataModule {
    @Provides
    @Singleton
    fun ladderRules(): LadderRules = DefaultLadderRules()

    @Provides
    @Singleton
    fun stageRuleEngine(rules: LadderRules): StageRuleEngine = StageRuleEngineImpl(rules)
}
