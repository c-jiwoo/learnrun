package com.learnrun.feature.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunStepProgress
import com.learnrun.core.designsystem.component.diorama.FirstRunScaffold
import com.learnrun.core.designsystem.component.diorama.FirstRunScene
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.designsystem.R as DesignR

/**
 * 온보딩 단계 화면 틀. 맨 위 디오라마 [scene]에 질문 진행 막대를 올리고, 아래에 [content]와 다음 키를 둔다.
 * 다음 키는 내용 맨 끝에 두어 같이 스크롤하고, 내용이 짧으면 화면 맨 아래에 붙인다.
 * 진행 막대는 화면이 있는 단계([OnboardingRoutes.STEPS]) 가운데 [step]의 차례를 보여 준다. [onBack]이 있으면 막대 왼쪽에 뒤로 키를 둔다.
 * [centered]는 제목 아래 남는 세로 공간 가운데에 둔다([FirstRunScaffold]의 centered).
 */
@Composable
internal fun OnboardingFrame(
    step: OnboardingStep,
    scene: FirstRunScene,
    bottomBar: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    centered: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val total = OnboardingRoutes.STEPS.size
    val index = OnboardingRoutes.STEPS.indexOf(step).coerceAtLeast(0)
    FirstRunScaffold(
        scene = scene,
        modifier = modifier,
        topBar = {
            if (onBack != null) {
                LearnRunRoundIconButton(
                    icon = DesignR.drawable.ic_lucide_chevron_left,
                    contentDescription = stringResource(R.string.onboarding_back),
                    onClick = onBack,
                    modifier = Modifier.testTag(OnboardingTestTags.BACK),
                )
            }
            LearnRunStepProgress(
                total = total,
                current = index,
                label = stringResource(R.string.onboarding_progress, index + 1, total),
                modifier = Modifier.weight(1f),
            )
        },
        bottomBar = bottomBar,
        bottomBarInScroll = true,
        centered = centered,
        content = content,
    )
}

/** 다음 키. 저장 중이거나 값을 아직 못 읽었으면 [enabled]를 끈다. */
@Composable
internal fun OnboardingNextButton(
    enabled: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    LearnRunKeycapButton(
        text = stringResource(R.string.onboarding_next),
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.testTag(tag),
    )
}

/** 고르지 않았거나 저장에 실패했을 때의 안내 한 줄. */
@Composable
internal fun OnboardingNotice(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = LearnRunTheme.typography.bodySmall,
        color = LearnRunTheme.colors.cautionText,
        modifier = modifier.padding(horizontal = LearnRunTheme.spacing.sm),
    )
}

/**
 * 온보딩 질문 제목(큰 제목)과 한두 줄 설명. 카드보다 조금 안쪽에서 시작한다.
 * 첫 실행 공용 [com.learnrun.core.designsystem.component.diorama.FirstRunHeading]보다 제목이 크다(Figma 206~210).
 */
@Composable
internal fun OnboardingHeading(
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = LearnRunTheme.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs + LearnRunTheme.spacing.xs),
    ) {
        Text(
            text = title,
            style = LearnRunTheme.typography.headlineLarge,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.semantics { heading() },
        )
        if (message != null) {
            // 시안 설명은 13sp에 줄 간격이 넉넉하다(본문 줄 높이).
            Text(
                text = message,
                style = LearnRunTheme.typography.bodySmall.copy(lineHeight = LearnRunTheme.typography.body.lineHeight),
                color = LearnRunTheme.colors.textSecondary,
            )
        }
    }
}
