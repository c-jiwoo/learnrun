package com.learnrun.feature.report

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.report.usecase.MilestoneForRun

/**
 * 비교 대상 축하(T046, FR-011). 011 누적 거리 이정표 중 이번에 처음 넘은 대상 하나를 보인다.
 * 대상 고르기와 축하 처리(`markCelebrated` → 011 `MARK_CELEBRATED` sync)는 `MilestoneCelebration`이 하고,
 * 이 블록은 처음 그려진 뒤 [onShown]을 한 번 부른다. 009 전용 축하 저장소·API는 없다.
 */
@Composable
fun CelebrationBanner(
    milestone: MilestoneForRun,
    onShown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shown by rememberUpdatedState(onShown)
    LaunchedEffect(milestone.targetKey) { shown() }
    LearnRunCard(modifier = modifier.testTag(ResultTestTags.CELEBRATION)) {
        Text(
            text = stringResource(R.string.report_celebration_title),
            style = LearnRunTheme.typography.title,
            color = LearnRunTheme.colors.accentText,
        )
        Text(
            text = stringResource(R.string.report_celebration_message, milestone.targetName),
            style = LearnRunTheme.typography.body,
            color = LearnRunTheme.colors.textSecondary,
        )
    }
}
