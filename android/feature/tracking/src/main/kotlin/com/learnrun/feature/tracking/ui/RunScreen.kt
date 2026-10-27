package com.learnrun.feature.tracking.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunConfirmDialog
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.domain.assessment.model.AssessmentHudState
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.tracking.MetronomeView
import com.learnrun.core.domain.tracking.PolicyView
import com.learnrun.core.domain.tracking.RecoveryDecision
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.feature.tracking.R
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToLong

object RunScreenTags {
    const val REMAINING = "run_remaining"
    const val DISTANCE = "run_distance"
    const val CURRENT_PACE = "run_current_pace"
    const val AVERAGE_PACE = "run_average_pace"
    const val CADENCE = "run_cadence"
    const val HEART_RATE = "run_heart_rate"
    const val PAUSE = "run_pause"
    const val FINISH = "run_finish"
    const val STATUS = "run_status"
    const val RECOVERY = "run_recovery"
    const val METRONOME = "run_metronome"
    const val METRONOME_SUGGESTION = "run_metronome_suggestion"
}

/**
 * app 모듈이 쓰는 달리기 화면 진입점. [onFinished]로 009 결과 화면에 runId를 넘긴다.
 * [assessmentSlot]은 003 측정 정보와 단일 탭 종료를 연결하며, 다른 feature 모듈을 직접 참조하지 않는다.
 */
@Composable
fun RunRoute(
    viewModel: RunViewModel,
    onFinished: (RunId) -> Unit,
    modifier: Modifier = Modifier,
    policySlot: @Composable (PolicyView) -> Unit = {},
    assessmentSlot: (@Composable (AssessmentHudState, onStop: () -> Unit) -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.finished.collect {
            onFinished(it)
            viewModel.onFinishedShown(it)
        }
    }
    RunScreen(
        state = state,
        onPause = viewModel::pause,
        onResume = viewModel::resume,
        onFinish = viewModel::finish,
        onRecover = viewModel::recover,
        onDismissNotice = viewModel::dismiss,
        onSetMetronome = viewModel::setMetronome,
        modifier = modifier,
        policySlot = policySlot,
        assessmentSlot = assessmentSlot,
    )
}

/**
 * 달리기 화면(FR-002·FR-003, T047). 목표 종류에 따라 남은 시간 또는 남은 거리를 가장 크게 보여 준다.
 * 일반 달리기는 1.5초 길게 눌러 종료하고 측정은 [assessmentSlot]의 전용 버튼으로 종료한다.
 * 정책 화면 값(007 구간 등)은 [policySlot]으로 그린다.
 */
@Composable
fun RunScreen(
    state: RunUiState,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
    onRecover: (RecoveryDecision) -> Unit,
    onDismissNotice: (RunNotice) -> Unit,
    modifier: Modifier = Modifier,
    onSetMetronome: (Boolean) -> Unit = {},
    policySlot: @Composable (PolicyView) -> Unit = {},
    gaugeSlot: @Composable (RunSessionSnapshot) -> Unit = { PaceGauge(it.targetPace, it.currentPaceSecPerKm, it.paceState) },
    extraSlot: @Composable (RunSessionSnapshot) -> Unit = {},
    assessmentSlot: (@Composable (AssessmentHudState, onStop: () -> Unit) -> Unit)? = null,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(TrackingTokens.screenPadding),
        verticalArrangement = Arrangement.spacedBy(TrackingTokens.sectionGap),
    ) {
        state.notices.forEach { notice -> NoticeCard(notice, onDismiss = { onDismissNotice(notice) }) }
        val snapshot = state.snapshot
        if (snapshot != null) {
            val assessment = (snapshot.policyView as? AssessmentHudState)?.takeIf { assessmentSlot != null }
            StatusLine(snapshot)
            if (assessment != null) {
                assessmentSlot?.invoke(assessment) {
                    if (snapshot.state != RunSessionState.FINISHING) onFinish()
                }
            } else {
                BigNumbers(snapshot)
                gaugeSlot(snapshot)
            }
            SecondaryMetrics(snapshot)
            if (assessment == null) snapshot.policyView?.let { policySlot(it) }
            if (state.metronomeSuggested && !snapshot.metronome.enabled) MetronomeSuggestion(onTurnOn = { onSetMetronome(true) })
            MetronomeRow(snapshot.metronome, onSetMetronome)
            extraSlot(snapshot)
            if (snapshot.state == RunSessionState.PAUSED) {
                LearnRunPrimaryButton(
                    text = stringResource(R.string.run_resume),
                    onClick = onResume,
                    modifier = Modifier.testTag(RunScreenTags.PAUSE),
                )
            } else {
                LearnRunPrimaryButton(
                    text = stringResource(R.string.run_pause),
                    onClick = onPause,
                    enabled = snapshot.state == RunSessionState.RUNNING,
                    modifier = Modifier.testTag(RunScreenTags.PAUSE),
                )
            }
            if (assessment == null) HoldToFinishButton(onFinish = onFinish, enabled = snapshot.state != RunSessionState.FINISHING)
        }
    }
    state.recovery?.let { prompt ->
        LearnRunConfirmDialog(
            title = stringResource(R.string.run_recovery_title),
            message = stringResource(R.string.run_recovery_message, km(prompt.distanceMeters)),
            confirmText = stringResource(R.string.run_recovery_resume),
            dismissText = stringResource(R.string.run_recovery_finish),
            onConfirm = { onRecover(RecoveryDecision.RESUME) },
            onDismiss = { onRecover(RecoveryDecision.FINISH) },
            modifier = Modifier.testTag(RunScreenTags.RECOVERY),
            // 뒤로가기·바깥 탭은 답이 아니다. 닫히지 않고 계속 묻는다. 답이 없으면 24시간 뒤 APP_EXIT로 닫는다(RunRecovery).
            onDismissRequest = {},
        )
    }
}

