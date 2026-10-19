package com.learnrun.profile

import com.learnrun.auth.AuthenticatedUser
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/me")
class ProfileController(
    private val profiles: ProfileService,
    private val deletion: AccountDeletionService,
) {
    @GetMapping("/profile")
    fun get(
        @AuthenticationPrincipal user: AuthenticatedUser,
    ): ProfileView = profiles.get(user.userId)

    @PatchMapping("/profile")
    fun patch(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestBody request: ProfilePatchRequest,
    ): ProfileView = profiles.patch(user.userId, request)

    @PostMapping("/deletion-challenges")
    @ResponseStatus(HttpStatus.CREATED)
    fun createDeletionChallenge(
        @AuthenticationPrincipal user: AuthenticatedUser,
    ): DeletionChallenge = deletion.createChallenge(user.userId)

    @DeleteMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    fun delete(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestHeader("X-Deletion-Confirmation") confirmationToken: String,
    ): DeletionReceipt = deletion.confirm(user.userId, confirmationToken)
}
