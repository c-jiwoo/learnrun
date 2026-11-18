package com.learnrun.core.data.auth

import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.apiCall
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.port.NicknameAvailability
import com.learnrun.core.domain.port.NicknameChecker
import javax.inject.Inject

/** 서버 `GET /nicknames/availability`로 닉네임 중복을 확인한다(019 FR-003). 로그인했으면 토큰을 붙여 내 닉네임은 쓸 수 있다고 받고, 결과는 저장하지 않는다. */
class NicknameCheckerImpl
    @Inject
    constructor(
        private val api: FoundationApi,
    ) : NicknameChecker {
        override suspend fun check(nickname: String): DomainResult<NicknameAvailability> =
            apiCall { api.getNicknameAvailability(nickname) }.map { dto ->
                when {
                    dto.available -> NicknameAvailability.AVAILABLE
                    dto.reason == REASON_TAKEN -> NicknameAvailability.TAKEN
                    else -> NicknameAvailability.INVALID
                }
            }

        private companion object {
            const val REASON_TAKEN = "TAKEN"
        }
    }
