package com.learnrun.feature.assessment

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.animatedProgress
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.designsystem.R as DesignR

// 첫 측정·추천은 늘 1단계(도시)에서 출발한다.
internal const val FIRST_STAGE = 1

// 원본 sky-city 그라데이션 위치. 위 절반은 지형 하늘, 아래로 화면 바탕에 녹아든다.
private const val SKY_MIDDLE_STOP = 0.28f
private const val SKY_HORIZON_STOP = 0.5f
private const val SKY_SCREEN_STOP = 0.66f

/** 1단계 지형(도시) 하늘. 위에서 아래로 하늘 → 지평선 → 화면 바탕 → 흰색으로 옅어진다. */
@Composable
internal fun firstZoneSky(): Brush {
    val zone = LearnRunTheme.zones.forStage(FIRST_STAGE)
    val colors = LearnRunTheme.colors
    return Brush.verticalGradient(
        0f to zone.skyTop,
        SKY_MIDDLE_STOP to zone.skyMiddle,
        SKY_HORIZON_STOP to zone.skyHorizon,
        SKY_SCREEN_STOP to colors.screen,
        1f to colors.surface,
    )
}

/**
 * 003 결과·추천 화면 뼈대. [background] 위에서 [content]를 세로로 스크롤하고 [bottom] 버튼을 맨 아래에 둔다.
 * 내용이 화면보다 짧으면 버튼을 바닥에 붙이고, 길면 내용 뒤에 이어 스크롤한다.
 * [pinBottom]이 true면 버튼을 스크롤 밖 화면 아래에 고정하고 그 위 내용만 스크롤한다. 버튼 영역은 화면 높이의 절반까지만 쓴다.
 * [content]는 보이는 화면 전체 높이(고정 버튼 영역 포함)를 받아 디오라마 높이를 화면 비율로 정한다.
 */
@Composable
internal fun AssessmentDioramaFrame(
    background: Brush,
    modifier: Modifier = Modifier,
    // true면 [bottom]을 스크롤 밖 화면 아래에 고정한다. 내용이 길어 버튼이 첫 화면 밖으로 밀리는 화면에 쓴다.
    pinBottom: Boolean = false,
    bottom: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.(viewportHeight: Dp) -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    BoxWithConstraints(modifier = modifier.fillMaxSize().background(background).safeDrawingPadding()) {
        val viewport = maxHeight
        if (pinBottom) {
            PinnedBottomLayout(viewport, bottom, content)
            return@BoxWithConstraints
        }
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = viewport)
                    .padding(bottom = spacing.xxl),
        ) {
            content(viewport)
            Spacer(Modifier.weight(1f))
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.xl).padding(top = spacing.xl),
                verticalArrangement = Arrangement.spacedBy(spacing.md),
                content = bottom,
            )
        }
    }
}

/**
 * 버튼을 화면 아래에 고정하고 내용만 스크롤한다. 버튼 위에 바탕색으로 녹는 띠를 두어 내용이 버튼 뒤로 자연스럽게 사라진다.
 * 첫 측정 뒤 시작 스테이지 화면에서 '시작'이 두 번 스크롤해야 보이던 문제(S15P31E104-587, QA F27) 때문에 둔다.
 */
@Composable
private fun PinnedBottomLayout(
    viewport: Dp,
    bottom: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.(viewportHeight: Dp) -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    val surface = LearnRunTheme.colors.surface
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                content(viewport)
                // 끝까지 내려도 마지막 항목이 띠 아래에 걸리지 않게 띠 높이만큼 비운다. 스크롤 modifier 뒤 padding으로 두면
                // 접근성 '보이게 스크롤'이 그 padding을 뺀 영역을 화면으로 보고, 끝에 걸린 항목에서 끝나지 않는다.
                Spacer(Modifier.height(spacing.xl))
            }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(spacing.xl)
                    .background(Brush.verticalGradient(listOf(surface.copy(alpha = 0f), surface))),
            )
        }
        // 큰 글꼴·가로 화면에서 버튼 영역이 화면을 다 차지해 내용이 사라지지 않게 화면 높이의 절반까지만 쓰고, 넘으면 버튼 영역만 스크롤한다.
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = viewport * PINNED_BOTTOM_MAX_RATIO)
                    .background(surface)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.xl)
                    .padding(bottom = spacing.xxl),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
            content = bottom,
        )
    }
}