@Composable
private fun StatusLine(snapshot: RunSessionSnapshot) {
    val text =
        when {
            snapshot.state == RunSessionState.PAUSED -> stringResource(R.string.run_paused)
            snapshot.signalLost -> stringResource(R.string.run_signal_lost)
            snapshot.stopped -> stringResource(R.string.run_stopped)
            snapshot.goalCompleted -> stringResource(R.string.run_goal_completed)
            else -> return
        }
    Text(
        text = text,
        color = if (snapshot.signalLost) TrackingTokens.cautionText else TrackingTokens.primaryText,
        fontSize = TrackingTokens.labelSize,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.testTag(RunScreenTags.STATUS),
    )
}

@Composable
private fun BigNumbers(snapshot: RunSessionSnapshot) {
    val (label, value) =
        when (val remaining = snapshot.remaining) {
            is Remaining.Time -> {
                stringResource(R.string.run_remaining_time) to clock(remaining.ms)
            }

            is Remaining.Distance -> {
                stringResource(R.string.run_remaining_distance) to
                    "${km(remaining.meters)} ${stringResource(R.string.run_distance_unit)}"
            }

            null -> {
                stringResource(R.string.run_elapsed) to clock(snapshot.elapsedMs)
            }
        }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Text(text = label, color = TrackingTokens.textSecondary, fontSize = TrackingTokens.labelSize, fontWeight = FontWeight.Bold)
        Text(
            text = value,
            color = TrackingTokens.textPrimary,
            fontSize = TrackingTokens.timerSize,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag(RunScreenTags.REMAINING),
        )
        Text(
            text = "${km(snapshot.distanceMeters)} ${stringResource(R.string.run_distance_unit)}",
            color = TrackingTokens.textPrimary,
            fontSize = TrackingTokens.goalSize,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.testTag(RunScreenTags.DISTANCE),
        )
    }
}

@Composable
private fun SecondaryMetrics(snapshot: RunSessionSnapshot) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Metric(stringResource(R.string.run_current_pace), pace(snapshot.currentPaceSecPerKm), RunScreenTags.CURRENT_PACE)
        Metric(stringResource(R.string.run_average_pace), pace(snapshot.averagePaceSecPerKm), RunScreenTags.AVERAGE_PACE)
        Metric(
            stringResource(R.string.run_cadence),
            snapshot.cadenceSpm?.roundToLong()?.toString() ?: stringResource(R.string.run_no_value),
            RunScreenTags.CADENCE,
        )
        snapshot.heartRateBpm?.let { Metric(stringResource(R.string.run_heart_rate), it.toString(), RunScreenTags.HEART_RATE) }
    }
}

@Composable
private fun Metric(
    label: String,
    value: String?,
    tag: String,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, color = TrackingTokens.textSecondary, fontSize = TrackingTokens.captionSize)
        Text(
            text = value ?: stringResource(R.string.run_no_value),
            color = TrackingTokens.textPrimary,
            fontSize = TrackingTokens.metricSize,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.testTag(tag),
        )
    }
}

@Composable
private fun MetronomeRow(
    metronome: MetronomeView,
    onSet: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().testTag(RunScreenTags.METRONOME),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TrackingTokens.itemGap),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.metronome_title),
                color = TrackingTokens.textPrimary,
                fontSize = TrackingTokens.labelSize,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(R.string.metronome_target, metronome.targetSpm),
                color = TrackingTokens.textSecondary,
                fontSize = TrackingTokens.captionSize,
            )
        }
        LearnRunTextButton(
            text = stringResource(if (metronome.enabled) R.string.metronome_turn_off else R.string.metronome_turn_on),
            onClick = { onSet(!metronome.enabled) },
        )
    }
}

