package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.prerun.FakeRunSessionController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test

class StartRunPhonePositionDefaultTest {
    private val f = RunModeFixture()
    private val stored = InMemoryProfileRepository(f.profile.userId, f.clock, f.ids)
    private val patches = mutableListOf<ProfilePatch>()
    private val profiles =
        object : ProfileRepository by stored {
            override suspend fun patch(patch: ProfilePatch) = stored.patch(patch).also { patches += patch }
        }
    private val controller = FakeRunSessionController(f.ids)
    private val request =
        PreRunStartRequestFactory()
            .create(
                f.draft.copy(phonePosition = PhonePosition.HAND),
                f.state,
                f.profile,
            ).getOrNull()!!

    @Test fun `출발 성공 후에만 위치와 방식을 기본값으로 저장한다`() =
        runTest {
            assertTrue(patches.isEmpty())
            assertNotNull(StartRun(controller, f.drafts, profiles)(f.draft.draftId, request).getOrNull())
            assertEquals(PhonePosition.HAND, profiles.observe().first().defaultPhonePosition)
            assertEquals(RunMode.PHONE, profiles.observe().first().defaultRunMode)
            assertEquals(1, patches.size)
        }

    @Test fun `출발 실패와 취소는 기본값과 초안을 보존한다`() =
        runTest {
            controller.enqueueStartResult(DomainResult.Failure(DomainError.Offline))
            val start = StartRun(controller, f.drafts, profiles)
            assertTrue(start(f.draft.draftId, request) is DomainResult.Failure)
            val cancelled =
                object : com.learnrun.core.domain.tracking.RunSessionController by controller {
                    override suspend fun start(
                        request: com.learnrun.core.domain.tracking.RunStartRequest,
                    ): DomainResult<com.learnrun.core.domain.model.RunId> = throw CancellationException("test")
                }
            try {
                StartRun(cancelled, f.drafts, profiles)(f.draft.draftId, request)
                fail("취소 전파 필요")
            } catch (error: CancellationException) {
                assertEquals("test", error.message)
            }
            assertTrue(patches.isEmpty())
            assertNotNull(f.drafts.value)
        }

    @Test fun `휴대폰 워치는 기존 휴대폰 위치를 지우지 않는다`() =
        runTest {
            stored.patch(
                ProfilePatch(
                    defaultPhonePosition =
                        com.learnrun.core.domain.port.Patch
                            .Set(PhonePosition.POCKET),
                ),
            )
            val next = request.copy(start = request.start.copy(mode = RunMode.PHONE_WATCH, phonePosition = null))
            StartRun(controller, f.drafts, profiles)(f.draft.draftId, next)
            assertEquals(PhonePosition.POCKET, stored.observe().first().defaultPhonePosition)
            assertEquals(RunMode.PHONE_WATCH, stored.observe().first().defaultRunMode)
        }

    @Test fun `기본값 저장 실패가 성공한 달리기의 재시작을 허용하지 않는다`() =
        runTest {
            val failing =
                object : ProfileRepository by profiles {
                    override suspend fun patch(patch: ProfilePatch) = DomainResult.Failure(DomainError.Offline)
                }
            val start = StartRun(controller, f.drafts, failing)
            assertEquals(DomainError.Offline, start(f.draft.draftId, request).getOrNull()?.profileSaveError)
            assertTrue(start(f.draft.draftId, request) is DomainResult.Failure)
            assertEquals(1, controller.startRequests.size)
        }
}
