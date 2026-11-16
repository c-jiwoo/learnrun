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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
import kotlin.math.roundToLong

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
                        // 사용자가 할 수 있는 일이 있는 원인(권한)만 따로 알린다. 휴대폰은 013 FR-012대로 이미 휴대폰만으로
                        // 이어 가므로 다시 시도하라고 하지 않는다(S15P31E104-592, QA F60).
                        startFailureMessage(state.reason)?.let { WearLabel(stringResource(it)) }
                        WearLabel(stringResource(R.string.run_start_failed_phone_continues))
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

/** 시작 실패 원인 중 사용자가 고칠 수 있는 것(권한)만 안내 문구가 있다. 나머지는 내부 단계라 따로 보이지 않는다(로그에는 남는다). */
internal fun startFailureMessage(failure: WearStartFailure): Int? =
    when (failure) {
        WearStartFailure.PERMISSION -> R.string.run_start_failed_permission

        WearStartFailure.PREPARATION,
        WearStartFailure.CALLBACK_REGISTRATION,
        WearStartFailure.SENSOR_START,
        WearStartFailure.FOREGROUND_SERVICE,
        -> null
    }

@Composable
private fun PhoneWatch(state: WearRunUiState.PhoneWatch) {
    val metrics = WearRunningMetrics.phone(state)
    WearScreenFrame(
        progress = metrics.progress,
        controls = { WearLabel(stringResource(if (state.paused) R.string.run_phone_paused else R.string.run_phone_controls)) },
    ) {
        RunningMetrics(metrics)
        if (state.display == null) WearLabel(stringResource(R.string.run_phone_data_waiting), color = WearScreenTokens.warning)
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
    if (showsGpsAction(gps)) {
        val off = gps == WearGpsState.LOCATION_OFF
        WearActionButton(
            stringResource(if (off) R.string.run_location_settings else R.string.run_gps_retry),
            { onAction(if (off) WearRunAction.OpenLocationSettings else WearRunAction.RetryGps) },
            primary = false,
        )
    }
    PendingTransfers(pendingTransfers)
}

/** 위치를 막 잡기 시작했을 때는 기다리면 되니 다시 잡기를 보이지 않고, 오래 걸리거나 실패했을 때만 보인다. */
internal fun showsGpsAction(gps: WearGpsState): Boolean = gps != WearGpsState.READY && gps != WearGpsState.SEARCHING

/** 휴대폰이 받지 않은 기록은 완료처럼 보이지 않게 체크 대신 경고 표시를 쓴다. */
internal fun summarySymbol(rejected: Boolean): Int = if (rejected) R.drawable.ic_wear_alert else R.drawable.ic_wear_check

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
    val metrics = WearRunningMetrics.standalone(snapshot, durationAxis)
    WearScreenFrame(
        progress = metrics.progress,
        controls = { RunningControls(metrics.paused, onAction) },
    ) {
        RunningMetrics(metrics)
    }
}

/** 표시 배치는 공유하고 조작 권한은 각 모드의 프레임에 둔다. */
@Composable
private fun RunningMetrics(metrics: WearRunningMetrics) {
    WearLabel(stringResource(if (metrics.remainingMs != null) R.string.run_remaining_label else R.string.run_elapsed_label))
    WearLabel((metrics.remainingMs ?: metrics.elapsedMs)?.let(::formatElapsed) ?: "--:--", WearScreenTokens.timer, WearScreenTokens.text)
    WearLabel(
        stringResource(runningStatusMessage(metrics)),
        color =
            when {
                metrics.paused -> WearScreenTokens.warning
                metrics.goalCompleted -> WearScreenTokens.success
                metrics.paceState == PaceState.FAST -> WearScreenTokens.heart
                else -> WearScreenTokens.pace
            },
    )
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(WearScreenTokens.gap)) {
        Metric(
            metrics.distanceMeters?.let(::formatDistance) ?: "--",
            stringResource(R.string.run_distance_label),
            modifier = Modifier.weight(1f),
        )
        Metric(formatPace(metrics.currentPaceSecPerKm), stringResource(R.string.run_pace_label), WearScreenTokens.pace, Modifier.weight(1f))
    }
    val cadence = metrics.cadenceSpm?.let { String.format(Locale.KOREA, "%.0f", it) } ?: "--"
    val cadenceDescription = stringResource(R.string.run_cadence, cadence)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(WearScreenTokens.gap)) {
        val heartRate = metrics.heartRateBpm?.toString() ?: "--"
        val heartRateDescription = stringResource(R.string.run_heart_rate_description, heartRate)
        WearLabel(
            stringResource(R.string.run_heart_rate, heartRate),
            modifier = Modifier.weight(1f).clearAndSetSemantics { contentDescription = heartRateDescription },
        )
        WearLabel(
            stringResource(R.string.run_cadence_value, cadence),
            modifier = Modifier.weight(1f).clearAndSetSemantics { contentDescription = cadenceDescription },
        )
    }
    metrics.remainingMeters?.let { WearLabel(stringResource(R.string.run_remaining_distance, formatDistance(it))) }
    if (metrics.signalLost) WearLabel(stringResource(R.string.run_signal_lost), color = WearScreenTokens.warning)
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
    WearSymbol(summarySymbol(rejected), if (rejected) WearScreenTokens.warning else WearScreenTokens.success)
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
    val done = snapshot.currentContinuousDistanceMeters ?: snapshot.distanceMeters
    val total = snapshot.targetDistanceMeters ?: (done + remaining)
    return if (total > 0) (done / total).toFloat().coerceIn(0f, 1f) else 0f
}

internal fun showRemainingDistance(
    snapshot: WearRunSnapshot,
    durationAxis: Boolean,
): Boolean =
    snapshot.remainingMeters != null && (!durationAxis || snapshot.journeyKind == com.learnrun.core.domain.model.stage.JourneyKind.EXTEND)

/** 정지 중에는 마지막 페이스 판정이나 목표 달성 안내보다 현재 조작 상태를 우선한다. */
internal fun runningStatusMessage(metrics: WearRunningMetrics): Int =
    when {
        metrics.paused -> R.string.run_pause
        metrics.goalCompleted -> R.string.run_goal_done
        metrics.paceState == PaceState.FAST -> R.string.run_pace_fast
        metrics.paceState == PaceState.IN_RANGE -> R.string.run_pace_in_range
        metrics.paceState == PaceState.SLOW -> R.string.run_pace_slow
        else -> R.string.run_pace_waiting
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
    // 휴대폰(paceText)과 페이스 판정(paceSide)처럼 초는 반올림한다. 경계 값이 화면마다 다르게 보이지 않게 한다(S15P31E104-574).
    val total = secPerKm.roundToLong()
    return String.format(Locale.KOREA, "%d'%02d\"", total / 60, total % 60)
}
