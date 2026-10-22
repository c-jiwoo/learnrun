package com.learnrun.feature.tracking.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunConfirmDialog
import com.learnrun.core.designsystem.component.LearnRunControlDock
import com.learnrun.core.designsystem.component.LearnRunControlToggle
import com.learnrun.core.designsystem.component.LearnRunHoldButton
import com.learnrun.core.designsystem.component.LearnRunPlayButton
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTagTone
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.RunMap
import com.learnrun.core.designsystem.component.RunMapDot
import com.learnrun.core.designsystem.component.RunMapPace
import com.learnrun.core.designsystem.component.RunMapPaceSpan
import com.learnrun.core.designsystem.component.RunMapRoute
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.tracking.MetronomeView
import com.learnrun.core.domain.tracking.PaceState
import com.learnrun.core.domain.tracking.PolicyView
import com.learnrun.core.domain.tracking.RecoveryDecision
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.feature.tracking.R
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import com.learnrun.core.designsystem.R as DesignR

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

/** app 모듈이 쓰는 달리기 화면 진입점. [onFinished]로 009 결과 화면에 runId를 넘긴다. */
@Composable
fun RunRoute(
    viewModel: RunViewModel,
    onFinished: (RunId) -> Unit,
    modifier: Modifier = Modifier,
    policySlot: @Composable (PolicyView) -> Unit = {},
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
    )
}

/**
 * 달리기 화면(FR-002·FR-003, T047). 위쪽에 지도, 그 아래 카드에 남은 시간 또는 남은 거리를 가장 크게 보여 준다.
 * 메트로놈·일시정지·종료는 아래 조작 독에 있고, 종료는 1.5초 길게 눌러야 한다. 정책 화면 값(007 구간 등)은 [policySlot]으로 그린다.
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
) {
    val spacing = LearnRunTheme.spacing
    val sizes = LearnRunTheme.sizes
    Box(modifier = modifier.fillMaxSize().background(LearnRunTheme.colors.screen)) {
        val snapshot = state.snapshot
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Box {
                if (snapshot != null) RunMapHeader(snapshot)
                Column(
                    // 첫 카드가 지도 아래쪽 흐린 띠에 살짝 걸치게 올린다.
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = sizes.runMap - spacing.xl)
                            .padding(horizontal = spacing.screenHorizontal),
                    verticalArrangement = Arrangement.spacedBy(spacing.section),
                ) {
                    state.notices.forEach { notice -> NoticeCard(notice, onDismiss = { onDismissNotice(notice) }) }
                    if (snapshot != null) {
                        // 바로 눌러야 하는 제안이라 안내 카드처럼 맨 위에 둔다.
                        if (state.metronomeSuggested && !snapshot.metronome.enabled) {
                            MetronomeSuggestion(onTurnOn = { onSetMetronome(true) })
                        }
                        snapshot.policyView?.let { policySlot(it) }
                        RemainingCard(snapshot)
                        PaceCard(snapshot, gaugeSlot)
                        StatsCard(snapshot)
                        extraSlot(snapshot)
                    }
                }
            }
            // 아래 조작 독에 가리지 않게 비워 둔다.
            Spacer(Modifier.navigationBarsPadding().height(sizes.playButton + spacing.xxl * 2))
        }
        if (snapshot != null) {
            ControlDock(
                snapshot = snapshot,
                onPause = onPause,
                onResume = onResume,
                onFinish = onFinish,
                onSetMetronome = onSetMetronome,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = spacing.lg),
            )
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

/** 지금까지 달린 경로와 지금 위치. 점 색과 말풍선으로 달리는 중·멈춤·GPS 약함·목표 달성을 구분한다. */
@Composable
private fun RunMapHeader(snapshot: RunSessionSnapshot) {
    val dot = mapDotOf(snapshot)
    val tag =
        when (dot) {
            RunMapDot.PAUSE -> stringResource(R.string.run_map_paused)
            RunMapDot.AUTO_PAUSE -> stringResource(R.string.run_map_auto_paused)
            RunMapDot.GOAL -> stringResource(R.string.run_map_goal)
            else -> stringResource(R.string.run_map_now, clock(snapshot.elapsedMs))
        }
    val meters = snapshot.distanceMeters.roundToInt()
    val interval = snapshot.kind == RunKind.INTERVAL
    RunMap(
        meters = meters,
        dot = dot,
        contentDescription = stringResource(R.string.run_map_description, km(snapshot.distanceMeters)),
        tag = tag,
        route = if (interval) RunMapRoute.INTERVAL else RunMapRoute.OUT_AND_BACK,
        // 구간별 페이스 기록이 없으니 인터벌이 아니면 달린 길을 한 색으로 그린다.
        paceSpans = if (interval) emptyList() else listOf(RunMapPaceSpan(0, meters, RunMapPace.IN_RANGE)),
        modifier = Modifier.fillMaxWidth().height(LearnRunTheme.sizes.runMap),
    )
}

