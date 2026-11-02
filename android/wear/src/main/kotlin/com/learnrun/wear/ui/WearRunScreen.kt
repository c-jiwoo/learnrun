package com.learnrun.wear.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.tracking.PaceState
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.wear.R
import com.learnrun.wear.connection.WearStartFailure
import com.learnrun.wear.run.WearRecoveryPrompt
import com.learnrun.wear.run.WearRunSnapshot
import com.learnrun.wear.run.WearRunUiState
import com.learnrun.wear.sensor.WearGpsState
import java.util.Locale

/** 화면에서 일어나는 조작. */
sealed interface WearRunAction {
    data object Start : WearRunAction

    /** 위치 권한을 요청한다. 다시 묻지 못하면 앱 설정을 연다. */
    data object AllowLocation : WearRunAction

    data object OpenLocationSettings : WearRunAction

    data object RetryGps : WearRunAction

    data object Pause : WearRunAction

    data object Resume : WearRunAction

    data object Finish : WearRunAction

    data object Continue : WearRunAction

    data object Discard : WearRunAction

    data object DismissStartFailure : WearRunAction
}

/** WATCH·PHONE_WATCH 화면. 표시값은 준비 snapshot과 측정 상태만 사용하고 시안 예시값은 넣지 않는다. */
@Composable
fun WearRunScreen(
    state: WearRunUiState,
    onAction: (WearRunAction) -> Unit,
) {
    when (state) {
        is WearRunUiState.PhoneWatch -> {
            PhoneWatch(state)
        }

        is WearRunUiState.Running -> {
            Running(state.snapshot, state.durationAxis, onAction)
        }

        else -> {
            WearScreenFrame {
                when (state) {
                    is WearRunUiState.StartFailed -> {
                        WearLabel(stringResource(R.string.run_start_failed_title), WearScreenTokens.title, WearScreenTokens.text)
                        WearLabel(stringResource(startFailureMessage(state.reason)))
                        WearLabel(stringResource(R.string.run_start_failed_phone_retry))
                        WearActionButton(stringResource(R.string.run_start_failed_dismiss), { onAction(WearRunAction.DismissStartFailure) })
                    }

                    is WearRunUiState.NeedsLocation -> {
                        WearLabel(stringResource(R.string.run_location_needed), WearScreenTokens.title, WearScreenTokens.text)
                        PendingTransfers(state.pendingTransfers)
                        WearActionButton(stringResource(R.string.run_location_allow), { onAction(WearRunAction.AllowLocation) })
                    }

                    is WearRunUiState.NoPrep -> {
                        WearLabel(stringResource(R.string.run_no_prep_title), WearScreenTokens.title, WearScreenTokens.text)
                        WearLabel(stringResource(R.string.run_no_prep))
                        PendingTransfers(state.pendingTransfers)
                    }

                    is WearRunUiState.Ready -> {
                        Ready(state.prep, state.gps, state.pendingTransfers, onAction)
                    }

                    is WearRunUiState.Recovery -> {
                        Recovery(state.prompt, onAction)
                    }

                    is WearRunUiState.Summary -> {
                        Summary(state.tracking, state.rejected)
                    }

                    else -> {
                        Unit
                    }
                }
            }
        }
    }
}

/** OS 권한 대화상자를 닫았을 때도 다시 요청할 수 있는 워치 전용 안내다. */
@Composable
fun WearExercisePermissionScreen(onAllow: () -> Unit) {
    WearScreenFrame {
        WearSymbol(R.drawable.ic_wear_heart, WearScreenTokens.heart)
        WearLabel(stringResource(R.string.run_exercise_permission_title), WearScreenTokens.title, WearScreenTokens.text)
        WearLabel(stringResource(R.string.run_exercise_permission_body))
        Spacer(Modifier.height(WearScreenTokens.gap))
        WearActionButton(stringResource(R.string.run_permission_allow), onAllow)
    }
}

