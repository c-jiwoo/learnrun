package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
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
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class PreRunDraftSessionTest {
    private val clock = FixedClock(Instant.parse("2026-10-22T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val ids = SeededIdGenerator(5023)
    private val owner = ids.newId()
    private val repository = Repository()

    private fun session() = PreRunDraftSession(owner, PreRunRoute.stage(), repository, clock, ids)

    @Test fun `저장소 조회 사이에 만료되면 실패한 준비를 새 체크인으로 복구한다`() =
        runTest {
            val session = session()
            session.open()
            session.pain(false)
            session.fatigue(2)
            session.confirm()
            clock.advance(Duration.ofMinutes(30))
            val result =
                session.useDraft<Unit> {
                    clock.advance(Duration.ofMillis(1))
                    DomainResult.Failure(DomainError.Validation("REQUIRED", "draftId"))
                }
            assertEquals(DomainResult.Failure(DomainError.Validation("CHECK_IN_EXPIRED", "checkIn")), result)
            assertNull(session.draft.value!!.pain)
        }

    @Test fun `만료된 초안은 소비 전에 체크인만 초기화하고 선택은 유지한다`() =
        runTest {
            val session = session()
            session.open()
            session.select(RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(2)))
            session.phonePosition(PhonePosition.ARMBAND)
            session.pain(false)
            session.fatigue(2)
            session.confirm()
            val old = session.draft.value!!
            clock.advance(Duration.ofMinutes(31))
            var calls = 0
            val result =
                session.useDraft {
                    calls++
                    DomainResult.Success(Unit)
                }
            assertEquals(DomainResult.Failure(DomainError.Validation("CHECK_IN_EXPIRED", "checkIn")), result)
            assertEquals(0, calls)
            val fresh = session.draft.value!!
            assertTrue(old.draftId != fresh.draftId)
            assertNull(fresh.pain)
            assertNull(fresh.fatigue)
            assertNull(fresh.checkInCompletedAt)
            assertEquals(old.selectionKind, fresh.selectionKind)
            assertEquals(old.selectionLowerStage, fresh.selectionLowerStage)
            assertEquals(PhonePosition.ARMBAND, fresh.phonePosition)
        }

    @Test fun `30분 경계는 유지하고 초과 후 다음만 눌러 기존 답을 되살리지 않는다`() =
        runTest {
            val session = session()
            session.open()
            session.runMode(RunMode.PHONE_WATCH)
            session.pain(false)
            session.fatigue(2)
            session.confirm()
            clock.advance(Duration.ofMinutes(30))
            assertTrue(session.useDraft { DomainResult.Success(Unit) } is DomainResult.Success)
            clock.advance(Duration.ofMillis(1))
            assertEquals(DomainResult.Failure(DomainError.Validation("CHECK_IN_EXPIRED", "checkIn")), session.confirm())
            assertNull(session.draft.value!!.pain)
            assertEquals(RunMode.PHONE_WATCH, session.draft.value!!.runMode)
        }

    @Test fun `만료 초기화 저장 실패는 기존 화면을 유지하고 소비하지 않는다`() =
        runTest {
            val session = session()
            session.open()
            session.pain(false)
            session.fatigue(2)
            session.confirm()
            val old = session.draft.value
            clock.advance(Duration.ofMinutes(31))
            repository.fail = true
            var calls = 0
            assertTrue(
                session.useDraft {
                    calls++
                    DomainResult.Success(Unit)
                } is DomainResult.Failure,
            )
            assertEquals(old, session.draft.value)
            assertEquals(0, calls)
            repository.fail = false
            assertEquals(
                DomainResult.Failure(DomainError.Validation("CHECK_IN_EXPIRED", "checkIn")),
                session.useDraft {
                    calls++
                    DomainResult.Success(Unit)
                },
            )
            assertEquals(0, calls)
            assertNull(session.draft.value!!.checkInCompletedAt)
        }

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
            // 선택은 홈에서 넘겨받은 값이라 같은 진입 경로로 다시 열어야 유지된다(2026-11-06).
            val first = PreRunDraftSession(owner, PreRunRoute.stage(lowerStage = 5), repository, clock, ids)
            first.open()
            first.pain(true)
            first.fatigue(2)
            first.confirm()
            assertEquals(5, first.draft.value?.selectionLowerStage)
            val second = PreRunDraftSession(owner, PreRunRoute.stage(lowerStage = 5), repository, clock, ids)
            second.open()
            assertEquals(first.draft.value, second.draft.value)
            assertEquals(false, second.confirm().getOrNull())
        }

    @Test
    fun `홈에서 고른 기록 도전으로 들어오면 남은 선택보다 그 도전을 먼저 저장한다`() =
        runTest {
            val first = session()
            first.open()
            first.pain(false)
            first.select(RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(3)))

            val fromHome = PreRunDraftSession(owner, PreRunRoute.stage(challengeTarget = 8), repository, clock, ids)
            fromHome.open()

            val draft = fromHome.draft.value!!
            assertEquals(RunKind.CHALLENGE, draft.selectionKind)
            assertNull(draft.selectionLowerStage)
            assertEquals(8, draft.selectionChallengeTarget)
            // 체크인 답은 그대로 둔다.
            assertEquals(false, draft.pain)
            assertEquals(draft, repository.value)
        }

    @Test
    fun `홈에서 고른 지난 단계로 들어오면 그 단계 기록 유지로 연다`() =
        runTest {
            PreRunDraftSession(owner, PreRunRoute.stage(challengeTarget = 8), repository, clock, ids).open()

            val fromHome = PreRunDraftSession(owner, PreRunRoute.stage(lowerStage = 3), repository, clock, ids)
            fromHome.open()

            val draft = fromHome.draft.value!!
            assertEquals(RunKind.MAINTENANCE, draft.selectionKind)
            assertEquals(3, draft.selectionLowerStage)
            assertNull(draft.selectionChallengeTarget)
        }

    // S15P31E104-594: 홈의 현재 스테이지 시트에서 들어오면 남은 도전 초안이 있어도 현재 스테이지 기록 유지로 연다.
    @Test
    fun `현재 스테이지 기록 유지로 들어오면 남은 도전 초안을 기록 유지로 바꾼다`() =
        runTest {
            PreRunDraftSession(owner, PreRunRoute.stage(challengeTarget = 8), repository, clock, ids).open()

            val fromSheet = PreRunDraftSession(owner, PreRunRoute.stage(currentMaintenance = true), repository, clock, ids)
            fromSheet.open()

            val draft = fromSheet.draft.value!!
            assertEquals(RunKind.MAINTENANCE, draft.selectionKind)
            assertNull(draft.selectionLowerStage)
            assertNull(draft.selectionChallengeTarget)
        }

    @Test
    fun `단계 없이 들어오면 예전에 고른 지난 단계도 남기지 않는다`() =
        runTest {
            PreRunDraftSession(owner, PreRunRoute.stage(lowerStage = 3), repository, clock, ids).open()

            val session = session()
            session.open()

            assertNull(session.draft.value?.selectionKind)
            assertNull(session.draft.value?.selectionLowerStage)
        }

    @Test
    fun `넘겨받은 도전을 기록 유지로 바꾸면 도전 단계도 지운다`() =
        runTest {
            val session = PreRunDraftSession(owner, PreRunRoute.stage(challengeTarget = 8), repository, clock, ids)
            session.open()

            session.select(RunSelection(RunSlotKind.MAINTENANCE))

            assertEquals(RunKind.MAINTENANCE, session.draft.value?.selectionKind)
            assertNull(session.draft.value?.selectionChallengeTarget)
        }

    @Test
    fun `도전 단계 없이 들어오면 예전에 홈에서 고른 도전은 남기지 않는다`() =
        runTest {
            PreRunDraftSession(owner, PreRunRoute.stage(challengeTarget = 8), repository, clock, ids).open()

            val session = session()
            session.open()

            assertNull(session.draft.value?.selectionKind)
            assertNull(session.draft.value?.selectionChallengeTarget)
        }

    @Test
    fun `무효가 된 높은 도전 선택은 같은 도전 단계일 때만 지운다`() =
        runTest {
            val session = PreRunDraftSession(owner, PreRunRoute.stage(challengeTarget = 8), repository, clock, ids)
            session.open()

            session.clearInvalidSelection(RunSelection.challenge(7))
            assertEquals(8, session.draft.value?.selectionChallengeTarget)
            session.clearInvalidSelection(RunSelection.challenge(8))
            assertNull(session.draft.value?.selectionKind)
            assertNull(session.draft.value?.selectionChallengeTarget)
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
