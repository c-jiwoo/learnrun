package com.learnrun.auth

import java.util.UUID

/** 인증된 요청의 principal. me 경로는 이 userId 계정에만 접근한다. */
data class AuthenticatedUser(
    val userId: UUID,
    val sessionId: UUID,
)