// 고정한 버튼 영역이 쓸 수 있는 화면 높이 비율. 나머지는 내용이 쓴다.
private const val PINNED_BOTTOM_MAX_RATIO = 0.5f

/** 장면 하늘에 번지는 흐린 타원 빛(원본 장면의 흰 블러 원). 값은 모두 장면 너비·높이에 대한 비율이다. */
internal data class SceneGlow(
    val centerX: Float,
    val centerY: Float,
    val radius: Float,
    val squash: Float,
    val alpha: Float = GLOW_ALPHA,
)

private const val GLOW_ALPHA = 0.65f

/** 장면 뒤에 [color]로 [glow] 빛을 깐다. */
internal fun Modifier.sceneGlow(
    color: Color,
    glow: SceneGlow,
): Modifier =
    drawBehind {
        val center = Offset(size.width * glow.centerX, size.height * glow.centerY)
        val radius = size.width * glow.radius
        withTransform({ scale(1f, glow.squash, center) }) {
            drawCircle(
                brush = Brush.radialGradient(listOf(color.copy(alpha = glow.alpha), color.copy(alpha = 0f)), center, radius),
                radius = radius,
                center = center,
            )
        }
    }

/** 옅은 강조 바탕에 아이콘을 앞세운 안내 상자(원본의 체감 강도 안내 칸). */
@Composable
internal fun AssessmentNote(
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int = DesignR.drawable.ic_lucide_info,
    content: @Composable ColumnScope.() -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.inset)
                .background(LearnRunTheme.colors.surfaceTint)
                .padding(horizontal = spacing.md, vertical = spacing.md),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = LearnRunTheme.colors.primaryText,
            modifier = Modifier.padding(top = spacing.xxs).size(LearnRunTheme.sizes.iconSmall),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs), content = content)
    }
}

// 첫 실행 진행 막대 칸 수. 측정 결과·추천은 마지막(5번째) 칸이다.
private const val FIRST_RUN_STEPS = 5

/** 원본 화면은 위 48(상태 표시줄 자리) 아래부터 뒤로 키·알약을 둔다. 시스템 인셋은 [AssessmentDioramaFrame]이 따로 뺀다. */
@Composable
internal fun assessmentTopBarGap(): Dp = LearnRunTheme.spacing.xxl * 2

/** 받은 XP를 보라 그라데이션 알약에 적는다. */
@Composable
internal fun XpTag(
    xp: Int,
    modifier: Modifier = Modifier,
) {
    Text(
        text = stringResource(R.string.assessment_xp, xp),
        style = LearnRunTheme.typography.numberSmall,
        color = LearnRunTheme.colors.onAccent,
        modifier =
            modifier
                .clip(LearnRunTheme.shapes.pill)
                .background(LearnRunTheme.colors.primary.brush())
                .padding(horizontal = LearnRunTheme.spacing.md, vertical = LearnRunTheme.spacing.sm),
    )
}

/** 뒤로 키([onBack]이 있을 때)와 첫 실행 진행 막대. 앞 칸은 지난 색, 마지막 칸은 주요 색으로 채워진다. */
@Composable
internal fun AssessmentStepBar(
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.pill
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = LearnRunTheme.spacing.xl).padding(top = assessmentTopBarGap()),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.section),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            LearnRunRoundIconButton(
                icon = DesignR.drawable.ic_lucide_chevron_left,
                contentDescription = stringResource(R.string.assessment_back),
                onClick = onBack,
            )
        }
        Row(
            modifier = Modifier.weight(1f).heightIn(min = LearnRunTheme.sizes.roundButton),
            horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(FIRST_RUN_STEPS) { index ->
                val last = index == FIRST_RUN_STEPS - 1
                Box(
                    Modifier
                        .weight(1f)
                        .height(LearnRunTheme.sizes.progressBar)
                        .clip(shape)
                        .background(colors.glass),
                ) {
                    val fill by animatedProgress(target = 1f, initial = if (last) 0f else 1f)
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(fill)
                            .clip(shape)
                            .background(if (last) colors.primary.brush() else SolidColor(colors.progressDone)),
                    )
                }
            }
        }
    }
}
