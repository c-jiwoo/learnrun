package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.prerun.PreRunDraftRepository
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.PreRunMode
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.prerun.FakeRunSessionController
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class StartRunTest {
    private val ids = SeededIdGenerator(5027)
    private val at = Instant.parse("2026-10-22T00:00:00Z")
    private val draft =
        PreRunDraft(
            ids.newId(),
            ids.newId(),
            PreRunMode.STAGE,
            null,
            null,
            null,
            false,
            emptySet(),
            3,
            at,
            null,
            null,
            null,
            null,
            null,
            at,
            at,
        )
    private val repository = DraftRepository(draft)
    private val controller = FakeRunSessionController(ids)
    private val start = StartRun(controller, repository)
    private val request = RunStartRequest(TrackingStarts.maintenance25Min().copy(runId = null))

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun `006이 등록을 확인하는 동안 draft를 유지하고 성공 후에만 삭제한다`() =
        runTest {
            val registration = CompletableDeferred<Unit>()
            val waiting =
                object : RunSessionController by controller {
                    override suspend fun start(request: RunStartRequest): DomainResult<RunId> {
                        registration.await()
                        return controller.start(request)
                    }
                }
            val startWaiting = StartRun(waiting, repository)
            val result = async { startWaiting(draft.draftId, request) }
            runCurrent()
            assertTrue(!result.isCompleted)
            assertEquals(draft, repository.value)

            registration.complete(Unit)

            assertTrue(result.await() is DomainResult.Success)
            assertNull(repository.value)
        }

    @Test
    fun `성공 후에만 draft를 삭제하고 같은 준비는 두 번 시작하지 않는다`() =
        runTest {
            val first = start(draft.draftId, request).getOrNull()!!
            assertNotNull(first.runId)
            assertNull(first.draftCleanupError)
            assertNull(repository.value)
            controller.finish()
            assertNotNull(start(draft.draftId, request).errorOrNull())
            assertEquals(1, controller.startRequests.size)
        }

    @Test
    fun `연속 요청도 한 번만 소비 측에 전달한다`() =
        runTest {
            val results = listOf(async { start(draft.draftId, request) }, async { start(draft.draftId, request) }).awaitAll()
            assertEquals(1, results.count { it is DomainResult.Success })
            assertEquals(1, controller.startRequests.size)
        }

    @Test
    fun `시작 오류는 그대로 반환하고 draft를 보존해 재시도를 허용한다`() =
        runTest {
            for (error in listOf(
                DomainError.Validation("SELECTION_STALE"),
                DomainError.Validation("STAGE_NOT_READY"),
                DomainError.Validation("CHALLENGE_UNAVAILABLE"),
                DomainError.Validation("NOT_ALLOWED", "policy"),
                DomainError.Validation("NOT_ALLOWED", "runSession"),
                DomainError.Validation("FOREGROUND_START_FAILED", "foregroundService"),
                DomainError.Validation("LOCATION_REGISTRATION_FAILED", "location"),
            )) {
                controller.enqueueStartResult(DomainResult.Failure(error))
                assertEquals(error, start(draft.draftId, request).errorOrNull())
                assertEquals(draft, repository.value)
            }
            assertTrue(start(draft.draftId, request) is DomainResult.Success)
        }

    @Test
    fun `draft 삭제 실패가 이미 성공한 시작을 실패나 중복 실행으로 바꾸지 않는다`() =
        runTest {
            repository.completeError = DomainError.Unavailable()
            val result = start(draft.draftId, request).getOrNull()!!
            assertEquals(repository.completeError, result.draftCleanupError)
            controller.finish()
            assertNotNull(start(draft.draftId, request).errorOrNull())
            assertEquals(1, controller.startRequests.size)
        }

    @Test
    fun `현재 준비와 다른 draftId나 만료된 준비는 시작하지 않는다`() =
        runTest {
            assertNotNull(start(ids.newId(), request).errorOrNull())
            repository.value = null
            assertNotNull(start(draft.draftId, request).errorOrNull())
            assertTrue(controller.startRequests.isEmpty())
        }

    private class DraftRepository(
        var value: PreRunDraft?,
    ) : PreRunDraftRepository {
        var completeError: DomainError? = null

        override suspend fun get(): DomainResult<PreRunDraft?> = DomainResult.Success(value)

        override suspend fun save(draft: PreRunDraft): DomainResult<Unit> {
            value = draft
            return DomainResult.Success(Unit)
        }

        override suspend fun discardOnExit(): DomainResult<Unit> = DomainResult.Success(Unit)

        override suspend fun complete(): DomainResult<Unit> {
            completeError?.let { return DomainResult.Failure(it) }
            value = null
            return DomainResult.Success(Unit)
        }
    }
}
