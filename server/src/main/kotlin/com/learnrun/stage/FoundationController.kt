package com.learnrun.stage

import com.learnrun.auth.AuthenticatedUser
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/me")
class FoundationController(
    private val service: FoundationSyncService,
) {
    @GetMapping("/foundation")
    fun get(
        @AuthenticationPrincipal user: AuthenticatedUser,
    ): FoundationState = service.get(user.userId)

    @PostMapping("/foundation:sync")
    fun sync(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestBody mutation: FoundationMutation,
    ): FoundationState = service.sync(user.userId, mutation)
}