private fun mapDotOf(snapshot: RunSessionSnapshot): RunMapDot =
    when {
        snapshot.state == RunSessionState.PREPARING -> RunMapDot.SEARCH
        snapshot.state == RunSessionState.PAUSED -> if (snapshot.pauseKind == PauseKind.AUTO) RunMapDot.AUTO_PAUSE else RunMapDot.PAUSE
        snapshot.signalLost -> RunMapDot.WEAK
        snapshot.goalCompleted -> RunMapDot.GOAL
        else -> RunMapDot.RUN
    }

/** 가장 크게 보여 줄 남은 값과 지금 상태 태그. 멈춘 동안은 숫자를 흐리게 둔다. */
@Composable
private fun RemainingCard(snapshot: RunSessionSnapshot) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val unit = stringResource(R.string.run_distance_unit)
    val (label, value) =
        when (val remaining = snapshot.remaining) {
            is Remaining.Time -> stringResource(R.string.run_remaining_time) to clock(remaining.ms)
            is Remaining.Distance -> stringResource(R.string.run_remaining_distance) to "${km(remaining.meters)} $unit"
            null -> stringResource(R.string.run_elapsed) to clock(snapshot.elapsedMs)
        }
    val paused = snapshot.state == RunSessionState.PAUSED
    LearnRunCard(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(text = label, color = colors.textSecondary, style = typography.labelSmall, modifier = Modifier.weight(1f))
            StatusTag(snapshot)
        }
        Text(
            text = withUnit(value, unit, typography.title),
            color = if (paused) colors.textSecondary else colors.textPrimary,
            style = typography.numberHero,
            maxLines = 1,
            modifier = Modifier.padding(top = LearnRunTheme.spacing.xs).testTag(RunScreenTags.REMAINING),
        )
    }
}

@Composable
private fun StatusTag(snapshot: RunSessionSnapshot) {
    val (text, tone) =
        when {
            snapshot.state == RunSessionState.PAUSED -> {
                val auto = snapshot.pauseKind == PauseKind.AUTO
                stringResource(if (auto) R.string.run_auto_paused else R.string.run_paused) to LearnRunTagTone.NEUTRAL
            }

            snapshot.signalLost -> {
                stringResource(R.string.run_signal_lost) to LearnRunTagTone.WARNING
            }

            snapshot.stopped -> {
                stringResource(R.string.run_stopped) to LearnRunTagTone.NEUTRAL
            }

            snapshot.goalCompleted -> {
                stringResource(R.string.run_goal_completed) to LearnRunTagTone.SUCCESS
            }

            else -> {
                return
            }
        }
    LearnRunTag(text = text, tone = tone, showDot = tone != LearnRunTagTone.NEUTRAL, modifier = Modifier.testTag(RunScreenTags.STATUS))
}