/** 008 케이던스 하락 요청을 사용자가 끈 메트로놈 때문에 켜지 못했을 때 보이는 제안(FR-028). */
@Composable
private fun MetronomeSuggestion(onTurnOn: () -> Unit) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(TrackingTokens.glass, RoundedCornerShape(TrackingTokens.smallCardRadius))
                .padding(TrackingTokens.cardPadding)
                .testTag(RunScreenTags.METRONOME_SUGGESTION),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TrackingTokens.itemGap),
    ) {
        Text(
            text = stringResource(R.string.metronome_suggestion),
            color = TrackingTokens.textPrimary,
            fontSize = TrackingTokens.captionSize,
            modifier = Modifier.weight(1f),
        )
        LearnRunTextButton(text = stringResource(R.string.metronome_turn_on), onClick = onTurnOn)
    }
}

@Composable
private fun NoticeCard(
    notice: RunNotice,
    onDismiss: () -> Unit,
) {
    val text =
        when (notice) {
            RunNotice.NOTIFICATION_OFF -> stringResource(R.string.run_notice_notification)
            RunNotice.CADENCE_UNAVAILABLE -> stringResource(R.string.run_notice_cadence)
            RunNotice.VOICE_UNAVAILABLE -> stringResource(R.string.run_notice_voice)
            RunNotice.WATCH_START_FAILED -> stringResource(R.string.run_notice_watch_start_failed)
            RunNotice.WATCH_DISCONNECTED -> stringResource(R.string.run_notice_watch_disconnected)
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(TrackingTokens.glass, RoundedCornerShape(TrackingTokens.smallCardRadius))
                .padding(TrackingTokens.cardPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TrackingTokens.itemGap),
    ) {
        Text(text = text, color = TrackingTokens.textPrimary, fontSize = TrackingTokens.captionSize, modifier = Modifier.weight(1f))
        LearnRunTextButton(text = stringResource(R.string.run_notice_close), onClick = onDismiss)
    }
}

/** 1.5초 길게 눌러야 끝나는 종료 버튼(FR-003). 짧게 누르면 아무 일도 없다. */
@Composable
private fun HoldToFinishButton(
    onFinish: () -> Unit,
    enabled: Boolean,
) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val label = stringResource(R.string.run_finish_hold)
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier
                .fillMaxWidth()
                .height(TrackingTokens.primaryButtonHeight)
                .background(TrackingTokens.cautionBg, RoundedCornerShape(TrackingTokens.primaryButtonHeight))
                .semantics { contentDescription = label }
                .testTag(RunScreenTags.FINISH)
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures(
                        onPress = {
                            val hold =
                                scope.launch {
                                    progress.snapTo(0f)
                                    progress.animateTo(1f, tween(TrackingTokens.FINISH_HOLD_MS, easing = LinearEasing))
                                    onFinish()
                                }
                            tryAwaitRelease()
                            if (hold.isActive) hold.cancel()
                            scope.launch { progress.snapTo(0f) }
                        },
                    )
                },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TrackingTokens.itemGap)) {
            Canvas(modifier = Modifier.size(TrackingTokens.minTouch / 2)) {
                val stroke = TrackingTokens.finishRingStroke.toPx()
                drawArc(
                    color = TrackingTokens.cautionAccent,
                    startAngle = -90f,
                    sweepAngle = 360f * progress.value,
                    useCenter = false,
                    topLeft = Offset(stroke / 2, stroke / 2),
                    size = Size(size.width - stroke, size.height - stroke),
                    style = Stroke(width = stroke),
                )
            }
            Text(text = label, color = TrackingTokens.cautionText, fontSize = TrackingTokens.labelSize, fontWeight = FontWeight.Bold)
        }
    }
}

private fun km(meters: Double): String = String.format(Locale.US, "%.2f", meters / 1_000)

/** 7'05". 초는 반올림한다. */
private fun pace(secPerKm: Double?): String? {
    val total = secPerKm?.roundToLong() ?: return null
    return String.format(Locale.US, "%d'%02d\"", total / 60, total % 60)
}

/** 1:05:09 또는 25:00. 남은 시간은 초를 올려 0이 되기 전에는 0:00을 보이지 않는다. */
private fun clock(ms: Long): String {
    val seconds = ceil(ms / 1_000.0).toLong()
    val h = seconds / 3_600
    val m = seconds % 3_600 / 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}