/** 재요청이 거절돼도 사용자가 선택할 때만 설정 앱을 연다. */
@Composable
fun WearExercisePermissionSettingsScreen(
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    WearScreenFrame {
        WearSymbol(R.drawable.ic_wear_heart, WearScreenTokens.heart)
        WearLabel(stringResource(R.string.run_exercise_permission_title), WearScreenTokens.title, WearScreenTokens.text)
        WearLabel(stringResource(R.string.run_exercise_settings_body))
        WearActionButton(stringResource(R.string.run_exercise_settings_open), onOpenSettings)
        WearActionButton(stringResource(R.string.run_exercise_settings_dismiss), onDismiss, primary = false)
    }
}

internal fun startFailureMessage(failure: WearStartFailure): Int =
    when (failure) {
        WearStartFailure.PERMISSION -> R.string.run_start_failed_permission
        WearStartFailure.PREPARATION -> R.string.run_start_failed_preparation
        WearStartFailure.CALLBACK_REGISTRATION -> R.string.run_start_failed_callback
        WearStartFailure.SENSOR_START -> R.string.run_start_failed_sensor
        WearStartFailure.FOREGROUND_SERVICE -> R.string.run_start_failed_service
    }

@Composable
private fun PhoneWatch(state: WearRunUiState.PhoneWatch) {
    // 기준이나 최신 심박이 없으면 채움 없이 바탕 링만 표시한다.
    WearScreenFrame(progress = state.heartRateProgress ?: 0f, accent = WearScreenTokens.heart) {
        Row(horizontalArrangement = Arrangement.spacedBy(WearScreenTokens.smallGap), verticalAlignment = Alignment.CenterVertically) {
            WearSymbol(R.drawable.ic_wear_smartphone, WearScreenTokens.secondary)
            WearLabel(stringResource(R.string.run_phone_watch_title))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(WearScreenTokens.smallGap), verticalAlignment = Alignment.CenterVertically) {
            WearSymbol(R.drawable.ic_wear_heart, WearScreenTokens.heart)
            WearLabel(state.heartRateBpm?.toString() ?: "--", WearScreenTokens.heartNumber, WearScreenTokens.text)
        }
        WearLabel(stringResource(R.string.run_heart_rate_unit))
        Spacer(Modifier.height(WearScreenTokens.gap))
        WearLabel(stringResource(if (state.paused) R.string.run_phone_paused else R.string.run_phone_controls))
        if (state.startAckFailed) {
            WearLabel(stringResource(R.string.run_start_ack_failed), color = WearScreenTokens.warning)
        }
    }
}

@Composable
private fun PendingTransfers(count: Int) {
    if (count > 0) {
        WearLabel(stringResource(R.string.run_pending_transfers, count), modifier = Modifier.padding(top = WearScreenTokens.smallGap))
    }
}

@Composable
private fun Ready(
    prep: WatchPrepEnvelope,
    gps: WearGpsState,
    pendingTransfers: Int,
    onAction: (WearRunAction) -> Unit,
) {
    val goal = prep.snapshot.preparedGoalSnapshot ?: prep.request.start.goalSnapshot
    val kind =
        stringResource(
            if (prep.request.start.kind ==
                RunKind.CHALLENGE
            ) {
                R.string.run_kind_challenge
            } else {
                R.string.run_kind_maintenance
            },
        )
    WearLabel(goal?.stageNumber?.let { stringResource(R.string.run_stage, kind, it) } ?: kind)
    val duration = goal?.goal?.durationMs
    val distance = goal?.goal?.distanceMeters ?: prep.snapshot.targetDistanceMeters
    WearLabel(
        when {
            duration != null -> stringResource(R.string.run_goal_minutes, duration / 60_000)
            distance != null -> formatDistance(distance)
            else -> stringResource(R.string.run_prepared_goal)
        },
        WearScreenTokens.goal,
        WearScreenTokens.text,
    )
    prep.snapshot.targetPace?.let { pace ->
        WearLabel(
            stringResource(R.string.run_target_pace, formatPace(pace.fastSecPerKm), formatPace(pace.slowSecPerKm)),
            color = WearScreenTokens.pace,
        )
    }
    val message =
        when (gps) {
            WearGpsState.SEARCHING -> R.string.run_gps_searching
            WearGpsState.SEARCHING_SLOW -> R.string.run_gps_slow
            WearGpsState.READY -> R.string.run_gps_ready
            WearGpsState.UNAVAILABLE -> R.string.run_gps_unavailable
            WearGpsState.FAILED -> R.string.run_gps_failed
            WearGpsState.LOCATION_OFF -> R.string.run_location_off
        }
    WearLabel(stringResource(message), color = if (gps == WearGpsState.READY) WearScreenTokens.success else WearScreenTokens.warning)
    WearActionButton(stringResource(R.string.run_start), { onAction(WearRunAction.Start) }, enabled = gps == WearGpsState.READY)
    if (gps != WearGpsState.READY) {
        val off = gps == WearGpsState.LOCATION_OFF
        WearActionButton(
            stringResource(if (off) R.string.run_location_settings else R.string.run_gps_retry),
            { onAction(if (off) WearRunAction.OpenLocationSettings else WearRunAction.RetryGps) },
            primary = false,
        )
    }
    PendingTransfers(pendingTransfers)
}

