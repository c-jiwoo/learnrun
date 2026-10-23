package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.prerun.PainArea
import com.learnrun.core.domain.prerun.PreRunDraftRepository
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.PreRunMode
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.feature.prerun.PreRunRoute
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

class PreRunDraftSessionTest {
    private val clock = FixedClock(Instant.parse("2026-10-22T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val ids = SeededIdGenerator(5023)
    private val owner = ids.newId()
    private val repository = Repository()

    private fun session() = PreRunDraftSession(owner, PreRunRoute.stage(), repository, clock, ids)

    @Test
    fun `GPS 안내는 저장 성공 뒤 초안당 한 번만 표시하고 저장 실패는 재시도한다`() =
        runTest {
            val first = session()
            first.open()
            repository.fail = true
            assertTrue(first.markGpsJumpNotice() is DomainResult.Failure)
            assertNull(first.draft.value?.gpsJumpNoticeShownAt)
            repository.fail = false
            assertEquals(true, first.markGpsJumpNotice().getOrNull())
            assertEquals(false, first.markGpsJumpNotice().getOrNull())
            val next = session()
            next.open()
            assertEquals(false, next.markGpsJumpNotice().getOrNull())
        }

    @Test
    fun `피로도 미응답은 확인을 막고 부위는 복수 선택하며 통증 없음으로 바꾸면 비운다`() =
        runTest {
            val session = session()
            session.open()
            session.pain(true)
            assertTrue(session.confirm() is DomainResult.Failure)
            session.fatigue(3)
            session.toggleArea(PainArea.KNEE)
            session.toggleArea(PainArea.CALF)
            assertEquals(setOf(PainArea.KNEE, PainArea.CALF), session.draft.value?.painAreas)
            assertEquals(true, session.confirm().getOrNull())
            assertEquals(false, session.confirm().getOrNull())
            session.pain(false)
            assertEquals(emptySet<PainArea>(), session.draft.value?.painAreas)
        }

    @Test
    fun `새 화면에서도 체크인과 선택과 안내 노출 여부를 복원한다`() =
        runTest {
            val first = session()
            first.open()
            first.pain(true)
            first.fatigue(2)
            first.select(RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(5)))
            first.confirm()
            val second = session()
            second.open()
            assertEquals(first.draft.value, second.draft.value)
            assertEquals(false, second.confirm().getOrNull())
        }

    @Test
    fun `저장 실패는 화면 값을 바꾸지 않고 오류를 반환한다`() =
        runTest {
            val session = session()
            session.open()
            repository.fail = true
            assertTrue(session.pain(true) is DomainResult.Failure)
            assertNull(session.draft.value?.pain)
        }

    @Test
    fun `완료 전 이탈은 초안을 버리고 완료 후 이탈은 같은 세션에서도 저장값을 다시 읽는다`() =
        runTest {
            val session = session()
            session.open()
            val firstId = session.draft.value?.draftId
            session.pain(true)
            session.leave()
            assertNull(repository.value)
            assertNull(session.draft.value)
            session.open()
            assertTrue(firstId != session.draft.value?.draftId)
            session.pain(false)
            session.fatigue(2)
            session.confirm()
            val completed = session.draft.value
            session.leave()
            session.open()
            assertEquals(completed, session.draft.value)
        }

    @Test
    fun `오래된 무효 선택 알림은 이후에 고른 다른 단계를 지우지 않는다`() =
        runTest {
            val session = session()
            session.open()
            val old = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(4))
            val next = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(5))
            session.select(next)
            session.clearInvalidSelection(old)
            assertEquals(5, session.draft.value?.selectionLowerStage)
            session.clearInvalidSelection(next)
            assertNull(session.draft.value?.selectionKind)
        }

    @Test
    fun `답을 고르기만 하면 체크인 완료가 아니고 확인 뒤 다시 고치면 완료를 지운다`() =
        runTest {
            val session = session()
            session.open()
            session.pain(true)
            session.fatigue(3)
            assertNull(session.draft.value?.checkInCompletedAt)
            assertEquals(true, session.confirm().getOrNull())
            assertEquals(clock.now(), session.draft.value?.checkInCompletedAt)
            session.fatigue(4)
            assertNull(session.draft.value?.checkInCompletedAt)
            // 같은 초안의 통증 안내는 이미 보여 줬으니 다시 확인해도 띄우지 않는다.
            assertEquals(false, session.confirm().getOrNull())
            assertEquals(clock.now(), session.draft.value?.checkInCompletedAt)
        }

    private class Repository : PreRunDraftRepository {
        var value: PreRunDraft? = null
        var fail = false

        override suspend fun get(): DomainResult<PreRunDraft?> = DomainResult.Success(value)

        override suspend fun save(draft: PreRunDraft): DomainResult<Unit> {
            if (fail) {
                return DomainResult.Failure(
                    com.learnrun.core.domain.common.DomainError
                        .Unavailable(),
                )
            }
            value = draft
            return DomainResult.Success(Unit)
        }

        override suspend fun discardOnExit(): DomainResult<Unit> {
            if (value?.mode == PreRunMode.ASSESSMENT || value?.checkInCompletedAt == null) value = null
            return DomainResult.Success(Unit)
        }

        override suspend fun complete(): DomainResult<Unit> = DomainResult.Success(Unit)
    }
}
