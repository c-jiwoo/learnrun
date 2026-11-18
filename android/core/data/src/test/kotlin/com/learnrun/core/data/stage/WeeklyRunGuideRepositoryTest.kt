package com.learnrun.core.data.stage

import app.cash.turbine.test
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.stage.WeeklyPlanner
import com.learnrun.core.domain.stage.WeeklyRunGuideRepository
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeeklyRunGuideRepositoryTest {
    private lateinit var account: TestAccount
    private lateinit var repository: WeeklyRunGuideRepository
    private val week = LocalDate.of(2026, 10, 19)
    private val now = Instant.parse("2026-10-19T00:00:00Z")
    private val otherUser = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000001"))

    @Before
    fun setUp() {
        account = TestAccount.open()
        repository = WeeklyRunGuideRepositoryImpl(account.databases)
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `없는 주는 null이고 조회만으로 안내를 만들지 않는다`() =
        runTest {
            assertNull(repository.observe(week.plusDays(6)).first())
            assertEquals(emptyList<WeeklyRunGuide>(), repository.observeRange(week, week.plusDays(20)).first())
            assertNull(account.db.weeklyRunGuideDao().get(account.userId.toString(), week))
        }

    @Test
    fun `주 안의 날짜를 월요일로 맞추고 범위 양 끝 주를 포함해 정렬한다`() =
        runTest {
            val first = guide()
            val second = guide(weekStart = week.plusWeeks(1))
            val third = guide(weekStart = week.plusWeeks(2))
            listOf(third, first, second).forEach { assertSuccess(it, repository.merge(it)) }
            repository.merge(guide(weekStart = week.minusWeeks(1)))
            repository.merge(guide(weekStart = week.plusWeeks(3)))

            assertEquals(first, repository.observe(week.plusDays(6)).first())
            assertEquals(
                listOf(first, second, third),
                repository.observeRange(week.plusDays(3), week.plusWeeks(2).plusDays(6)).first(),
            )
            assertEquals(listOf(second), repository.observeRange(week.plusWeeks(1), week.plusWeeks(1)).first())
        }

    @Test
    fun `중복 병합은 합집합이며 최초 빈도 축 배치 시간대를 보존한다`() =
        runTest {
            val first = guide(runIds = setOf(runId(1), runId(2)))
            assertSuccess(first, repository.merge(first))
            val incoming =
                guide(frequency = 5, axis = Axis.DISTANCE, runIds = setOf(runId(2), runId(3), runId(4)))
                    .copy(zoneId = ZoneId.of("America/Los_Angeles"), createdAt = now.plusSeconds(60))
            val expected = first.copy(recognizedRunIds = (1..4).map(::runId).toSet())

            assertSuccess(expected, repository.merge(incoming))
            assertSuccess(expected, repository.merge(incoming))
            assertSuccess(expected, repository.merge(first.copy(recognizedRunIds = emptySet())))
            assertEquals(expected, repository.observe(week).first())
            assertEquals(4, repository.observe(week).first()!!.completedRuns)
        }

    @Test
    fun `지연 run 추가가 단일 주와 범위 관찰에 완료 수와 함께 다시 방출된다`() =
        runTest {
            repository.observe(week.plusDays(2)).test {
                assertNull(awaitItem())
                val first = guide()
                assertSuccess(first, repository.merge(first))
                assertEquals(first, awaitItem())
                repository.observeRange(week, week.plusDays(6)).test {
                    assertEquals(listOf(first), awaitItem())
                    val expected = first.copy(recognizedRunIds = setOf(runId(1), runId(2)))
                    assertSuccess(expected, repository.addRecognizedRuns(week.plusDays(6), expected.recognizedRunIds))
                    val updated = awaitItem().single()
                    assertEquals(expected, updated)
                    assertEquals(2, updated.completedRuns)
                }
                val updated = awaitItem()
                assertEquals(setOf(runId(1), runId(2)), updated!!.recognizedRunIds)
                assertEquals(2, updated.completedRuns)
                assertSuccess(updated, repository.addRecognizedRuns(week, setOf(runId(1))))
                assertSuccess(updated, repository.addRecognizedRuns(week, emptySet()))
            }
        }

    @Test
    fun `같은 DB의 다른 계정과 다른 주의 run은 섞이지 않는다`() =
        runTest {
            val own = guide(runIds = setOf(runId(1)))
            val next = guide(weekStart = week.plusWeeks(1), runIds = setOf(runId(2)))
            val foreign = guide(userId = otherUser, runIds = setOf(runId(3)))
            account.db.weeklyRunGuideDao().merge(foreign.toEntity())
            repository.merge(own)
            repository.merge(next)

            assertEquals(own, repository.observe(week).first())
            assertEquals(listOf(own, next), repository.observeRange(week, week.plusWeeks(1)).first())
            val updated = own.copy(recognizedRunIds = setOf(runId(1), runId(4)))
            assertSuccess(updated, repository.addRecognizedRuns(week, setOf(runId(4))))
            assertEquals(next, repository.observe(week.plusWeeks(1)).first())
            assertEquals(
                foreign,
                account.db
                    .weeklyRunGuideDao()
                    .get(otherUser.toString(), week)!!
                    .toDomain(),
            )
        }

    @Test
    fun `계정 전환과 잠금은 기존 관찰을 새 계정 값으로 바꾼다`() =
        runTest {
            val own = guide(runIds = setOf(runId(1)))
            repository.merge(own)
            repository.observe(week).test {
                assertEquals(own, awaitItem())
                val singleWeek = this
                repository.observeRange(week, week).test {
                    assertEquals(listOf(own), awaitItem())
                    account.databases.open(otherUser)
                    assertNull(singleWeek.awaitItem())
                    assertEquals(emptyList<WeeklyRunGuide>(), awaitItem())
                    val other = guide(userId = otherUser, runIds = setOf(runId(2)))
                    assertSuccess(other, repository.merge(other))
                    assertEquals(other, singleWeek.awaitItem())
                    assertEquals(listOf(other), awaitItem())
                    account.databases.lock()
                    assertNull(singleWeek.awaitItem())
                    assertEquals(emptyList<WeeklyRunGuide>(), awaitItem())
                }
            }
            assertNull(repository.observe(week).first())
            assertEquals(emptyList<WeeklyRunGuide>(), repository.observeRange(week, week).first())
            assertEquals(DomainResult.Failure(DomainError.Unauthenticated), repository.merge(own))
            assertEquals(DomainResult.Failure(DomainError.Unauthenticated), repository.addRecognizedRuns(week, setOf(runId(3))))
        }

    @Test
    fun `다른 계정 안내와 잘못된 주간 설정을 쓰지 않는다`() =
        runTest {
            assertEquals(
                DomainResult.Failure(DomainError.Validation(ValidationCodes.MISMATCH, "userId")),
                repository.merge(guide(userId = otherUser)),
            )
            listOf(
                guide().copy(weekStart = week.plusDays(1)),
                guide().copy(weeklyFrequency = 0),
                guide().copy(axis = Axis.WEIGHT),
                guide().copy(slotKinds = emptyList()),
            ).forEach { invalid -> assertTrue(repository.merge(invalid) is DomainResult.Failure) }
            assertEquals(emptyList<WeeklyRunGuide>(), repository.observeRange(week, week).first())
            assertEquals(
                DomainResult.Failure(DomainError.Conflict(WeeklyRunGuideRepositoryImpl.GUIDE_NOT_FOUND)),
                repository.addRecognizedRuns(week.plusDays(1), setOf(runId(1))),
            )
            assertNull(repository.observe(week).first())
        }

    @Test
    fun `안내 최초 병합 실패는 안내 행과 앞서 넣은 run도 롤백한다`() =
        runTest {
            account.failOn("weekly_run_guide_runs", condition = "NEW.run_id = '${runId(2)}'")
            val incoming = guide(runIds = linkedSetOf(runId(1), runId(2)))

            assertEquals(DomainResult.Failure(DomainError.Unavailable()), repository.merge(incoming))
            assertNull(repository.observe(week).first())
            assertRunRows(0)
            account.clearFailures("weekly_run_guide_runs")
            assertSuccess(incoming, repository.merge(incoming))
        }

    @Test
    fun `기존 안내 병합 후 metadata 쓰기 실패는 run 추가까지 롤백한다`() =
        runTest {
            val first = guide(runIds = setOf(runId(1)))
            repository.merge(first)
            account.failOn("weekly_run_guides", event = "UPDATE")
            val incoming =
                first.copy(
                    recognizedRunIds = setOf(runId(2)),
                    lowerStageSuggestedAt = now.plusSeconds(60),
                    revision = 4,
                    updatedAt = now.plusSeconds(60),
                )

            repository.observe(week).test {
                assertEquals(first, awaitItem())
                assertEquals(DomainResult.Failure(DomainError.Unavailable()), repository.merge(incoming))
                assertEquals(first, repository.observe(week).first())
                assertRunRows(1)
                account.clearFailures("weekly_run_guides", event = "UPDATE")
                val expected = incoming.copy(recognizedRunIds = setOf(runId(1), runId(2)))
                assertSuccess(expected, repository.merge(incoming))
                // 실패한 트랜잭션의 run 집합이나 metadata가 중간 상태로 방출되면 안 된다.
                assertEquals(expected, awaitItem())
            }
        }

    @Test
    fun `여러 run 추가 중 실패하면 기존 집합을 그대로 보존한다`() =
        runTest {
            val first = guide(runIds = setOf(runId(1)))
            repository.merge(first)
            account.failOn("weekly_run_guide_runs", condition = "NEW.run_id = '${runId(3)}'")

            assertEquals(
                DomainResult.Failure(DomainError.Unavailable()),
                repository.addRecognizedRuns(week, linkedSetOf(runId(2), runId(3))),
            )
            assertEquals(first, repository.observe(week).first())
            assertRunRows(1)
        }

    private fun assertRunRows(expected: Int) {
        account.db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM weekly_run_guide_runs").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(expected, cursor.getInt(0))
        }
    }

    private fun assertSuccess(
        expected: WeeklyRunGuide,
        actual: DomainResult<WeeklyRunGuide>,
    ) {
        assertEquals(DomainResult.Success(expected), actual)
        assertEquals(expected.recognizedRunIds.size, actual.getOrNull()!!.completedRuns)
    }

    private fun guide(
        userId: Id = account.userId,
        weekStart: LocalDate = week,
        frequency: Int = 3,
        axis: Axis = Axis.DURATION,
        runIds: Set<Id> = emptySet(),
    ): WeeklyRunGuide =
        WeeklyRunGuide(
            userId = userId,
            weekStart = weekStart,
            zoneId = ZoneId.of("Asia/Seoul"),
            weeklyFrequency = frequency,
            axis = axis,
            slotKinds = WeeklyPlanner().slotKinds(frequency),
            recognizedRunIds = runIds,
            lowerStageSuggestedAt = null,
            createdAt = now,
            revision = 0,
            updatedAt = now,
        )

    private fun runId(index: Int): Id = Id(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-${index.toString().padStart(12, '0')}"))
}