/** 현재 페이스와 상태 태그, 오른쪽에 목표 범위, 아래에 느림·범위·빠름 게이지([gaugeSlot]). */
@Composable
private fun PaceCard(
    snapshot: RunSessionSnapshot,
    gaugeSlot: @Composable (RunSessionSnapshot) -> Unit,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val paceColor =
        when (snapshot.paceState) {
            PaceState.SLOW -> colors.paceSlow.text
            PaceState.IN_RANGE -> colors.paceInRange.line
            PaceState.FAST -> colors.paceFast.text
            null -> if (snapshot.currentPaceSecPerKm == null) colors.textDisabled else colors.textPrimary
        }
    LearnRunCard(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs)) {
                Text(text = stringResource(R.string.run_current_pace), color = colors.textSecondary, style = typography.labelSmall)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
                ) {
                    Text(
                        text = paceText(snapshot.currentPaceSecPerKm) ?: stringResource(R.string.run_no_value),
                        color = paceColor,
                        style = typography.numberLarge,
                        modifier = Modifier.testTag(RunScreenTags.CURRENT_PACE),
                    )
                    PaceStateTag(snapshot.paceState)
                }
            }
            snapshot.targetPace?.let { target ->
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
                    Text(text = stringResource(R.string.run_pace_target), color = colors.textSecondary, style = typography.micro)
                    Text(text = paceRangeText(target), color = colors.primaryText, style = typography.numberSmall)
                }
            }
        }
        Box(modifier = Modifier.padding(top = LearnRunTheme.spacing.sm)) { gaugeSlot(snapshot) }
    }
}

