package com.learnrun.app.di

import com.learnrun.core.domain.engagement.XpReason
import com.learnrun.core.domain.engagement.XpRepository
import com.learnrun.core.domain.records.RecordXpEntry
import com.learnrun.core.domain.records.RecordXpReader
import com.learnrun.core.domain.records.RecordXpReason
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.map

/**
 * 011 기록 상세의 XP 적립 내역에 012 값을 넘긴다(012 FR-011, T086).
 * 011은 값을 계산하지 않고 이 port만 읽는다. feature 모듈끼리는 서로 참조하지 않아 app이 잇는다.
 * 기록 탭 상단의 누적 XP·연속 칸은 홈과 겹쳐 뺐다(2026-11-06).
 */
@Module
@InstallIn(SingletonComponent::class)
object EngagementRecordsModule {
    @Provides
    fun recordXpReader(xp: XpRepository): RecordXpReader =
        RecordXpReader { runId ->
            xp.observeRunAward(runId).map { award ->
                award?.lines?.map { line ->
                    RecordXpEntry(
                        reason =
                            when (line.reason) {
                                XpReason.MAINTENANCE_COMPLETE -> RecordXpReason.MAINTENANCE_COMPLETE
                                XpReason.CHALLENGE_COMPLETE -> RecordXpReason.CHALLENGE_COMPLETE
                                XpReason.CHALLENGE_PASS_BONUS -> RecordXpReason.CHALLENGE_PASS_BONUS
                                XpReason.ASSESSMENT_COMPLETE -> RecordXpReason.ASSESSMENT_COMPLETE
                            },
                        amount = line.amount,
                    )
                }
            }
        }
}
