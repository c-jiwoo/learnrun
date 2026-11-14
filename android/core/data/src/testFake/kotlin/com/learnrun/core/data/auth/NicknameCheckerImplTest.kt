package com.learnrun.core.data.auth

import com.learnrun.core.data.network.FakeFoundationApi
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.port.NicknameAvailability
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class NicknameCheckerImplTest {
    private val api = FakeFoundationApi()
    private val checker = NicknameCheckerImpl(api)

    @Test
    fun `겹치지 않으면 AVAILABLE, 대소문자만 달라도 겹치면 TAKEN, 규칙 밖이면 INVALID`() =
        runTest {
            api.takeNicknames("Runner01")

            assertEquals(DomainResult.Success(NicknameAvailability.AVAILABLE), checker.check("새러너"))
            assertEquals(DomainResult.Success(NicknameAvailability.TAKEN), checker.check("RUNNER01"))
            assertEquals(DomainResult.Success(NicknameAvailability.TAKEN), checker.check(FakeFoundationApi.TAKEN_DEMO_NICKNAME))
            assertEquals(DomainResult.Success(NicknameAvailability.INVALID), checker.check("러너!"))
        }

    @Test
    fun `요청 한도에 걸리면 실패로 돌려준다`() =
        runTest {
            api.failNext(FakeFoundationApi.Endpoint.GET_NICKNAME_AVAILABILITY, FakeFoundationApi.Failure.Http(429, "RATE_LIMITED"))

            val result = checker.check("새러너")

            assertEquals(true, (result as DomainResult.Failure).error is DomainError.Unavailable)
        }
}