@Composable
private fun Recovery(
    prompt: WearRecoveryPrompt,
    onAction: (WearRunAction) -> Unit,
) {
    WearSymbol(R.drawable.ic_wear_rotate, WearScreenTokens.pace)
    WearLabel(stringResource(R.string.run_recovery_ask), WearScreenTokens.title, WearScreenTokens.text)
    WearLabel(stringResource(R.string.run_recovery_saved, formatElapsed(prompt.elapsedMs), formatDistance(prompt.distanceMeters)))
    WearActionButton(stringResource(R.string.run_recovery_continue), { onAction(WearRunAction.Continue) })
    WearActionButton(stringResource(R.string.run_recovery_discard), { onAction(WearRunAction.Discard) }, primary = false)
}

@Composable
private fun Running(
    snapshot: WearRunSnapshot,
    durationAxis: Boolean,
    onAction: (WearRunAction) -> Unit,
) {
    val paused = snapshot.state == RunSessionState.PAUSED
    val accent =
        when {
            paused -> WearScreenTokens.disabled
            snapshot.paceState == PaceState.FAST -> WearScreenTokens.heart
            else -> WearScreenTokens.primaryStart
        }
    WearScreenFrame(
        progress = runProgress(snapshot, durationAxis),
        accent = accent,
        controls = { RunningControls(paused, onAction) },
    ) {
        if (paused) {
            WearSymbol(R.drawable.ic_wear_pause, WearScreenTokens.warning)
            WearLabel(
                stringResource(
                    if (snapshot.pauseKind ==
                        PauseKind.AUTO
                    ) {
                        R.string.run_auto_paused
                    } else {
                        R.string.run_pause
                    },
                ),
                WearScreenTokens.title,
                WearScreenTokens.text,
            )
            WearLabel(formatElapsed(snapshot.elapsedMs), WearScreenTokens.goal, WearScreenTokens.disabled)
            if (snapshot.pauseKind == PauseKind.AUTO) WearLabel(stringResource(R.string.run_auto_resume_hint))
        } else {
            val remaining = if (durationAxis) snapshot.remainingMs else null
            WearLabel(stringResource(if (remaining != null) R.string.run_remaining_label else R.string.run_elapsed_label))
            WearLabel(formatElapsed(remaining ?: snapshot.elapsedMs), WearScreenTokens.timer, WearScreenTokens.text)
            if (snapshot.goalCompleted) {
                WearLabel(stringResource(R.string.run_goal_done), color = WearScreenTokens.success)
            } else {
                WearLabel(
                    paceLabel(snapshot.paceState),
                    color =
                        if (snapshot.paceState ==
                            PaceState.FAST
                        ) {
                            WearScreenTokens.heart
                        } else {
                            WearScreenTokens.pace
                        },
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(WearScreenTokens.gap)) {
                Metric(formatDistance(snapshot.distanceMeters), stringResource(R.string.run_distance_label), modifier = Modifier.weight(1f))
                Metric(
                    formatPace(snapshot.currentPaceSecPerKm),
                    stringResource(R.string.run_pace_label),
                    WearScreenTokens.pace,
                    modifier = Modifier.weight(1f),
                )
            }
            WearLabel(stringResource(R.string.run_heart_rate, snapshot.heartRateBpm?.toString() ?: "--"))
            if (!durationAxis &&
                snapshot.remainingMeters != null
            ) {
                WearLabel(stringResource(R.string.run_remaining_distance, formatDistance(snapshot.remainingMeters)))
            }
        }
        if (snapshot.signalLost) WearLabel(stringResource(R.string.run_signal_lost), color = WearScreenTokens.warning)
    }
}

@Composable
private fun RunningControls(
    paused: Boolean,
    onAction: (WearRunAction) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(WearScreenTokens.gap)) {
        WearControlButton(
            icon = if (paused) R.drawable.ic_wear_play else R.drawable.ic_wear_pause,
            label = stringResource(if (paused) R.string.run_resume else R.string.run_pause),
            primary = true,
            onClick = { onAction(if (paused) WearRunAction.Resume else WearRunAction.Pause) },
        )
        WearControlButton(R.drawable.ic_wear_stop, stringResource(R.string.run_finish), onClick = { onAction(WearRunAction.Finish) })
    }
}

