package com.learnrun.core.domain.prerun

import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.RunModeLock
import com.learnrun.core.domain.prerun.model.RunModeOption
import com.learnrun.core.domain.prerun.model.RunModeSummary
import com.learnrun.core.domain.watch.WatchStatus

/** 현재 워치 상태로 선택지를 제한한다. 잠긴 기본값은 임의로 바꾸지 않고 사용자가 다시 고르게 한다. */
object RunModePolicy {
    data class Result(
        val options: List<RunModeOption>,
        val summary: RunModeSummary,
    )

    fun evaluate(
        profile: UserProfile,
        draft: PreRunDraft?,
        watch: WatchStatus,
        assessment: Boolean,
        interval: Boolean,
    ): Result {
        val mode = if (watch == WatchStatus.NOT_PAIRED) RunMode.PHONE else draft?.runMode ?: profile.defaultRunMode
        val options =
            RunMode.entries.map { candidate ->
                val lock =
                    when {
                        candidate == RunMode.PHONE -> null
                        watch == WatchStatus.NOT_PAIRED -> RunModeLock.WATCH_NOT_CONNECTED
                        watch == WatchStatus.NO_PERMISSION -> RunModeLock.WATCH_PERMISSION
                        watch == WatchStatus.DISCONNECTED -> RunModeLock.WATCH_DISCONNECTED
                        candidate == RunMode.WATCH && assessment -> RunModeLock.ASSESSMENT_NEEDS_PHONE
                        candidate == RunMode.WATCH && interval -> RunModeLock.INTERVAL_NEEDS_PHONE
                        else -> null
                    }
                RunModeOption(candidate, lock == null, lock)
            }
        val position = if (mode == RunMode.PHONE) draft?.phonePosition ?: profile.defaultPhonePosition else null
        return Result(
            options,
            RunModeSummary(
                mode,
                position,
                profile.autoPause,
                expanded = options.any { it.mode == mode && !it.enabled } || (mode == RunMode.PHONE && position == null),
            ),
        )
    }
}
