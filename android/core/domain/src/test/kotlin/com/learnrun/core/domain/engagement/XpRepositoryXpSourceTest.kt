package com.learnrun.core.domain.engagement

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.report.slot.XpBadge
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

// T018: 009 결과 화면 XP 자리는 XpSource로 받는다. 적립이 있으면 금액, 없으면 null이라 009가 자리를 그리지 않는다(US1-4).
class XpRepositoryXpSourceTest {
    private val runId = Id(UUID.fromString("33333333-3333-4333-8333-333333333333"))
    private val awards = MutableStateFlow<Map<Id, XpAward>>(emptyMap())
    private val source = XpRepositoryXpSource(FakeXpRepository(awards))

    @Test
    fun `적립 행이 있으면 금액을 배지로 내보낸다`() =
        runTest {
            awards.value = mapOf(runId to award(20))

            assertEquals(XpBadge(20), source.observe(runId).first())
        }

    @Test
    fun `적립 행이 없으면 null이다`() =
        runTest {
            assertNull(source.observe(runId).first())
        }

    private fun award(amount: Int) =
        XpAward(
            id = Id(UUID.randomUUID()),
            userId = Id(UUID.randomUUID()),
            runId = runId,
            runKind = RunKind.CHALLENGE,
            lines = listOf(XpLine(XpReason.CHALLENGE_COMPLETE, 10), XpLine(XpReason.CHALLENGE_PASS_BONUS, 10)),
            amount = amount,
            belongingWeek = LocalDate.parse("2026-10-19"),
            ruleVersion = "1.0.0",
            earnedAt = Instant.parse("2026-10-22T03:00:00Z"),
            source = XpAwardSource.PROVISIONAL,
        )

    private class FakeXpRepository(
        private val awards: MutableStateFlow<Map<Id, XpAward>>,
    ) : XpRepository {
        override fun observeRunAward(runId: Id): Flow<XpAward?> = awards.map { it[runId] }

        override fun observeTotal(): Flow<Int> = awards.map { map -> map.values.sumOf { it.amount } }

        override fun observeAwards(week: LocalDate?): Flow<List<XpAward>> = flowOf(awards.value.values.toList())
    }
}
