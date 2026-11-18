package com.learnrun.feature.prerun.section

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.component.LearnRunTopBarDefaults
import com.learnrun.core.designsystem.format.TimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.feature.prerun.R
import java.math.BigDecimal

/**
 * 시작 화면 맨 위 뒤로 키와 제목(시안 218:2·219:2). 제목에는 고른 단계만 두고, 목표·이번 주 회차·목표 페이스는 [TodayRunCard]가 보여 준다.
 * 측정 모드처럼 스테이지 목표가 없으면 "달리기 준비"를 쓴다.
 */
@Composable
fun PreRunHeader(
    state: PreRunState?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title =
        when (val stage = state?.let(::runStageNumber)) {
            null -> stringResource(R.string.start_title_ready)
            else -> stringResource(R.string.start_title, stage)
        }
    LearnRunTopBar(
        title = title,
        onBack = onBack,
        backContentDescription = stringResource(R.string.start_back),
        // 위·좌우 여백은 다른 하위 화면(운동 목표·프로필 등 LearnRunSettingsPage)과 같게 둬 뒤로 키·제목 줄 자리를 맞춘다(S15P31E104-675).
        // 고정 헤더라 아래 내용과 구분되게 밑 여백을 조금 더 둔다(2026-11-06).
        modifier = modifier.windowInsetsPadding(LearnRunTopBarDefaults.pageTopInsets).padding(bottom = LearnRunTheme.spacing.sm),
    )
}

/** 이번 달리기의 단계. 기록 도전은 도전할 단계, 나머지는 고른 단계다. 스테이지 목표가 없으면 null이다. */
internal fun runStageNumber(state: PreRunState): Int? =
    state.resolvedTarget
        ?.takeIf { state.screenMode == PreRunScreenMode.STAGE }
        ?.let { if (it.kind == RunSlotKind.CHALLENGE) it.challengeStageNumber ?: it.selectedStageNumber else it.selectedStageNumber }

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
