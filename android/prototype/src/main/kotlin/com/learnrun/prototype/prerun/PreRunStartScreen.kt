package com.learnrun.prototype.prerun

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunSegmentOption
import com.learnrun.core.designsystem.component.LearnRunSegmentStyle
import com.learnrun.core.designsystem.component.LearnRunSegmented
import com.learnrun.core.designsystem.component.LearnRunSwitch
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTagTone
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.component.RunMap
import com.learnrun.core.designsystem.component.RunMapDefaults
import com.learnrun.core.designsystem.component.RunMapDot
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.prerun.PreRunPhrases
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.RunModeLock
import com.learnrun.prototype.R
import com.learnrun.core.designsystem.R as DesignR

private val stageKinds = listOf(RunKind.MAINTENANCE, RunKind.CHALLENGE, RunKind.INTERVAL)
private val runModes = listOf(RunMode.PHONE, RunMode.PHONE_WATCH, RunMode.WATCH)
private val phonePositions = listOf(PhonePosition.POCKET, PhonePosition.ARMBAND, PhonePosition.HAND)

// 인터벌 색 칸의 면은 구간 색을 옅게 깔고 lip은 구간 색 그대로 둔다.
private const val SWATCH_FACE_ALPHA = 0.4f

/** 005 시작 화면. 체크인 → 달리기 방식 → 날씨 → GPS 대기 → 시작을 한 화면에 둔다(FR-002). */
@Composable
fun PreRunStartScreen(
    state: PreRunStartUiState,
    onAction: (PreRunStartAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize().background(LearnRunTheme.colors.screen).safeDrawingPadding()) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
        ) {
            Header(state, onBack = { onAction(PreRunStartAction.Back) })
            Column(
                modifier = Modifier.padding(LearnRunTheme.spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.section),
            ) {
                MapCard(state)
                TodayRunSection(state, onAction)
                BodySection(state, onAction)
                MethodSection(state, onAction)
            }
        }
        StartFooter(state, onStart = { onAction(PreRunStartAction.Start) })
    }
}

@Composable
private fun Header(
    state: PreRunStartUiState,
    onBack: () -> Unit,
) {
    val interval = state.interval?.takeIf { state.kind == RunKind.INTERVAL }
    val time = LocalTimeFormatter.current
    val fastRow = interval?.rows?.firstOrNull { it.segment == IntervalSegment.FAST }
    val (trailingLabel, trailingFast, trailingSlow) =
        if (fastRow?.paceFastSecPerKm != null) {
            Triple(stringResource(R.string.prerun_trailing_fast), fastRow.paceFastSecPerKm, fastRow.paceSlowSecPerKm)
        } else {
            Triple(stringResource(R.string.prerun_trailing_pace), state.paceFastSecPerKm, state.paceSlowSecPerKm)
        }
    LearnRunTopBar(
        title =
            if (interval != null) {
                stringResource(R.string.prerun_title_interval, interval.totalMinutes)
            } else {
                stringResource(R.string.prerun_title, state.stage, state.goalMinutes)
            },
        eyebrow =
            if (interval != null) {
                stringResource(R.string.prerun_eyebrow_interval, state.weekRunNumber, state.stage)
            } else {
                stringResource(R.string.prerun_eyebrow, state.weekRunNumber, kindLabel(state.kind))
            },
        onBack = onBack,
        backContentDescription = stringResource(R.string.prerun_back),
        modifier = Modifier.padding(top = LearnRunTheme.spacing.lg),
        trailing = {
            Column(horizontalAlignment = Alignment.End) {
                Text(trailingLabel, style = LearnRunTheme.typography.micro, color = LearnRunTheme.colors.textStrong)
                Text(
                    text = stringResource(R.string.prerun_pace_range, time.pace(trailingFast), time.pace(trailingSlow)),
                    style = LearnRunTheme.typography.numberSmall,
                    color = LearnRunTheme.colors.primaryText,
                    modifier = Modifier.padding(top = LearnRunTheme.spacing.xxs),
                )
            }
        },
    )
}

