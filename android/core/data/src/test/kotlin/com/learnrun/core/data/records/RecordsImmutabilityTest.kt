package com.learnrun.core.data.records

import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.port.FeedbackRepository
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.records.ManualWeightInput
import com.learnrun.core.domain.records.WeightEntryPoint
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.ZoneId
import java.util.Optional

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RecordsImmutabilityTest {
    @Test fun `SC008 current weight goals stage ladder and timezone never replace saved run values`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.SUNDAY_WATCH_LATE)
            val account = TestAccount.open(RecordsScenarios.OWNER)
            try {
                val clock = RecordsScenarios.clock()
                val ids = SeededIdGenerator(11100)
                val writer = OutboxWriter(ids)
                account.db.seedRecords(fixture)
                val initialStage =
                    requireNotNull(
                        SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 11100, clock, account.userId).stageState,
                    ).toEntity()
                account.db.stageDao().upsertStage(initialStage)
                val original = fixture.foundation.runs.single()
                val before = account.db.runDao().getAggregate(original.id.toString())!!
                assertNotNull(before.toDomain().report?.calories)
                val feedback =
                    Proxy.newProxyInstance(
                        FeedbackRepository::class.java.classLoader,
                        arrayOf(FeedbackRepository::class.java),
                    ) { _, method, _ ->
                        // 상세 진입 때 늦게 생성된 피드백을 다시 받는 일(010 refreshPending)은 피드백 캐시만 채우고 기록 값은 바꾸지 않는다.
                        when (method.name.substringBefore('-')) {
                            "observe" -> flowOf(FeedbackView.Waiting)
                            "refreshPending" -> Unit
                            else -> error("Records must only observe feedback")
                        }
                    } as FeedbackRepository
                val records = RecordsReadRepositoryImpl(account.databases, feedback, Optional.empty())
                val detail = records.observeDetail(original.id).first()!!
                val week = original.start.belongingWeek
                val distances =
                    account.db
                        .recordsDao()
                        .observeWeeklyDistances(account.userId.toString(), week)
                        .first()
                val weight = (fixture.foundation.profile.currentWeightKg ?: 65.0).let { if (it == 80.0) 81.0 else 80.0 }
                assertTrue(
                    WeightRecordRepositoryImpl(account.databases, writer, clock, ids).addManual(
                        ManualWeightInput(clock.now(), clock.zoneId(), weight),
                        WeightEntryPoint.RECORDS,
                    ) is DomainResult.Success,
                )
                assertEquals(
                    weight,
                    account.db
                        .userProfileDao()
                        .get(account.userId.toString())!!
                        .toDomain()
                        .currentWeightKg,
                )
                val profile = ProfileRepositoryImpl(account.databases, writer, clock, ids)
                val changedAxis = if (fixture.foundation.profile.axis == Axis.DISTANCE) Axis.DURATION else Axis.DISTANCE
                assertTrue(profile.patch(ProfilePatch(axis = Patch.Set(changedAxis), goal = Patch.Set(null))) is DomainResult.Success)
                val stage = requireNotNull(account.db.stageDao().getStage(account.userId.toString()))
                account.db.stageDao().upsertStage(
                    stage.copy(currentStageNumber = stage.currentStageNumber + 2, ladderId = ids.newId().toString()),
                )
                assertNotEquals(stage, account.db.stageDao().getStage(account.userId.toString()))
                clock.moveTo(ZoneId.of("America/Los_Angeles"))
                val after = records.observeDetail(original.id).first()!!
                assertEquals(detail, after)
                assertEquals(before, account.db.runDao().getAggregate(original.id.toString()))
                assertEquals(
                    distances,
                    account.db
                        .recordsDao()
                        .observeWeeklyDistances(account.userId.toString(), week)
                        .first(),
                )
                assertEquals(original.start.localDate, after.startConditions.localDate)
                assertEquals(original.start.belongingWeek, after.startConditions.belongingWeek)
            } finally {
                account.close()
            }
        }

    @Test fun `opening a record detail asks feedback to refresh once and keeps showing Room feedback`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.SUNDAY_WATCH_LATE)
            val account = TestAccount.open(RecordsScenarios.OWNER)
            try {
                account.db.seedRecords(fixture)
                val original = fixture.foundation.runs.single()
                val refreshed = mutableListOf<Any?>()
                val feedback =
                    Proxy.newProxyInstance(
                        FeedbackRepository::class.java.classLoader,
                        arrayOf(FeedbackRepository::class.java),
                    ) { _, method, args ->
                        when (method.name.substringBefore('-')) {
                            "observe" -> flowOf(FeedbackView.Waiting)
                            "refreshPending" -> refreshed.add(args?.firstOrNull()).let { Unit }
                            else -> error("Records must only observe feedback")
                        }
                    } as FeedbackRepository
                val records = RecordsReadRepositoryImpl(account.databases, feedback, Optional.empty())

                val collecting = backgroundScope.launch { records.observeDetail(original.id).collect {} }
                // 상세 내용은 Room을 다른 스레드에서 읽으므로 실제 시간으로 기다린다.
                withContext(Dispatchers.Default) {
                    withTimeout(5_000) { while (refreshed.isEmpty()) delay(10) }
                    // 한 구독이 Room 변경마다 다시 부르지 않는지 잠시 더 본다.
                    delay(300)
                }
                collecting.cancel()

                // Id는 value class라 proxy에는 감싼 값이 넘어온다. 문자열로 비교한다.
                assertEquals(listOf(original.id.toString()), refreshed.map { it.toString() })
            } finally {
                account.close()
            }
        }
}
