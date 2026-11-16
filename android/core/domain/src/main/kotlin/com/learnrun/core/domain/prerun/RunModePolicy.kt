package com.learnrun.core.domain.prerun

import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.RunModeLock
import com.learnrun.core.domain.prerun.model.RunModeOption
import com.learnrun.core.domain.prerun.model.RunModeSummary
import com.learnrun.core.domain.watch.WatchStatus

/**
 * 현재 워치 상태로 선택지를 제한한다. 잠긴 기본값은 임의로 바꾸지 않고 사용자가 다시 고르게 한다.
 * 선택지는 휴대폰만·휴대폰+워치 둘이다. "워치만"은 없앴다(S15P31E104-622). 예전에 저장한 기본값·초안이 [RunMode.WATCH]면
 * 워치가 연결돼 있을 때 휴대폰+워치, 아니면 휴대폰만으로 미리 고른다([forNewRun], 013 FR-037·005 FR-011).
 */
object RunModePolicy {
    /** 새 러닝에서 고를 수 있는 방식. [RunMode.WATCH]는 이전 기록 읽기용으로만 남는다. */
    val SELECTABLE: List<RunMode> = listOf(RunMode.PHONE, RunMode.PHONE_WATCH)

    /** 예전에 저장한 "워치만" 기본값·초안을 새 러닝 방식으로 바꾼다. 워치 상태를 모르면 휴대폰만이다. */
    fun forNewRun(
        mode: RunMode,
        watch: WatchStatus? = null,
    ): RunMode =
        when {
            mode != RunMode.WATCH -> mode
            watch == WatchStatus.CONNECTED -> RunMode.PHONE_WATCH
            else -> RunMode.PHONE
        }

    data class Result(
        val options: List<RunModeOption>,
        val summary: RunModeSummary,
    )

    fun evaluate(
        profile: UserProfile,
        draft: PreRunDraft?,
        watch: WatchStatus,
        assessment: Boolean,
    ): Result {
        val mode = if (watch == WatchStatus.NOT_PAIRED) RunMode.PHONE else forNewRun(draft?.runMode ?: profile.defaultRunMode, watch)
        val options =
            SELECTABLE.map { candidate ->
                val lock =
                    when {
                        candidate == RunMode.PHONE -> null
                        watch == WatchStatus.NOT_PAIRED -> RunModeLock.WATCH_NOT_CONNECTED
                        watch == WatchStatus.NO_PERMISSION -> RunModeLock.WATCH_PERMISSION
                        watch == WatchStatus.DISCONNECTED -> RunModeLock.WATCH_DISCONNECTED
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
                expanded = options.any { it.mode == mode && !it.enabled } || (mode == RunMode.PHONE && position == null),
            ),
        )
    }
}