@Composable
private fun Metric(
    value: String,
    label: String,
    color: Color = WearScreenTokens.text,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        WearLabel(value, WearScreenTokens.number, color)
        WearLabel(label)
    }
}

@Composable
private fun Summary(
    tracking: Tracking,
    rejected: Boolean,
) {
    WearSymbol(R.drawable.ic_wear_check, if (rejected) WearScreenTokens.warning else WearScreenTokens.success)
    WearLabel(formatDistance(tracking.distanceMeters), WearScreenTokens.goal, WearScreenTokens.text)
    Row(horizontalArrangement = Arrangement.spacedBy(WearScreenTokens.gap)) {
        Metric(formatElapsed(tracking.elapsedMs), stringResource(R.string.run_elapsed_label))
        Metric(formatPace(tracking.averagePaceSecPerKm), stringResource(R.string.run_average_pace_label), WearScreenTokens.pace)
    }
    WearLabel(
        stringResource(if (rejected) R.string.run_summary_rejected else R.string.run_summary_pending),
        modifier = Modifier.padding(top = WearScreenTokens.gap),
    )
}

/** 목표가 없는 달리기에 가짜 진행률을 만들지 않는다. */
internal fun runProgress(
    snapshot: WearRunSnapshot,
    durationAxis: Boolean,
): Float? {
    if (snapshot.goalCompleted) return 1f
    if (durationAxis) {
        val total = snapshot.targetDurationMs?.takeIf { it > 0 } ?: return null
        val remaining = snapshot.remainingMs ?: return null
        return (1.0 - remaining.toDouble() / total).toFloat().coerceIn(0f, 1f)
    }
    val remaining = snapshot.remainingMeters
    if (remaining == null) return null
    val done = snapshot.distanceMeters
    val total = done + remaining
    return if (total > 0) (done / total).toFloat().coerceIn(0f, 1f) else 0f
}

@Composable
private fun paceLabel(state: PaceState?): String =
    when (state) {
        PaceState.FAST -> stringResource(R.string.run_pace_fast)
        PaceState.IN_RANGE -> stringResource(R.string.run_pace_in_range)
        PaceState.SLOW -> stringResource(R.string.run_pace_slow)
        null -> stringResource(R.string.run_pace_waiting)
    }

@Composable
private fun stringResource(
    id: Int,
    vararg args: Any,
): String =
    androidx.compose.ui.res
        .stringResource(id, *args)

internal fun formatDistance(meters: Double): String = String.format(Locale.KOREA, "%.2f km", meters / 1_000)

internal fun formatElapsed(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0) / 1_000
    val hours = totalSeconds / 3_600
    val minutes = totalSeconds % 3_600 / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.KOREA, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.KOREA, "%02d:%02d", minutes, seconds)
    }
}

internal fun formatPace(secPerKm: Double?): String {
    if (secPerKm == null || !secPerKm.isFinite() || secPerKm <= 0) return "--'--\""
    val total = secPerKm.toInt()
    return String.format(Locale.KOREA, "%d'%02d\"", total / 60, total % 60)
}
