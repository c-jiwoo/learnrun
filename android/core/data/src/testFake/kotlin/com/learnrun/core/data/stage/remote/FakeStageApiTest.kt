package com.learnrun.core.data.stage.remote

import com.learnrun.core.data.network.FakeFoundationApi
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.dto.FoundationMutationDto
import com.learnrun.core.data.network.dto.RunBatchDto
import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.data.network.dto.toDto
import com.learnrun.core.data.network.dto.toMutationDto
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class FakeStageApiTest {
    private val clock = FixedClock(Instant.parse("2026-10-21T01:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val owner = StageRemoteFixtures.user
    private val foundation = FakeFoundationApi(clock = clock, userId = owner.value)
    private var active: Id? = owner
    private val remotes = mutableMapOf<Id, FoundationApi>(owner to foundation)
    private val api = FakeStageApi({ active }, { remotes[it] }, clock)
    private val sample = SampleRunGenerator.generate(SampleScenario.STAGE_FIRST_JOURNEY_REDUCE, 83, clock, owner)

    private suspend fun seed(stage: Boolean) {
        val state = requireNotNull(foundation.getFoundation().body())
        val result =
            foundation.syncFoundation(
                FoundationMutationDto(
                    UUID.randomUUID(),
                    state.revision,
                    if (stage) sample.stageState?.toDto() else null,
                    emptyList(),
                    sample.measurements.map { it.toDto() },
                    sample.ladderReservations.map { it.toDto() },
                    emptyList(),
                ),
            )
        assertEquals(200, result.code())
    }

    @Test
    fun `ladder duplicates conflicts mutation body pinning and account isolation`() =
        runTest {
            seed(false)
            val item = sample.stageLadders.single().toCreateDto()
            val batch = StageLadderBatchDto(UUID.randomUUID(), listOf(item))
            assertEquals(
                "APPLIED",
                api
                    .syncLadders(batch)
                    .body()
                    ?.results
                    ?.single()
                    ?.status,
            )
            assertEquals(
                "DUPLICATE",
                api
                    .syncLadders(batch)
                    .body()
                    ?.results
                    ?.single()
                    ?.status,
            )
            val changed = item.copy(createdAt = item.createdAt.minusSeconds(1))
            assertEquals(409, api.syncLadders(batch.copy(items = listOf(changed))).code())
            val conflict =
                api
                    .syncLadders(
                        StageLadderBatchDto(UUID.randomUUID(), listOf(changed)),
                    ).body()
                    ?.results
                    ?.single()
            assertEquals("CONFLICT", conflict?.status)
            assertTrue(
                conflict
                    ?.error
                    ?.error
                    ?.details
                    ?.containsKey("server") == true,
            )
            val other = Id(UUID.randomUUID())
            remotes[other] = FakeFoundationApi(clock = clock, userId = other.value)
            active = other
            assertTrue(requireNotNull(api.listLadders().body()).items.isEmpty())
            assertEquals(401, api.forAccount(owner).listLadders().code())
            assertEquals(
                "REJECTED",
                api
                    .syncLadders(batch.copy(mutationId = UUID.randomUUID()))
                    .body()
                    ?.results
                    ?.single()
                    ?.status,
            )
            active = owner
            assertEquals(
                listOf(item),
                api
                    .listLadders()
                    .body()
                    ?.items
                    ?.map { it.toCreateDto() },
            )
        }

    @Test
    fun `stage-1_x creation and a journey that skips the journey index are rule violations`() =
        runTest {
            seed(false)
            val journey = sample.stageLadders.single().toCreateDto()
            assertEquals(1, journey.journeyIndex)
            val legacy =
                StageRemoteFixtures.ladder().copy(
                    ladderReservationId = journey.ladderReservationId,
                    basisMeasurementId = journey.basisMeasurementId,
                )
            val skipped = journey.copy(journeyIndex = 2, previousLadderId = UUID.randomUUID())
            for (item in listOf(legacy, skipped)) {
                val result =
                    api
                        .syncLadders(StageLadderBatchDto(UUID.randomUUID(), listOf(item)))
                        .body()
                        ?.results
                        ?.single()
                assertEquals("REJECTED", result?.status)
                assertEquals("STAGE_RULE_VIOLATION", result?.error?.error?.code)
            }
            assertEquals(
                "APPLIED",
                api
                    .syncLadders(StageLadderBatchDto(UUID.randomUUID(), listOf(journey)))
                    .body()
                    ?.results
                    ?.single()
                    ?.status,
            )
            assertEquals(listOf(journey), requireNotNull(api.listLadders().body()).items.map { it.toCreateDto() })
        }

    @Test
    fun `missing remote run retries same outer id then unions without replacing first settings`() =
        runTest {
            seed(true)
            val fixture =
                com.learnrun.core.data.db.RunFixtures
                    .fullRun()
            val first =
                fixture.copy(
                    userId = owner,
                    judgement = fixture.judgement.copy(status = JudgementStatus.NOT_APPLICABLE),
                )
            val secondId = Id(UUID.randomUUID())
            val secondRun = first.copy(id = secondId, start = first.start.copy(runId = secondId))
            val week = first.start.belongingWeek
            val guide = StageRemoteFixtures.guide(listOf(first.id.value)).copy(weekStart = week)
            val batch = WeeklyRunGuideBatchDto(UUID.randomUUID(), listOf(guide))
            val missing =
                api
                    .syncWeeklyGuides(batch)
                    .body()
                    ?.results
                    ?.single()
            assertEquals("REJECTED", missing?.status)
            assertEquals("RUN_NOT_SYNCED", missing?.error?.error?.code)
            assertEquals(409, api.syncWeeklyGuides(batch.copy(items = listOf(guide.copy(recognizedRunIds = emptyList())))).code())

            suspend fun upload(run: com.learnrun.core.domain.model.run.RunRecord) {
                for (section in listOf(RunSection.START, RunSection.TRACKING, RunSection.JUDGEMENT)) {
                    val response = foundation.syncRuns(RunBatchDto.of(listOf(run.toMutationDto(section, UUID.randomUUID(), 0))))
                    assertEquals(
                        "APPLIED",
                        response
                            .body()
                            ?.results
                            ?.single()
                            ?.status,
                    )
                }
            }
            upload(first)
            val accepted =
                api
                    .syncWeeklyGuides(batch)
                    .body()
                    ?.results
                    ?.single()
            assertEquals("APPLIED", accepted?.status)
            assertEquals(batch.mutationId, accepted?.mutationId)
            assertEquals(
                UUID.nameUUIDFromBytes("weekly-run-guide:${owner.value}:$week".toByteArray(Charsets.UTF_8)),
                accepted?.entityId,
            )
            assertEquals(
                "DUPLICATE",
                api
                    .syncWeeklyGuides(batch)
                    .body()
                    ?.results
                    ?.single()
                    ?.status,
            )
            upload(secondRun)
            val differentSettings =
                guide.copy(
                    zoneId = "UTC",
                    weeklyFrequency = 2,
                    axis = "DISTANCE",
                    slotKinds = listOf("MAINTENANCE", "CHALLENGE"),
                    recognizedRunIds = listOf(secondRun.id.value),
                )
            assertEquals(
                "APPLIED",
                api
                    .syncWeeklyGuides(WeeklyRunGuideBatchDto(UUID.randomUUID(), listOf(differentSettings)))
                    .body()
                    ?.results
                    ?.single()
                    ?.status,
            )
            val restored = requireNotNull(api.listWeeklyGuides(week, week).body()).items.single()
            assertEquals(guide.weeklyFrequency, restored.weeklyFrequency)
            assertEquals(guide.zoneId, restored.zoneId)
            assertEquals(guide.axis, restored.axis)
            assertEquals(guide.slotKinds, restored.slotKinds)
            assertEquals(setOf(first.id.value, secondRun.id.value), restored.recognizedRunIds.toSet())
            assertEquals(2, restored.completedRuns)
        }

    @Test
    fun `account change during suspended reference lookup does not write captured account`() =
        runTest {
            seed(false)
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            remotes[owner] =
                object : FoundationApi by foundation {
                    override suspend fun getFoundation(): retrofit2.Response<com.learnrun.core.data.network.dto.FoundationStateDto> {
                        entered.complete(Unit)
                        release.await()
                        return foundation.getFoundation()
                    }
                }
            val item = sample.stageLadders.single().toCreateDto()
            val pending = async { api.forAccount(owner).syncLadders(StageLadderBatchDto(UUID.randomUUID(), listOf(item))) }
            entered.await()
            active = Id(UUID.randomUUID())
            release.complete(Unit)
            assertEquals(401, pending.await().code())
            active = owner
            assertTrue(requireNotNull(api.listLadders().body()).items.isEmpty())
        }
}
