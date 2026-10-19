package com.learnrun.run

import com.learnrun.auth.AuthenticatedUser
import com.learnrun.shared.web.TraceIds
import jakarta.servlet.http.HttpServletRequest
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/me")
class RunController(
    private val syncService: RunSyncService,
    private val queryService: RunQueryService,
) {
    @PostMapping("/runs:sync")
    fun sync(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestBody batch: RunBatch,
        request: HttpServletRequest,
    ): BatchResult = syncService.sync(user.userId, batch, TraceIds.current(request))

    @GetMapping("/runs")
    fun list(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(defaultValue = "100") limit: Int,
    ): RunPage = queryService.page(user.userId, cursor, limit)
}
