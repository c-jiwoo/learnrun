package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.InMemoryStageRepository
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.core.fixtures.watch.FakeWatchPrepSender
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 실제 013 Fake의 envelope 검증을 통과하는 같은 날짜·runId snapshot을 전달한다. */
class SendToWatchTest {
    private val f = RunModeFixture()
    private val stored = InMemoryProfileRepository(f.profile.userId, f.clock, f.ids)
    private val patches = mutableListOf<ProfilePatch>()
    private val profiles =
        object : ProfileRepository by stored {
            override suspend fun patch(patch: ProfilePatch) = stored.patch(patch).also { patches += patch }
        }
    private val sender = FakeWatchPrepSender(f.clock)
    private val starts = mutableListOf<StartRequest>()
    private var prepareError: DomainError? = null
    private var mismatch = false
    private val replacement =
        requireNotNull(TrackingStarts.maintenance25Min(startedAt = f.clock.now(), mode = RunMode.WATCH).startSnapshot)
            .copy(currentStageNumber = 8, selectedStageNumber = 8)
    private val repository = InMemoryStageRepository(f.profile.userId, f.clock, InMemoryRunRepository(f.profile.userId, f.clock, f.ids))
    private val stages =
        object : StageRepository by repository {
            override suspend fun prepareStart(request: StartRequest): DomainResult<RunStartSnapshot> {
                starts += request
                prepareError?.let { return DomainResult.Failure(it) }
                return DomainResult.Success(replacement.copy(runId = if (mismatch) f.ids.newId() else requireNotNull(request.runId)))
            }
        }
    private val input =
        PreRunStartRequestFactory()
            .createForWatch(
                f.draft.copy(runMode = RunMode.WATCH),
                f.state.copy(gps = GpsStatus.PERMISSION_REQUIRED),
                f.profile,
            ).getOrNull()!!
    private val send = SendToWatch(stages, sender, f.drafts, profiles, f.ids)

    @Test fun `폰 GPS 권한 없이 WATCH prepareStart의 교체 snapshot을 그대로 보내고 성공 뒤 정리한다`() =
        runTest {
            val result = send(f.draft.draftId, input).getOrNull()!!
            val sent = sender.calls.single()
            assertEquals(RunMode.WATCH, starts.single().mode)
            assertEquals(result.runId, sent.request.start.runId)
            assertEquals(result.runId, sent.snapshot.runId)
            assertEquals(8, sent.snapshot.selectedStageNumber)
            assertEquals(replacement.targetPace, sent.snapshot.targetPace)
            assertEquals(input.start.checkIn, sent.request.start.checkIn)
            assertNull(sent.request.start.phonePosition)
            assertNull(f.drafts.value)
            assertEquals(RunMode.WATCH, stored.observe().first().defaultRunMode)
            assertEquals(1, patches.size)
            assertTrue(send(f.draft.draftId, input) is DomainResult.Failure)
            assertEquals(1, sender.calls.size)
        }

    @Test fun `전달 실패는 초안 기본값을 보존하고 재시도는 같은 id와 snapshot을 사용한다`() =
        runTest {
            sender.enqueueResult(DomainResult.Failure(DomainError.Offline))
            assertTrue(send(f.draft.draftId, input) is DomainResult.Failure)
            assertNotNull(f.drafts.value)
            assertTrue(patches.isEmpty())
            assertNotNull(send(f.draft.draftId, input).getOrNull())
            assertEquals(1, starts.size)
            assertEquals(
                sender.calls[0]
                    .request.start.runId,
                sender.calls[1]
                    .request.start.runId,
            )
            assertSame(sender.calls[0].snapshot, sender.calls[1].snapshot)
        }

    @Test fun `prepareStart 실패는 보내지 않고 같은 발급 id로 재시도한다`() =
        runTest {
            prepareError = DomainError.Validation("SELECTION_STALE")
            assertTrue(send(f.draft.draftId, input) is DomainResult.Failure)
            assertTrue(sender.calls.isEmpty())
            assertTrue(patches.isEmpty())
            assertNotNull(f.drafts.value)
            prepareError = null
            send(f.draft.draftId, input)
            assertEquals(starts[0].runId, starts[1].runId)
        }

    @Test fun `다른 id의 snapshot과 인터벌 및 측정 요청은 전달하지 않는다`() =
        runTest {
            mismatch = true
            assertTrue(send(f.draft.draftId, input) is DomainResult.Failure)
            assertTrue(sender.calls.isEmpty())
            val factory = PreRunStartRequestFactory()
            assertTrue(
                factory.createForWatch(
                    f.draft.copy(runMode = RunMode.WATCH),
                    f.state.copy(selection = RunSelection(RunSlotKind.INTERVAL)),
                    f.profile,
                ) is DomainResult.Failure,
            )
            assertTrue(
                factory.createForWatch(
                    f.draft.copy(checkInCompletedAt = null, runMode = RunMode.WATCH),
                    f.state,
                    f.profile,
                ) is DomainResult.Failure,
            )
        }

    @Test fun `전송 취소는 기본값을 저장하지 않고 같은 id로 다시 보낼 수 있다`() =
        runTest {
            var cancel = true
            val port =
                object : com.learnrun.core.domain.watch.WatchPrepSender {
                    override suspend fun send(
                        request: com.learnrun.core.domain.tracking.RunStartRequest,
                        snapshot: RunStartSnapshot,
                    ): DomainResult<Unit> {
                        if (cancel) throw CancellationException("test")
                        return sender.send(request, snapshot)
                    }
                }
            val usecase = SendToWatch(stages, port, f.drafts, profiles, f.ids)
            try {
                usecase(f.draft.draftId, input)
                org.junit.jupiter.api.Assertions
                    .fail("취소 전파 필요")
            } catch (error: CancellationException) {
                assertEquals("test", error.message)
            }
            assertTrue(patches.isEmpty())
            assertNotNull(f.drafts.value)
            cancel = false
            assertNotNull(usecase(f.draft.draftId, input).getOrNull())
            assertEquals(1, starts.size)
        }
}
