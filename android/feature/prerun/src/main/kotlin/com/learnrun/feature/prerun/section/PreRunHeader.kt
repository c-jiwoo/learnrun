package com.learnrun.feature.prerun.section

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.format.TimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.feature.prerun.R
import java.math.BigDecimal

private const val MS_PER_MINUTE = 60_000L

/**
 * 시작 화면 맨 위 뒤로 키와 제목(시안 218:2·219:2). 004가 확정한 목표를 제목에, 이번 주 회차·종류를 윗줄에, 목표 페이스를 오른쪽에 둔다.
 * 인터벌이면 제목을 전체 시간으로, 오른쪽을 빠른 구간 페이스로 바꾼다.
 */
@Composable
fun PreRunHeader(
    state: PreRunState?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val formatter = LocalTimeFormatter.current
    val target = state?.resolvedTarget?.takeIf { state.screenMode == PreRunScreenMode.STAGE }
    val interval = state?.intervalPlan?.takeIf { target != null }
    val goal = target?.let { goalText(it.goal, formatter) }
    val stage = target?.let { it.challengeStageNumber.takeIf { _ -> it.kind == RunSlotKind.CHALLENGE } ?: it.selectedStageNumber }
    val week = state?.weekOrdinal
    val title =
        when {
            interval != null -> stringResource(R.string.start_title_interval, (interval.totalPlannedMs / MS_PER_MINUTE).toInt())
            stage != null && goal != null -> stringResource(R.string.start_title, stage, goal)
            else -> stringResource(if (state == null) R.string.prerun_section_today_run else R.string.start_title_ready)
        }
    val eyebrow =
        when {
            target == null -> {
                null
            }

            interval != null -> {
                if (week != null) {
                    stringResource(R.string.start_eyebrow_interval, week, target.selectedStageNumber)
                } else {
                    stringResource(R.string.start_eyebrow_interval_no_week, target.selectedStageNumber)
                }
            }

            else -> {
                val kind = kindLabel(target.kind)
                if (week != null) stringResource(R.string.start_eyebrow, week, kind) else kind
            }
        }
    val fastPace = interval?.segments?.firstOrNull { it.kind == SegmentKind.FAST }?.targetPace
    val pace = fastPace ?: target?.paceRange
    LearnRunTopBar(
        title = title,
        eyebrow = eyebrow,
        onBack = onBack,
        backContentDescription = stringResource(R.string.start_back),
        horizontalPadding = LearnRunTheme.spacing.screenHorizontal,
        modifier = modifier.padding(top = LearnRunTheme.spacing.lg),
        trailing =
            pace?.let {
                {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            stringResource(if (fastPace != null) R.string.start_trailing_fast else R.string.start_trailing_pace),
                            style = LearnRunTheme.typography.micro,
                            color = LearnRunTheme.colors.textStrong,
                        )
                        Text(
                            stringResource(R.string.start_pace_range, formatter.pace(it.fastSecPerKm), formatter.pace(it.slowSecPerKm)),
                            style = LearnRunTheme.typography.numberSmall,
                            color = LearnRunTheme.colors.primaryText,
                            modifier = Modifier.padding(top = LearnRunTheme.spacing.xxs),
                        )
                    }
                }
            },
    )
}

@Composable
private fun kindLabel(kind: RunSlotKind): String =
    stringResource(
        when (kind) {
            RunSlotKind.MAINTENANCE -> R.string.start_kind_maintenance
            RunSlotKind.CHALLENGE -> R.string.start_kind_challenge
            RunSlotKind.INTERVAL -> R.string.start_kind_interval
        },
    )

internal fun goalText(
    goal: Goal,
    formatter: TimeFormatter,
): String? =
    when (goal.axis) {
        Axis.DURATION -> "${formatter.elapsed(requireNotNull(goal.durationMs))} 이어 달리기"
        Axis.DISTANCE -> "${kilometers(requireNotNull(goal.distanceMeters))}km 달리기"
        Axis.RECORD -> "${kilometers(requireNotNull(goal.distanceMeters))}km · 목표 ${formatter.elapsed(requireNotNull(goal.targetTimeMs))}"
        Axis.WEIGHT -> null
    }

private fun kilometers(meters: Double): String =
    BigDecimal
        .valueOf(meters)
        .movePointLeft(3)
        .stripTrailingZeros()
        .toPlainString()