/** 보조 지표. 3칸씩 줄을 바꾼다. 심박은 워치를 찼을 때만 보인다. */
@Composable
private fun StatsCard(snapshot: RunSessionSnapshot) {
    val unit = stringResource(R.string.run_distance_unit)
    val stats =
        buildList {
            add(Stat(stringResource(R.string.run_average_pace), paceText(snapshot.averagePaceSecPerKm), RunScreenTags.AVERAGE_PACE))
            add(Stat(stringResource(R.string.run_distance), "${km(snapshot.distanceMeters)} $unit", RunScreenTags.DISTANCE, unit))
            add(Stat(stringResource(R.string.run_cadence), snapshot.cadenceSpm?.roundToLong()?.toString(), RunScreenTags.CADENCE))
            // 남은 값이 없으면 경과 시간이 이미 가장 크게 보인다.
            if (snapshot.remaining != null) add(Stat(stringResource(R.string.run_elapsed), clock(snapshot.elapsedMs), null))
            snapshot.heartRateBpm?.let { add(Stat(stringResource(R.string.run_heart_rate), it.toString(), RunScreenTags.HEART_RATE)) }
        }
    LearnRunCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
            stats.chunked(STATS_PER_ROW).forEach { row ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
                    row.forEach { StatCell(it, Modifier.weight(1f)) }
                    repeat(STATS_PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

private const val STATS_PER_ROW = 3

private class Stat(
    val label: String,
    val value: String?,
    val tag: String?,
    val unit: String? = null,
)

@Composable
private fun StatCell(
    stat: Stat,
    modifier: Modifier,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
        val value = stat.value
        Text(
            text =
                if (value == null) {
                    buildAnnotatedString { append(stringResource(R.string.run_no_value)) }
                } else {
                    withUnit(value, stat.unit, typography.caption)
                },
            color = if (value == null) colors.textDisabled else colors.textPrimary,
            style = typography.numberMedium,
            maxLines = 1,
            modifier = if (stat.tag != null) Modifier.testTag(stat.tag) else Modifier,
        )
        Text(text = stat.label, color = colors.textSecondary, style = typography.caption, maxLines = 1)
    }
}

/** "1.54 km"처럼 끝의 단위만 작은 글자로 줄인다. 글 내용은 그대로다. */
private fun withUnit(
    value: String,
    unit: String?,
    unitStyle: TextStyle,
) = buildAnnotatedString {
    if (unit == null || !value.endsWith(" $unit")) {
        append(value)
        return@buildAnnotatedString
    }
    append(value.removeSuffix(unit))
    withStyle(SpanStyle(fontFamily = unitStyle.fontFamily, fontSize = unitStyle.fontSize, fontWeight = unitStyle.fontWeight)) {
        append(unit)
    }
}

/** 아래 조작 독: 메트로놈 켜기·끄기, 일시정지·다시 달리기, 길게 눌러 종료. */
@Composable
private fun ControlDock(
    snapshot: RunSessionSnapshot,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
    onSetMetronome: (Boolean) -> Unit,
    modifier: Modifier,
) {
    LearnRunControlDock(modifier = modifier) {
        MetronomeToggle(snapshot.metronome, onSetMetronome)
        if (snapshot.state == RunSessionState.PAUSED) {
            LearnRunPlayButton(
                playing = false,
                contentDescription = stringResource(R.string.run_resume),
                onClick = onResume,
                modifier = Modifier.testTag(RunScreenTags.PAUSE),
            )
        } else {
            LearnRunPlayButton(
                playing = true,
                contentDescription = stringResource(R.string.run_pause),
                onClick = onPause,
                enabled = snapshot.state == RunSessionState.RUNNING,
                modifier = Modifier.testTag(RunScreenTags.PAUSE),
            )
        }
        LearnRunHoldButton(
            icon = DesignR.drawable.ic_lucide_square,
            contentDescription = stringResource(R.string.run_finish_hold),
            holdMillis = TrackingTokens.FINISH_HOLD_MS,
            onHoldComplete = onFinish,
            enabled = snapshot.state != RunSessionState.FINISHING,
            modifier = Modifier.testTag(RunScreenTags.FINISH),
        )
    }
}

@Composable
private fun MetronomeToggle(
    metronome: MetronomeView,
    onSet: (Boolean) -> Unit,
) {
    LearnRunControlToggle(
        checked = metronome.enabled,
        onCheckedChange = onSet,
        icon = DesignR.drawable.ic_lucide_metronome,
        contentDescription =
            stringResource(
                if (metronome.enabled) R.string.metronome_turn_off_description else R.string.metronome_turn_on_description,
                metronome.targetSpm,
            ),
        modifier = Modifier.testTag(RunScreenTags.METRONOME),
    )
}

/** 008 케이던스 하락 요청을 사용자가 끈 메트로놈 때문에 켜지 못했을 때 보이는 제안(FR-028). */
@Composable
private fun MetronomeSuggestion(onTurnOn: () -> Unit) {
    InfoCard(
        text = stringResource(R.string.metronome_suggestion),
        action = stringResource(R.string.metronome_turn_on),
        onAction = onTurnOn,
        modifier = Modifier.testTag(RunScreenTags.METRONOME_SUGGESTION),
    )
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
        }
    InfoCard(text = text, action = stringResource(R.string.run_notice_close), onAction = onDismiss)
}

@Composable
private fun InfoCard(
    text: String,
    action: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LearnRunTheme.spacing
    LearnRunCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = spacing.cardPadding, end = spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            Text(
                text = text,
                color = LearnRunTheme.colors.textPrimary,
                style = LearnRunTheme.typography.bodySmall,
                modifier = Modifier.weight(1f).padding(vertical = spacing.md),
            )
            LearnRunTextLink(text = action, onClick = onAction)
        }
    }
}

private fun km(meters: Double): String = String.format(Locale.US, "%.2f", meters / 1_000)

/** 1:05:09 또는 25:00. 남은 시간은 초를 올려 0이 되기 전에는 0:00을 보이지 않는다. */
private fun clock(ms: Long): String {
    val seconds = ceil(ms / 1_000.0).toLong()
    val h = seconds / 3_600
    val m = seconds % 3_600 / 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}
