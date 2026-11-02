package com.learnrun.wear.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.tracking.PaceState
import com.learnrun.core.domain.tracking.RunSessionState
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

    data object Pause : WearRunAction

    data object Resume : WearRunAction

    data object Finish : WearRunAction

    data object Continue : WearRunAction

    data object Discard : WearRunAction

    data object DismissStartFailure : WearRunAction
}

/** WATCH 단독 달리기 화면(013 US6, T041). 상태마다 한 화면이다. */
@Composable
fun WearRunScreen(
    state: WearRunUiState,
    onAction: (WearRunAction) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (state) {
            is WearRunUiState.PhoneWatch -> {
                Text(
                    text = stringResource(R.string.measuring_title),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(R.string.run_heart_rate, state.heartRateBpm?.toString() ?: "--"),
                    style = MaterialTheme.typography.displaySmall,
                )
                Text(
                    text = stringResource(if (state.paused) R.string.run_pause else R.string.run_phone_controls),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (state.startAckFailed) {
                    Text(
                        text = stringResource(R.string.run_start_ack_failed),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            is WearRunUiState.StartFailed -> {
                Text(
                    text = stringResource(R.string.run_start_failed_title),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(startFailureMessage(state.reason)),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = stringResource(R.string.run_start_failed_phone_retry),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(onClick = { onAction(WearRunAction.DismissStartFailure) }, modifier = Modifier.padding(top = 8.dp)) {
                    Text(text = stringResource(R.string.run_start_failed_dismiss))
                }
            }

            is WearRunUiState.NeedsLocation -> {
                NeedsLocation(state.pendingTransfers, onAction)
            }

            is WearRunUiState.NoPrep -> {
                NoPrep(state.pendingTransfers)
            }

            is WearRunUiState.Ready -> {
                Ready(state.gps, state.pendingTransfers, onAction)
            }

            is WearRunUiState.Recovery -> {
                Recovery(state.prompt, onAction)
            }

            is WearRunUiState.Running -> {
                Running(state.snapshot, state.durationAxis, onAction)
            }

            is WearRunUiState.Summary -> {
                Summary(state.tracking, state.rejected)
            }
        }
    }
}

@Composable
private fun NoPrep(pendingTransfers: Int) {
    Text(text = stringResource(R.string.run_no_prep), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    PendingTransfers(pendingTransfers)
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
private fun NeedsLocation(
    pendingTransfers: Int,
    onAction: (WearRunAction) -> Unit,
) {
    PendingTransfers(pendingTransfers)
    Text(text = stringResource(R.string.run_location_needed), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    Button(onClick = { onAction(WearRunAction.AllowLocation) }, modifier = Modifier.padding(top = 8.dp)) {
        Text(text = stringResource(R.string.run_location_allow))
    }
}

@Composable
private fun PendingTransfers(count: Int) {
    if (count > 0) {
        Text(
            text = stringResource(R.string.run_pending_transfers, count),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun Ready(
    gps: WearGpsState,
    pendingTransfers: Int,
    onAction: (WearRunAction) -> Unit,
) {
    PendingTransfers(pendingTransfers)
    val message =
        when (gps) {
            WearGpsState.SEARCHING -> R.string.run_gps_searching
            WearGpsState.READY -> R.string.run_gps_ready
            WearGpsState.UNAVAILABLE -> R.string.run_gps_unavailable
        }
    Text(text = stringResource(message), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    Button(onClick = { onAction(WearRunAction.Start) }, enabled = gps == WearGpsState.READY, modifier = Modifier.padding(top = 8.dp)) {
        Text(text = stringResource(R.string.run_start))
    }
}

@Composable
private fun Recovery(
    prompt: WearRecoveryPrompt,
    onAction: (WearRunAction) -> Unit,
) {
    Text(text = stringResource(R.string.run_recovery_ask), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    Text(text = "${formatDistance(prompt.distanceMeters)} · ${formatElapsed(prompt.elapsedMs)}", style = MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
        Button(onClick = { onAction(WearRunAction.Continue) }) { Text(text = stringResource(R.string.run_recovery_continue)) }
        Button(onClick = { onAction(WearRunAction.Discard) }) { Text(text = stringResource(R.string.run_recovery_discard)) }
    }
}

@Composable
private fun Running(
    snapshot: WearRunSnapshot,
    durationAxis: Boolean,
    onAction: (WearRunAction) -> Unit,
) {
    Text(text = formatDistance(snapshot.distanceMeters), style = MaterialTheme.typography.displaySmall)
    val remaining =
        when {
            snapshot.goalCompleted -> stringResource(R.string.run_goal_done)
            durationAxis && snapshot.remainingMs != null -> stringResource(R.string.run_remaining_time, formatElapsed(snapshot.remainingMs))
            snapshot.remainingMeters != null -> stringResource(R.string.run_remaining_distance, formatDistance(snapshot.remainingMeters))
            else -> formatElapsed(snapshot.elapsedMs)
        }
    Text(text = remaining, style = MaterialTheme.typography.bodySmall)
    Text(
        text = stringResource(R.string.run_pace, formatPace(snapshot.currentPaceSecPerKm), paceLabel(snapshot.paceState)),
        style = MaterialTheme.typography.bodyMedium,
    )
    Text(
        text = stringResource(R.string.run_heart_rate, snapshot.heartRateBpm?.toString() ?: "--"),
        style = MaterialTheme.typography.bodyMedium,
    )
    if (snapshot.signalLost) Text(text = stringResource(R.string.run_signal_lost), style = MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
        if (snapshot.state == RunSessionState.PAUSED) {
            Button(onClick = { onAction(WearRunAction.Resume) }) { Text(text = stringResource(R.string.run_resume)) }
        } else {
            Button(onClick = { onAction(WearRunAction.Pause) }) { Text(text = stringResource(R.string.run_pause)) }
        }
        Button(onClick = { onAction(WearRunAction.Finish) }) { Text(text = stringResource(R.string.run_finish)) }
    }
}

@Composable
private fun Summary(
    tracking: Tracking,
    rejected: Boolean,
) {
    Text(text = formatDistance(tracking.distanceMeters), style = MaterialTheme.typography.displaySmall)
    Text(text = formatElapsed(tracking.elapsedMs), style = MaterialTheme.typography.bodyMedium)
    Text(
        text = stringResource(R.string.run_summary_pace, formatPace(tracking.averagePaceSecPerKm)),
        style = MaterialTheme.typography.bodyMedium,
    )
    Text(
        text = stringResource(if (rejected) R.string.run_summary_rejected else R.string.run_summary_pending),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun paceLabel(state: PaceState?): String =
    when (state) {
        PaceState.FAST -> stringResource(R.string.run_pace_fast)
        PaceState.IN_RANGE -> stringResource(R.string.run_pace_in_range)
        PaceState.SLOW -> stringResource(R.string.run_pace_slow)
        null -> ""
    }

@Composable
private fun stringResource(id: Int): String =
    androidx.compose.ui.res
        .stringResource(id)

@Composable
private fun stringResource(
    id: Int,
    vararg args: Any,
): String =
    androidx.compose.ui.res
        .stringResource(id, *args)

internal fun formatDistance(meters: Double): String = String.format(Locale.KOREA, "%.2f km", meters / 1_000)

internal fun formatElapsed(ms: Long): String {
    val totalSeconds = ms / 1_000
    val hours = totalSeconds / 3_600
    val minutes = totalSeconds % 3_600 / 60
    val seconds = totalSeconds % 60
    return if (hours >
        0
    ) {
        String.format(Locale.KOREA, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.KOREA, "%02d:%02d", minutes, seconds)
    }
}

internal fun formatPace(secPerKm: Double?): String {
    if (secPerKm == null || secPerKm <= 0) return "--'--\""
    val total = secPerKm.toInt()
    return String.format(Locale.KOREA, "%d'%02d\"", total / 60, total % 60)
}