@Composable
private fun MapCard(state: PreRunStartUiState) {
    LearnRunCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues()) {
        Box(Modifier.fillMaxWidth().height(LearnRunTheme.sizes.mapPreview)) {
            RunMap(
                meters = 0,
                dot =
                    when (state.gps) {
                        GpsStatus.READY -> RunMapDot.PIN
                        GpsStatus.SEARCHING, GpsStatus.SLOW -> RunMapDot.SEARCH
                        else -> RunMapDot.NONE
                    },
                contentDescription = stringResource(R.string.prerun_map_description),
                tag = stringResource(R.string.prerun_map_tag_me),
                fade = false,
                padTop = RunMapDefaults.CardPadding,
                padBottom = RunMapDefaults.CardPadding,
                modifier = Modifier.fillMaxSize(),
            )
            WindCard(state.wind, Modifier.align(Alignment.TopEnd).padding(LearnRunTheme.spacing.md))
            GpsTag(state, Modifier.align(Alignment.BottomStart).padding(LearnRunTheme.spacing.md))
        }
    }
}

@Composable
private fun WindCard(
    wind: WindUi,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.segmentOption
    Row(
        modifier =
            modifier
                .clip(shape)
                .background(colors.surface)
                .padding(start = LearnRunTheme.spacing.sm, end = LearnRunTheme.spacing.md)
                .padding(vertical = LearnRunTheme.spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (wind is WindUi.Loaded) {
            Box(
                Modifier.clip(shape).background(colors.surfaceTint).padding(LearnRunTheme.spacing.xs),
            ) {
                Icon(
                    painter = painterResource(DesignR.drawable.ic_lucide_arrow_up),
                    contentDescription = null,
                    tint = colors.primaryText,
                    modifier = Modifier.size(LearnRunTheme.sizes.icon).rotate(((wind.directionDegrees + 180) % 360).toFloat()),
                )
            }
            Column {
                val directions = stringArrayResource(R.array.prerun_wind_directions)
                Text(
                    text =
                        buildAnnotatedString {
                            append(directions[directionIndex(wind.directionDegrees, directions.size)])
                            append(" ")
                            withStyle(SpanStyle(fontFamily = LearnRunTheme.typography.numberSmall.fontFamily)) {
                                append("${wind.speedMps}")
                            }
                            append(" m/s")
                        },
                    style = LearnRunTheme.typography.label,
                    color = colors.textPrimary,
                )
                Text(wind.detail, style = LearnRunTheme.typography.caption, color = colors.textSecondary)
            }
        } else {
            Text(
                text =
                    if (wind == WindUi.Loading) {
                        stringResource(R.string.prerun_wind_loading)
                    } else {
                        PreRunPhrases.text(PreRunPhrases.WEATHER_UNAVAILABLE)
                    },
                style = LearnRunTheme.typography.caption,
                color = colors.textSecondary,
            )
        }
    }
}

private fun directionIndex(
    degrees: Double,
    count: Int,
): Int {
    val sector = 360.0 / count
    return (((degrees + sector / 2) % 360) / sector).toInt() % count
}

@Composable
private fun GpsTag(
    state: PreRunStartUiState,
    modifier: Modifier = Modifier,
) {
    val accuracy = state.gpsAccuracyMeters
    when (state.gps) {
        GpsStatus.READY -> {
            LearnRunTag(
                text = stringResource(R.string.prerun_gps_ready_tag, PreRunPhrases.text(PreRunPhrases.GPS_READY), accuracy ?: 0),
                tone = LearnRunTagTone.SUCCESS,
                showDot = true,
                modifier = modifier,
            )
        }

        GpsStatus.SEARCHING, GpsStatus.SLOW -> {
            val phrase = PreRunPhrases.text(if (state.gps == GpsStatus.SLOW) PreRunPhrases.GPS_SLOW else PreRunPhrases.GPS_SEARCHING)
            LearnRunTag(
                text = if (accuracy != null) stringResource(R.string.prerun_gps_accuracy, phrase, accuracy) else phrase,
                tone = LearnRunTagTone.WARNING,
                showDot = true,
                modifier = modifier,
            )
        }

        GpsStatus.NOT_USED -> {
            LearnRunTag(stringResource(R.string.prerun_gps_watch), modifier = modifier)
        }

        GpsStatus.PERMISSION_REQUIRED, GpsStatus.LOCATION_OFF -> {
            LearnRunTag(stringResource(R.string.prerun_gps_unavailable), modifier = modifier, showDot = true)
        }
    }
}

@Composable
private fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = LearnRunTheme.typography.title,
        color = LearnRunTheme.colors.textPrimary,
        modifier = modifier.semantics { heading() },
    )
}

