package com.learnrun.feature.assessment

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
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
 * [content]는 보이는 화면 높이를 받아 디오라마 높이를 화면 비율로 정한다.
 */
@Composable
internal fun AssessmentDioramaFrame(
    background: Brush,
    modifier: Modifier = Modifier,
    bottom: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.(viewportHeight: Dp) -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    BoxWithConstraints(modifier = modifier.fillMaxSize().background(background).safeDrawingPadding()) {
        val viewport = maxHeight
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
