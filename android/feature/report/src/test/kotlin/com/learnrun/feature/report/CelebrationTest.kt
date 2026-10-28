package com.learnrun.feature.report

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.fixtures.report.ReportGoldenSamples
import com.learnrun.core.fixtures.report.ReportStarts
import com.learnrun.feature.report.navigation.ReportEntry
import com.learnrun.feature.report.usecase.Celebration
import com.learnrun.feature.report.usecase.ComparisonPhrase
import com.learnrun.feature.report.usecase.CumulativeDistanceCard
import com.learnrun.feature.report.usecase.DistanceMilestoneRepository
import com.learnrun.feature.report.usecase.MilestoneCelebration
import com.learnrun.feature.report.usecase.MilestoneForRun
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

// T029: 비교 대상 축하는 011 누적 거리 이정표의 celebratedAt이 null인 행만 종료 직후 한 번 보인다(research 10절, 011 android-records.md).
class CelebrationTest {
    private val runId: RunId = ReportStarts.RUN_ID
    private val now: Instant = ReportGoldenSamples.CLOCK_INSTANT
    private val milestones = FakeDistanceMilestoneRepository(now)
    private val celebration = MilestoneCelebration(milestones)

    private fun milestone(
        key: String,
        meters: Double,
        celebratedAt: Instant? = null,
    ) = MilestoneForRun(targetKey = key, targetName = key, distanceMeters = meters, celebratedAt = celebratedAt)

    @Test
    fun `축하하지 않은 이정표가 있으면 종료 직후 하나를 보이고 모두 축하 처리한다`() =
        runTest {
            milestones.put(
                runId,
                milestone("han-river-bridge", 1_000.0),
                milestone("namsan", 10_000.0),
                milestone("marathon", 42_195.0, celebratedAt = now.minusSeconds(86_400)),
            )

            val shown = celebration.find(runId, ReportEntry.FINISH)

            // 이미 축하한 대상은 빼고 가장 먼 대상을 보인다.
            assertEquals(Celebration(milestone("namsan", 10_000.0), listOf("han-river-bridge", "namsan")), shown)
            assertTrue(milestones.marked.isEmpty())

            assertEquals(DomainResult.Success(Unit), celebration.markShown(runId, shown!!))

            // 보여 주지 않은 대상도 같이 표시해 다시 뜨지 않게 한다.
            assertEquals(listOf(runId to "han-river-bridge", runId to "namsan"), milestones.marked)
        }

    @Test
    fun `한 번 축하한 뒤 다시 열면 축하가 없다`() =
        runTest {
            milestones.put(runId, milestone("namsan", 10_000.0))
            celebration.markShown(runId, celebration.find(runId, ReportEntry.FINISH)!!)

            assertNull(celebration.find(runId, ReportEntry.FINISH))
            assertNull(celebration.find(runId, ReportEntry.NOTIFICATION))
            assertEquals(1, milestones.marked.size)
        }

    @Test
    fun `기록 목록에서 다시 연 결과는 축하하지 않는다`() =
        runTest {
            milestones.put(runId, milestone("namsan", 10_000.0))

            assertNull(celebration.find(runId, ReportEntry.RECORDS))
            assertTrue(milestones.marked.isEmpty())
        }

    @Test
    fun `이미 모두 축하했거나 이정표가 없으면 축하가 없다`() =
        runTest {
            assertNull(celebration.find(runId, ReportEntry.FINISH))

            milestones.put(runId, milestone("namsan", 10_000.0, celebratedAt = now))
            assertNull(celebration.find(runId, ReportEntry.FINISH))
            assertTrue(milestones.marked.isEmpty())
        }

    @Test
    fun `워치만 기록은 결과 알림으로 처음 열 때 축하한다`() =
        runTest {
            milestones.put(runId, milestone("namsan", 10_000.0))

            assertEquals(milestone("namsan", 10_000.0), celebration.find(runId, ReportEntry.NOTIFICATION)!!.shown)
        }

    @Test
    fun `축하 처리 실패는 그대로 돌려준다`() =
        runTest {
            milestones.put(runId, milestone("namsan", 10_000.0))
            milestones.failure = DomainError.Offline

            val result = celebration.markShown(runId, celebration.find(runId, ReportEntry.FINISH)!!)

            assertEquals(DomainResult.Failure(DomainError.Offline), result)
        }
}

/** 011 `DistanceMilestoneRepository` fake. [markCelebrated]는 null인 행에만 시각을 채운다(011 data-model 2절). */
private class FakeDistanceMilestoneRepository(
    private val now: Instant,
) : DistanceMilestoneRepository {
    private val rows = MutableStateFlow<Map<RunId, List<MilestoneForRun>>>(emptyMap())
    val marked = mutableListOf<Pair<RunId, String>>()
    var failure: DomainError? = null

    fun put(
        runId: RunId,
        vararg milestones: MilestoneForRun,
    ) {
        rows.value = rows.value + (runId to milestones.toList())
    }

    override fun observeForRun(runId: RunId): Flow<List<MilestoneForRun>> = rows.map { it[runId].orEmpty() }

    override suspend fun markCelebrated(
        runId: RunId,
        targetKey: String,
    ): DomainResult<Unit> {
        failure?.let { return DomainResult.Failure(it) }
        marked += runId to targetKey
        rows.value =
            rows.value + (
                runId to
                    rows.value[runId].orEmpty().map {
                        if (it.targetKey == targetKey && it.celebratedAt == null) it.copy(celebratedAt = now) else it
                    }
            )
        return DomainResult.Success(Unit)
    }

    override fun observeCumulative(): Flow<CumulativeDistanceCard> =
        flowOf(CumulativeDistanceCard(totalMeters = 0.0, phrases = emptyList(), emptyGuide = true))

    override fun phrasesFor(
        totalMeters: Double,
        previousFirstKey: String?,
    ): List<ComparisonPhrase> = emptyList()
}