@Composable
private fun FieldLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(text, style = LearnRunTheme.typography.labelSmall, color = LearnRunTheme.colors.textSecondary, modifier = modifier)
}

@Composable
private fun TodayRunSection(
    state: PreRunStartUiState,
    onAction: (PreRunStartAction) -> Unit,
) {
    val time = LocalTimeFormatter.current
    LearnRunCard(Modifier.fillMaxWidth()) {
        SectionTitle(stringResource(R.string.prerun_section_today))
        Spacer(Modifier.height(LearnRunTheme.spacing.md))
        LearnRunSegmented(
            options =
                stageKinds.map { kind ->
                    LearnRunSegmentOption(kindLabel(kind), enabled = kind != RunKind.INTERVAL || state.intervalAvailable)
                },
            selectedIndex = stageKinds.indexOf(state.kind).takeIf { it >= 0 },
            onSelect = { onAction(PreRunStartAction.SelectKind(stageKinds[it])) },
            style = LearnRunSegmentStyle.PRIMARY,
        )
        val interval = state.interval
        if (state.kind == RunKind.INTERVAL && interval != null) {
            IntervalComposition(interval)
        } else {
            Spacer(Modifier.height(LearnRunTheme.spacing.section))
            InsetRow(
                label = stringResource(R.string.prerun_stage_label),
                hint = stringResource(R.string.prerun_stage_hint),
                background = LearnRunTheme.colors.field,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(DesignR.drawable.ic_lucide_lock),
                        contentDescription = null,
                        tint = LearnRunTheme.colors.textDisabled,
                        modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
                    )
                    Text(
                        stringResource(R.string.prerun_stage_value, state.stage),
                        style = LearnRunTheme.typography.numberMedium,
                        color = LearnRunTheme.colors.textPrimary,
                    )
                }
            }
            Spacer(Modifier.height(LearnRunTheme.spacing.section))
            InsetRow(
                label = stringResource(R.string.prerun_pace_label),
                hint = stringResource(R.string.prerun_pace_hint, state.goalMinutes),
                background = LearnRunTheme.colors.surfaceTint,
            ) {
                Text(
                    stringResource(R.string.prerun_pace_range_spaced, time.pace(state.paceFastSecPerKm), time.pace(state.paceSlowSecPerKm)),
                    style = LearnRunTheme.typography.numberMedium,
                    color = LearnRunTheme.colors.primaryText,
                )
            }
        }
    }
}

@Composable
private fun InsetRow(
    label: String,
    hint: String,
    background: Color,
    value: @Composable () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.inset)
                .background(background)
                .padding(horizontal = LearnRunTheme.spacing.section, vertical = LearnRunTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = LearnRunTheme.typography.labelSmall, color = LearnRunTheme.colors.textStrong)
            Text(
                hint,
                style = LearnRunTheme.typography.caption,
                color = LearnRunTheme.colors.textSecondary,
                modifier = Modifier.padding(top = LearnRunTheme.spacing.xxs),
            )
        }
        value()
    }
}

