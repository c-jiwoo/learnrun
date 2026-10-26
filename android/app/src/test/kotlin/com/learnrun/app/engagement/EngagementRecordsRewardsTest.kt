package com.learnrun.app.engagement

import com.learnrun.app.di.engagementRecordsRewards
import com.learnrun.core.domain.engagement.StreakSummary
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.port.Session
import com.learnrun.feature.records.RecordsRewards
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.util.UUID

// T086: 011 나의 기록 상단에 012 누적 XP·현재·최고 연속 기록을 넘긴다. 로그아웃이면 값을 주지 않는다.
class EngagementRecordsRewardsTest {
    private val user = Id(UUID.fromString("11111111-1111-4111-8111-111111111111"))
    private val week = LocalDate.parse("2026-10-19")
    private val streak = StreakSummary(5, 7, 3, 3, week, thisWeekSuccess = true, goalCardPending = false)

    @Test
    fun `로그인한 계정의 누적 XP와 현재 최고 연속 기록을 준다`() =
        runBlocking {
            val rewards =
                engagementRecordsRewards(MutableStateFlow(Session(user, null)), MutableStateFlow(1_240), MutableStateFlow(streak)).first()

            assertEquals(RecordsRewards(user, 1_240, 5, 7), rewards)
        }

    @Test
    fun `로그아웃이면 null이다`() =
        runBlocking {
            assertNull(engagementRecordsRewards(MutableStateFlow(null), MutableStateFlow(0), MutableStateFlow(streak)).first())
        }
}
