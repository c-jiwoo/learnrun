package com.learnrun.core.data.tracking

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.IntervalSummary
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.tracking.RecordSupplement
import com.learnrun.core.domain.tracking.RunPolicyKey
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// T029: run 생성·정책 보충값·첫 세션 행은 한 Room 트랜잭션이다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RunStartWriterTest {
    private lateinit var store: TrackingStore
    private lateinit var writer: RunStartWriter

    private val intervalStart =
        TrackingStarts.stage(
            Goal(Axis.DURATION, durationMs = 30 * 60_000L),
            RunKind.INTERVAL,
            TrackReplaySource.DEFAULT_START,
            TrackingStarts.RUN_ID,
            true,
            TrackingStarts.TARGET_PACE,
            RunMode.PHONE,
            emptyList(),
        )
    private val plan =
        RecordSupplement(
            listOf(
                interval(0, IntervalKind.WARMUP, 300_000),
                interval(1, IntervalKind.FAST, 60_000),
                interval(2, IntervalKind.RECOVERY, 120_000),
            ),
        )

    @Before
    fun setUp() {
        store = TrackingStore()
        writer = RunStartWriter(store.account.databases, store.runs)
    }

    @After
    fun tearDown() = store.close()

    @Test
    fun `인터벌 정책 보충값은 run 생성과 같은 트랜잭션에 저장된다`() =
        runTest {
            val saved =
                writer.start(
                    intervalStart,
                    plan,
                ) { record -> store.session(record.id).copy(policy = RunPolicyKey.INTERVAL, kind = RunKind.INTERVAL) }

            val record = (saved as DomainResult.Success).value
            val run = store.runs.observe(record.id).first()!!
            assertEquals(listOf(0, 1, 2), run.tracking.intervals!!.map { it.index })
            assertEquals(RunKind.INTERVAL, store.writer.active()!!.kind)
        }

    @Test
    fun `인터벌 구성 정보(intervalSummary)도 run 생성과 같이 저장된다`() =
        runTest {
            val summary =
                IntervalSummary(
                    variant = IntervalVariant.DEFAULT,
                    source = IntervalSource.USER_SELECTED,
                    stageTargetPace = TrackingStarts.TARGET_PACE,
                    maxHeartRate = null,
                    maxHeartRateEstimated = null,
                    plannedWorkSegments = 2,
                    finishedWorkSegments = 0,
                    completed = null,
                    fastAverageRatio = null,
                    recoveryAverageRatio = null,
                    judgeable = null,
                    passed = null,
                    adjustmentCount = 0,
                    adjustments = emptyList(),
                    finishSuggestedAt = null,
                    ruleVersion = "interval-1",
                )

            val saved =
                writer.start(
                    intervalStart,
                    plan.copy(intervalSummary = summary),
                ) { record -> store.session(record.id).copy(policy = RunPolicyKey.INTERVAL, kind = RunKind.INTERVAL) }

            val record = (saved as DomainResult.Success).value
            assertEquals(
                summary,
                store.runs
                    .observe(record.id)
                    .first()!!
                    .tracking.intervalSummary,
            )
        }

    @Test
    fun `보충값 저장이 실패하면 run도 세션도 남지 않는다`() =
        runTest {
            store.account.failOn("run_intervals")

            val failed = writer.start(intervalStart, plan) { record -> store.session(record.id) }

            assertTrue((failed as DomainResult.Failure).error is DomainError.Unavailable)
            assertNull(store.runs.observe(TrackingStarts.RUN_ID).first())
            assertNull(store.writer.active())
        }

    @Test
    fun `정책이 보충값을 주지 않으면 run과 세션만 저장한다`() =
        runTest {
            val saved = writer.start(TrackingStarts.maintenance25Min(), null) { record -> store.session(record.id) }

            val record = (saved as DomainResult.Success).value
            assertNull(
                store.runs
                    .observe(record.id)
                    .first()!!
                    .tracking.intervals,
            )
            assertEquals(record.id, store.writer.active()!!.runId)
        }

    @Test
    fun `진행 중 세션이 있으면 새 run을 만들지 않는다`() =
        runTest {
            writer.start(TrackingStarts.maintenance25Min(), null) { record -> store.session(record.id) }

            val second =
                writer.start(
                    TrackingStarts.maintenance25Min(runId = TrackingStore.OTHER_RUN_ID),
                    null,
                ) { record -> store.session(record.id) }

            assertEquals(DomainResult.Failure(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "runSession")), second)
            assertNull(store.runs.observe(TrackingStore.OTHER_RUN_ID).first())
        }

    private fun interval(
        index: Int,
        kind: IntervalKind,
        plannedMs: Long,
    ) = Interval(
        index = index,
        kind = kind,
        plannedMs = plannedMs,
        targetPace = TrackingStarts.TARGET_PACE.takeIf { kind == IntervalKind.FAST },
        targetHeartRateMin = null,
        targetHeartRateMax = null,
        adjusted = false,
        originalTargetPace = null,
        startedAt = null,
        endedAt = null,
        movingMs = null,
        averagePaceSecPerKm = null,
        inRangeTimeRatio = null,
        inHeartRateRangeRatio = null,
        excluded = false,
        excludedReason = null,
    )
}