@Composable
private fun ColumnScope.IntervalComposition(interval: IntervalCompositionUi) {
    val colors = LearnRunTheme.colors
    val time = LocalTimeFormatter.current
    Row(Modifier.fillMaxWidth().padding(top = LearnRunTheme.spacing.lg, bottom = LearnRunTheme.spacing.xxs)) {
        Text(
            stringResource(R.string.prerun_interval_title),
            style = LearnRunTheme.typography.label,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Text(
            stringResource(R.string.prerun_interval_total, interval.totalMinutes),
            style = LearnRunTheme.typography.caption,
            color = colors.textSecondary,
        )
    }
    interval.rows.forEach { row ->
        val (name, swatch) =
            when (row.segment) {
                IntervalSegment.WARMUP -> stringResource(R.string.prerun_interval_warmup) to colors.intervalWarmup
                IntervalSegment.FAST -> stringResource(R.string.prerun_interval_fast) to colors.intervalFast
                IntervalSegment.EASY -> stringResource(R.string.prerun_interval_easy) to colors.intervalEasy
                IntervalSegment.COOLDOWN -> stringResource(R.string.prerun_interval_cooldown) to colors.intervalWarmup
            }
        val (target, targetColor) =
            when {
                row.paceFastSecPerKm != null -> {
                    stringResource(R.string.prerun_pace_range, time.pace(row.paceFastSecPerKm), time.pace(row.paceSlowSecPerKm)) to
                        colors.accentText
                }

                row.segment == IntervalSegment.EASY -> {
                    stringResource(R.string.prerun_interval_walk_ok) to colors.successText
                }

                else -> {
                    stringResource(R.string.prerun_interval_relaxed) to colors.textSecondary
                }
            }
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = LearnRunTheme.spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(LearnRunTheme.sizes.swatch)
                    .clip(LearnRunTheme.shapes.swatch)
                    .background(swatch)
                    .padding(bottom = LearnRunTheme.spacing.xxs)
                    .clip(LearnRunTheme.shapes.swatch)
                    .background(swatch.copy(alpha = SWATCH_FACE_ALPHA).compositeOver(colors.surface)),
            )
            Text(name, style = LearnRunTheme.typography.label, color = colors.textPrimary)
            Text(
                text =
                    if (row.repetitions != null) {
                        stringResource(R.string.prerun_interval_repeat, row.minutes, row.repetitions)
                    } else {
                        stringResource(R.string.prerun_interval_minutes, row.minutes)
                    },
                style = LearnRunTheme.typography.bodySmall,
                color = colors.textStrong,
                modifier = Modifier.weight(1f),
            )
            Text(target, style = LearnRunTheme.typography.labelSmall, color = targetColor)
        }
        Box(Modifier.fillMaxWidth().height(Dp.Hairline).background(colors.line))
    }
    Column(
        modifier =
            Modifier
                .padding(top = LearnRunTheme.spacing.md)
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.inset)
                .background(colors.surfaceTint)
                .padding(horizontal = LearnRunTheme.spacing.section, vertical = LearnRunTheme.spacing.md),
    ) {
        Text(stringResource(R.string.prerun_interval_complete_title), style = LearnRunTheme.typography.label, color = colors.primaryText)
        Text(
            stringResource(R.string.prerun_interval_complete_detail, interval.workSegments),
            style = LearnRunTheme.typography.caption,
            color = colors.textSecondary,
            modifier = Modifier.padding(top = LearnRunTheme.spacing.xxs),
        )
    }
}

@Composable
private fun BodySection(
    state: PreRunStartUiState,
    onAction: (PreRunStartAction) -> Unit,
) {
    val colors = LearnRunTheme.colors
    LearnRunCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(stringResource(R.string.prerun_section_body), Modifier.weight(1f))
            if (state.checkInDone) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(DesignR.drawable.ic_lucide_check),
                        contentDescription = null,
                        tint = colors.successText,
                        modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
                    )
                    Text(stringResource(R.string.prerun_answered), style = LearnRunTheme.typography.micro, color = colors.successText)
                }
            }
        }
        FieldLabel(stringResource(R.string.prerun_pain_question), Modifier.padding(top = LearnRunTheme.spacing.section))
        LearnRunSegmented(
            options =
                listOf(stringResource(R.string.prerun_pain_no), stringResource(R.string.prerun_pain_yes)).map { LearnRunSegmentOption(it) },
            selectedIndex =
                when (state.pain) {
                    false -> 0
                    true -> 1
                    null -> null
                },
            onSelect = { onAction(PreRunStartAction.SelectPain(it == 1)) },
            modifier = Modifier.padding(top = LearnRunTheme.spacing.sm),
        )
        // FR-007: 통증이 있으면 한 번 안내하고 달리기는 막지 않는다.
        if (state.pain == true) {
            Notice(PreRunPhrases.text(PreRunPhrases.PAIN_NOTICE), Modifier.padding(top = LearnRunTheme.spacing.sm))
        }
        FieldLabel(stringResource(R.string.prerun_fatigue), Modifier.padding(top = LearnRunTheme.spacing.lg))
        LearnRunSegmented(
            options = (1..5).map { LearnRunSegmentOption("$it") },
            selectedIndex = state.fatigue?.minus(1),
            onSelect = { onAction(PreRunStartAction.SelectFatigue(it + 1)) },
            style = LearnRunSegmentStyle.PRIMARY,
            numeric = true,
            modifier = Modifier.padding(top = LearnRunTheme.spacing.sm),
        )
        Row(Modifier.fillMaxWidth().padding(top = LearnRunTheme.spacing.xs)) {
            Text(
                stringResource(R.string.prerun_fatigue_low),
                style = LearnRunTheme.typography.caption,
                color = colors.textSecondary,
                modifier = Modifier.weight(1f),
            )
            Text(stringResource(R.string.prerun_fatigue_high), style = LearnRunTheme.typography.caption, color = colors.textSecondary)
        }
    }
}

