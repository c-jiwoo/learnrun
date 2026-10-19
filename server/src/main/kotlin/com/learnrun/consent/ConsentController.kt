package com.learnrun.consent

import com.learnrun.auth.AuthenticatedUser
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api/v1/me/consents")
class ConsentController(
    private val service: ConsentService,
) {
    @GetMapping
    fun view(
        @AuthenticationPrincipal user: AuthenticatedUser,
    ): ConsentView = service.view(user.userId)

    // 같은 mutationId 재전송도 원래 응답과 같은 201이다.
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun record(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestBody request: ConsentCreate,
    ): ConsentRecord = service.record(user.userId, request)

    @PostMapping("/{consentId}/withdraw")
    fun withdraw(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable consentId: UUID,
        @RequestBody request: ConsentWithdraw,
    ): ConsentRecord = service.withdraw(user.userId, consentId, request)
}
