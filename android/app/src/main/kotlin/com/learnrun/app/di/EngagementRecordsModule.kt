package com.learnrun.app.di

import com.learnrun.core.domain.engagement.StreakRepository
import com.learnrun.core.domain.engagement.StreakSummary
import com.learnrun.core.domain.engagement.XpReason
import com.learnrun.core.domain.engagement.XpRepository
import com.learnrun.core.domain.port.AuthRepository
import com.learnrun.core.domain.port.Session
import com.learnrun.core.domain.records.RecordXpEntry
import com.learnrun.core.domain.records.RecordXpReader
import com.learnrun.core.domain.records.RecordXpReason
import com.learnrun.feature.records.RecordsRewardSource
import com.learnrun.feature.records.RecordsRewards
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/**
 * 011 나의 기록 상단의 누적 XP·연속 기록 자리(011 `RecordsRewardSource`)에 012 값을 넘긴다(012 FR-011, T086).
 * 011은 값을 계산하지 않고 이 port만 읽는다. feature 모듈끼리는 서로 참조하지 않아 app이 잇는다.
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
                                XpReason.INTERVAL_COMPLETE -> RecordXpReason.INTERVAL_COMPLETE
                                XpReason.ASSESSMENT_COMPLETE -> RecordXpReason.ASSESSMENT_COMPLETE
                            },
                        amount = line.amount,
                    )
                }
            }
        }

    @Provides
    fun recordsRewardSource(
        auth: AuthRepository,
        xp: XpRepository,
        streak: StreakRepository,
    ): RecordsRewardSource = RecordsRewardSource { engagementRecordsRewards(auth.observeSession(), xp.observeTotal(), streak.observe()) }
}

/** 로그인한 계정의 누적 XP·현재·최고 연속 기록. 로그아웃이면 null이라 011이 결측으로 보인다. */
internal fun engagementRecordsRewards(
    sessions: Flow<Session?>,
    totals: Flow<Int>,
    streaks: Flow<StreakSummary>,
): Flow<RecordsRewards?> =
    combine(sessions, totals, streaks) { session, total, summary ->
        session?.let { RecordsRewards(it.userId, total, summary.currentStreak, summary.bestStreak) }
    }