@Composable
private fun Notice(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = LearnRunTheme.typography.labelSmall,
        color = LearnRunTheme.colors.warningText,
        modifier =
            modifier
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.inset)
                .background(LearnRunTheme.colors.warningBackground)
                .padding(horizontal = LearnRunTheme.spacing.section, vertical = LearnRunTheme.spacing.md),
    )
}

@Composable
private fun MethodSection(
    state: PreRunStartUiState,
    onAction: (PreRunStartAction) -> Unit,
) {
    val colors = LearnRunTheme.colors
    LearnRunCard(Modifier.fillMaxWidth()) {
        if (!state.methodExpanded) {
            MethodSummary(state, onExpand = { onAction(PreRunStartAction.ExpandMethod) })
            return@LearnRunCard
        }
        SectionTitle(stringResource(R.string.prerun_section_method))
        LearnRunSegmented(
            options =
                runModes.map { mode ->
                    val locked = state.isModeLocked(mode)
                    LearnRunSegmentOption(
                        label = modeLabel(mode),
                        enabled = !locked,
                        icon = if (locked && mode == RunMode.WATCH) DesignR.drawable.ic_lucide_lock else null,
                    )
                },
            selectedIndex = state.runMode?.let(runModes::indexOf),
            onSelect = { onAction(PreRunStartAction.SelectMode(runModes[it])) },
            modifier = Modifier.padding(top = LearnRunTheme.spacing.md),
        )
        lockPhrase(state.modeLock)?.let { phrase ->
            Text(
                PreRunPhrases.text(phrase),
                style = LearnRunTheme.typography.labelSmall,
                color = colors.warningText,
                modifier = Modifier.padding(top = LearnRunTheme.spacing.sm),
            )
        }
        // FR-012: 휴대폰만일 때만 휴대폰 위치를 받는다.
        if (state.runMode == RunMode.PHONE) {
            FieldLabel(stringResource(R.string.prerun_position), Modifier.padding(top = LearnRunTheme.spacing.lg))
            LearnRunSegmented(
                options = phonePositions.map { LearnRunSegmentOption(positionLabel(it)) },
                selectedIndex = state.phonePosition?.let(phonePositions::indexOf),
                onSelect = { onAction(PreRunStartAction.SelectPosition(phonePositions[it])) },
                modifier = Modifier.padding(top = LearnRunTheme.spacing.sm),
            )
            Text(
                PreRunPhrases.text(PreRunPhrases.CADENCE_POSITION_NOTICE),
                style = LearnRunTheme.typography.caption,
                color = colors.textSecondary,
                modifier = Modifier.padding(top = LearnRunTheme.spacing.sm),
            )
        }
        Box(
            Modifier
                .padding(top = LearnRunTheme.spacing.lg)
                .fillMaxWidth()
                .height(Dp.Hairline)
                .background(colors.line),
        )
        Row(Modifier.padding(top = LearnRunTheme.spacing.lg), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.prerun_auto_pause), style = LearnRunTheme.typography.label, color = colors.textPrimary)
                Text(
                    stringResource(R.string.prerun_auto_pause_hint),
                    style = LearnRunTheme.typography.caption,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(top = LearnRunTheme.spacing.xxs),
                )
            }
            LearnRunSwitch(checked = state.autoPause, onCheckedChange = { onAction(PreRunStartAction.SetAutoPause(it)) })
        }
    }
}

@Composable
private fun MethodSummary(
    state: PreRunStartUiState,
    onExpand: () -> Unit,
) {
    val parts =
        buildList {
            state.runMode?.let { add(modeLabel(it)) }
            if (state.runMode == RunMode.PHONE) state.phonePosition?.let { add(positionLabel(it)) }
            add(stringResource(if (state.autoPause) R.string.prerun_auto_pause_on else R.string.prerun_auto_pause_off))
        }
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onExpand),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            SectionTitle(stringResource(R.string.prerun_section_method))
            Text(
                parts.joinToString(" · "),
                style = LearnRunTheme.typography.bodySmall,
                color = LearnRunTheme.colors.textSecondary,
                modifier = Modifier.padding(top = LearnRunTheme.spacing.xxs),
            )
        }
        Text(
            stringResource(R.string.prerun_method_change),
            style = LearnRunTheme.typography.label,
            color = LearnRunTheme.colors.primaryText,
        )
    }
}

