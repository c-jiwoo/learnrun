package com.learnrun.auth

import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

data class RefreshRequest(
    val refreshToken: String,
) {
    override fun toString(): String = "RefreshRequest(refreshToken=***)"
}

@RestController
@RequestMapping("/api/v1/auth")
class AuthController(
    private val challenges: AuthChallengeService,
    private val signup: SignupService,
    private val sessions: SessionService,
) {
    @PostMapping("/challenges")
    @ResponseStatus(HttpStatus.CREATED)
    fun createChallenge(): AuthChallenge = challenges.create()

    @PostMapping("/google")
    fun signInGoogle(
        @RequestBody request: GoogleSignInRequest,
    ): TokenPair = signup.signIn(request)

    @PostMapping("/refresh")
    fun refresh(
        @RequestBody request: RefreshRequest,
    ): TokenPair = sessions.refresh(request.refreshToken)

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun logout(
        @AuthenticationPrincipal user: AuthenticatedUser,
    ) {
        sessions.logout(user.sessionId)
    }
}
