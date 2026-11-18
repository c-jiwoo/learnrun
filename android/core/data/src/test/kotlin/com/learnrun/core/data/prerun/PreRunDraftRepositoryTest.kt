package com.learnrun.core.data.prerun

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.prerun.PainArea
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.PreRunMode
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.UUID

/** 준비 초안의 계정별 단일 행, 만료, 화면 이탈·성공 정리 계약을 검증한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PreRunDraftRepositoryTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private lateinit var account: TestAccount
    private lateinit var repository: PreRunDraftRepositoryImpl

    @Before
    fun setUp() {
        account = TestAccount.open()
        repository = PreRunDraftRepositoryImpl(account.databases, clock)
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `같은 사용자의 초안을 다시 저장하면 한 행을 교체한다`() =
        runTest {
            repository.save(draft(id = FIRST_DRAFT_ID, fatigue = 2))

            val result = repository.save(draft(id = SECOND_DRAFT_ID, fatigue = 4))

            assertEquals(DomainResult.Success(Unit), result)
            assertEquals(SECOND_DRAFT_ID, repository.get().getOrNull()?.draftId)
        }

    @Test
    fun `통증 부위 집합은 Room 저장 후 그대로 복원한다`() =
        runTest {
            val painAreas = setOf(PainArea.KNEE, PainArea.CALF)

            repository.save(draft(pain = true, painAreas = painAreas))

            assertEquals(painAreas, repository.get().getOrNull()?.painAreas)
        }

    @Test
    fun `체크인 완료 29분 뒤에는 초안을 유지한다`() =
        runTest {
            repository.save(draft(checkInCompleted = true))
            clock.advance(Duration.ofMinutes(29))

            assertNotNull(repository.get().getOrNull())
        }

    @Test
    fun `체크인 완료 30분을 넘긴 초안은 읽을 때 삭제한다`() =
        runTest {
            repository.save(draft(checkInCompleted = true))
            clock.advance(Duration.ofMinutes(31))

            assertNull(repository.get().getOrNull())
            assertNull(account.db.preRunDraftDao().get(account.userId.toString()))
        }

    @Test
    fun `체크인 완료 정확히 30분 뒤에는 초안을 유지하고 1밀리초를 넘으면 삭제한다`() =
        runTest {
            repository.save(draft(checkInCompleted = true))
            clock.advance(Duration.ofMinutes(30))

            assertNotNull(repository.get().getOrNull())

            clock.advance(Duration.ofMillis(1))

            assertNull(repository.get().getOrNull())
        }

    @Test
    fun `현재 계정과 다른 사용자의 초안은 저장하지 않는다`() =
        runTest {
            val result = repository.save(draft().copy(userId = OTHER_USER_ID))

            assertEquals(
                DomainResult.Failure(DomainError.Validation(ValidationCodes.MISMATCH, "userId")),
                result,
            )
            assertNull(account.db.preRunDraftDao().get(account.userId.toString()))
        }

    @Test
    fun `체크인 전 스테이지 초안은 화면을 떠날 때 삭제한다`() =
        runTest {
            repository.save(draft(checkInCompleted = false))

            repository.discardOnExit()

            assertNull(repository.get().getOrNull())
        }

    @Test
    fun `체크인 전 초안을 떠나도 강풍·GPS 안내 기록은 남기고 답과 선택은 비운다`() =
        runTest {
            val shownAt = clock.now()
            repository.save(draft(checkInCompleted = false).copy(windNoticeShownAt = shownAt, gpsJumpNoticeShownAt = shownAt))

            repository.discardOnExit()

            val kept = requireNotNull(repository.get().getOrNull())
            assertEquals(FIRST_DRAFT_ID, kept.draftId)
            assertEquals(shownAt, kept.windNoticeShownAt)
            assertEquals(shownAt, kept.gpsJumpNoticeShownAt)
            assertNull(kept.selectionKind)
            assertNull(kept.pain)
            assertNull(kept.fatigue)
            assertNull(kept.runMode)
            assertNull(kept.phonePosition)
            assertNull(kept.checkInCompletedAt)
        }

    @Test
    fun `측정 초안도 떠날 때 강풍 안내 기록은 남긴다`() =
        runTest {
            repository.save(draft(mode = PreRunMode.ASSESSMENT, checkInCompleted = false).copy(windNoticeShownAt = clock.now()))

            repository.discardOnExit()

            assertEquals(clock.now(), repository.get().getOrNull()?.windNoticeShownAt)
        }

    @Test
    fun `안내 기록만 남긴 초안은 떠난 뒤 30분이 지나면 읽을 때 삭제한다`() =
        runTest {
            repository.save(draft(checkInCompleted = false).copy(windNoticeShownAt = clock.now()))
            repository.discardOnExit()
            clock.advance(Duration.ofMinutes(30))

            assertNotNull(repository.get().getOrNull())

            clock.advance(Duration.ofMillis(1))

            assertNull(repository.get().getOrNull())
            assertNull(account.db.preRunDraftDao().get(account.userId.toString()))
        }

    @Test
    fun `체크인을 마친 스테이지 초안은 화면을 떠나도 유지한다`() =
        runTest {
            repository.save(draft(checkInCompleted = true))

            repository.discardOnExit()

            assertNotNull(repository.get().getOrNull())
        }

    @Test
    fun `측정 초안은 화면을 떠날 때 삭제한다`() =
        runTest {
            repository.save(draft(mode = PreRunMode.ASSESSMENT, checkInCompleted = false))

            repository.discardOnExit()

            assertNull(repository.get().getOrNull())
        }

    @Test
    fun `출발 또는 워치 전달 성공 뒤 complete를 호출하면 초안을 삭제한다`() =
        runTest {
            repository.save(draft(checkInCompleted = true))

            val result = repository.complete()

            assertEquals(DomainResult.Success(Unit), result)
            assertNull(repository.get().getOrNull())
        }

    private fun draft(
        id: Id = FIRST_DRAFT_ID,
        mode: PreRunMode = PreRunMode.STAGE,
        fatigue: Int = 3,
        checkInCompleted: Boolean = true,
        pain: Boolean? = if (mode == PreRunMode.STAGE) false else null,
        painAreas: Set<PainArea> = emptySet(),
    ): PreRunDraft =
        PreRunDraft(
            userId = account.userId,
            draftId = id,
            mode = mode,
            assessmentType = if (mode == PreRunMode.ASSESSMENT) MeasurementType.FIRST else null,
            selectionKind = if (mode == PreRunMode.STAGE) RunKind.MAINTENANCE else null,
            selectionLowerStage = null,
            pain = pain,
            painAreas = painAreas,
            fatigue = if (mode == PreRunMode.STAGE) fatigue else null,
            checkInCompletedAt = if (checkInCompleted) clock.now() else null,
            runMode = RunMode.PHONE,
            phonePosition = PhonePosition.HAND,
            painNoticeShownAt = null,
            windNoticeShownAt = null,
            gpsJumpNoticeShownAt = null,
            createdAt = clock.now(),
            updatedAt = clock.now(),
        )

    private companion object {
        val FIRST_DRAFT_ID = Id(UUID.fromString("dddddddd-dddd-4ddd-8ddd-000000000001"))
        val SECOND_DRAFT_ID = Id(UUID.fromString("dddddddd-dddd-4ddd-8ddd-000000000002"))
        val OTHER_USER_ID = Id(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000099"))
    }
}