@Composable
private fun StartFooter(
    state: PreRunStartUiState,
    onStart: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val (status, statusColor) =
        when {
            !state.checkInDone -> stringResource(R.string.prerun_status_checkin) to colors.textSecondary
            state.positionNeeded -> stringResource(R.string.prerun_status_position) to colors.textSecondary
            state.runMode == RunMode.WATCH -> PreRunPhrases.text(PreRunPhrases.WATCH_START) to colors.textSecondary
            state.gps == GpsStatus.READY -> stringResource(R.string.prerun_status_ready) to colors.successText
            state.gps == GpsStatus.SLOW -> PreRunPhrases.text(PreRunPhrases.GPS_SLOW) to colors.warningText
            else -> stringResource(R.string.prerun_status_wait_gps) to colors.textSecondary
        }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = LearnRunTheme.spacing.xl, vertical = LearnRunTheme.spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(status, style = LearnRunTheme.typography.labelSmall, color = statusColor)
        Spacer(Modifier.height(LearnRunTheme.spacing.md))
        LearnRunKeycapButton(
            text = stringResource(if (state.runMode == RunMode.WATCH) R.string.prerun_send_to_watch else R.string.prerun_start),
            onClick = onStart,
            enabled = state.canStart,
            leadingIcon = DesignR.drawable.ic_lucide_play,
        )
    }
}

@Composable
internal fun kindLabel(kind: RunKind): String =
    stringResource(
        when (kind) {
            RunKind.INTERVAL -> R.string.prerun_kind_interval
            RunKind.CHALLENGE -> R.string.prerun_kind_challenge
            else -> R.string.prerun_kind_maintenance
        },
    )

@Composable
private fun modeLabel(mode: RunMode): String =
    stringResource(
        when (mode) {
            RunMode.PHONE -> R.string.prerun_mode_phone
            RunMode.PHONE_WATCH -> R.string.prerun_mode_phone_watch
            RunMode.WATCH -> R.string.prerun_mode_watch
        },
    )

@Composable
private fun positionLabel(position: PhonePosition): String =
    stringResource(
        when (position) {
            PhonePosition.POCKET -> R.string.prerun_position_pocket
            PhonePosition.ARMBAND -> R.string.prerun_position_armband
            PhonePosition.HAND -> R.string.prerun_position_hand
        },
    )

private fun lockPhrase(lock: RunModeLock?): String? =
    when (lock) {
        RunModeLock.INTERVAL_NEEDS_PHONE -> PreRunPhrases.INTERVAL_NEEDS_PHONE_LOCK
        RunModeLock.ASSESSMENT_NEEDS_PHONE -> PreRunPhrases.ASSESSMENT_NEEDS_PHONE_LOCK
        RunModeLock.WATCH_PERMISSION -> PreRunPhrases.WATCH_PERMISSION_LOCK
        RunModeLock.WATCH_DISCONNECTED -> PreRunPhrases.WATCH_DISCONNECTED_LOCK
        RunModeLock.WATCH_NOT_CONNECTED, null -> null
    }

@Preview(name = "기록 도전 · GPS 찾는 중 (218:2)", heightDp = 1460)
@Composable
private fun PreRunStartChallengePreview() {
    LearnRunTheme { PreRunStartScreen(PreRunSamples.challengeSearching, onAction = {}) }
}

@Preview(name = "인터벌 · GPS 잡힘 (219:2)", heightDp = 1620)
@Composable
private fun PreRunStartIntervalPreview() {
    LearnRunTheme { PreRunStartScreen(PreRunSamples.intervalReady, onAction = {}) }
}

@Preview(name = "방식 접힘 · 통증 있음", heightDp = 1300)
@Composable
private fun PreRunStartCollapsedPreview() {
    LearnRunTheme { PreRunStartScreen(PreRunSamples.collapsedWithPain, onAction = {}) }
}
