package com.learnrun.feature.report

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.learnrun.core.designsystem.component.LearnRunSoftIconTile
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.diorama.Island
import com.learnrun.core.designsystem.component.diorama.StageNode
import com.learnrun.core.designsystem.component.diorama.StageNodeState
import com.learnrun.core.designsystem.component.floating
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.run.RunKind
import java.util.Locale
import com.learnrun.core.designsystem.R as DesignR

// 결과 화면 디오라마 머리와 카드 안 부품. 배치는 ResultScreen이 정한다.

// 원본 섬 칸은 390×310이고 섬은 좌우 40씩 비켜 그린다.
private const val ISLAND_ASPECT = 390f / 310f

// 노드는 섬 윗면 가운데보다 조금 위(섬 칸 높이의 0.4)에 선다.
private const val NODE_CENTER_Y = 0.4f

// 노드는 원본 섬 칸 폭(390)일 때 원래 크기다.
private const val NODE_SCALE_PER_WIDTH = 1f / 390f

// 원본 하늘: 위 하늘 → 지평선 → 화면 바탕. 지평선은 머리 높이의 0.55, 바탕은 끝에서 닿는다.
private const val SKY_MIDDLE_STOP = 0.3f
private const val SKY_HORIZON_STOP = 0.6f

/** 머리 바탕. 지형 하늘색에서 화면 바탕색으로 옅어진다. 단계를 모르면 1단계 지형 하늘을 쓴다. */
@Composable
internal fun resultSky(stage: Int?): Brush {
    val zone = LearnRunTheme.zones.forStage(stage ?: 1)
    return Brush.verticalGradient(
        0f to zone.skyTop,
        SKY_MIDDLE_STOP to zone.skyMiddle,
        SKY_HORIZON_STOP to zone.skyHorizon,
        1f to LearnRunTheme.colors.screen,
    )
}

/** 머리 맨 위 흰 알약. "기록 도전 · 6단계 22분". 종류를 모르면 그리지 않는다. */
@Composable
internal fun HeroChip(
    hero: ResultHero,
    modifier: Modifier = Modifier,
) {
    val kind =
        when (hero.kind) {
            RunKind.MAINTENANCE -> R.string.report_hero_kind_maintenance
            RunKind.CHALLENGE -> R.string.report_hero_kind_challenge
            RunKind.INTERVAL -> R.string.report_hero_kind_interval
            RunKind.ASSESSMENT -> return
        }
    val stage = hero.stage?.let { stringResource(R.string.report_hero_stage, it) }
    val goal =
        hero.goalMinutes?.let { stringResource(R.string.report_hero_goal_minutes, it) }
            ?: hero.goalMeters?.let {
                stringResource(
                    R.string.report_hero_goal_km,
                    String.format(Locale.KOREA, "%.1f", it / METERS_PER_KM),
                )
            }
    val text =
        buildString {
            append(stringResource(kind))
            if (stage != null) {
                append(stringResource(R.string.report_hero_separator))
                append(stage)
                if (goal != null) append(" ").append(goal)
            }
        }
    LearnRunTag(text = text, modifier = modifier)
}

/**
 * 머리 섬. 단계 섬 위에 단계 노드를 세우고, [badge](XP 알약)를 노드 오른쪽 위에 단다.
 * 통과·판정 중은 지금 단계처럼, 미통과는 다음 단계처럼 노드를 그린다. 섬은 장식이라 설명은 단계 번호만 둔다.
 */
@Composable
internal fun HeroIsland(
    stage: Int,
    verdict: Verdict,
    modifier: Modifier = Modifier,
    badge: @Composable () -> Unit = {},
) {
    val nodeState = if (verdict == Verdict.FAILED) StageNodeState.NEXT else StageNodeState.CURRENT
    BoxWithConstraints(modifier = modifier.fillMaxWidth().aspectRatio(ISLAND_ASPECT)) {
        val width = maxWidth
        val height = maxHeight
        Island(
            stage = stage,
            pad = nodeState,
            contentDescription = stringResource(R.string.report_hero_island, stage),
            modifier = Modifier.fillMaxSize().padding(horizontal = LearnRunTheme.spacing.xxl + LearnRunTheme.spacing.lg).floating(),
        )
        StageNode(
            stage = stage,
            state = nodeState,
            scale = width.value * NODE_SCALE_PER_WIDTH,
            modifier = Modifier.align(Alignment.TopCenter).offset(y = height * NODE_CENTER_Y - LearnRunTheme.sizes.choiceTile),
        )
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .offset(
                    x = LearnRunTheme.sizes.squareKey + LearnRunTheme.spacing.lg,
                    y =
                        height * NODE_CENTER_Y - LearnRunTheme.sizes.choiceTile - LearnRunTheme.spacing.md,
                ),
        ) { badge() }
    }
}

/** 목표 대비 비율 막대. [threshold] 자리에 세로 기준선을 긋는다. 통과면 주요 색, 아니면 회색으로 채운다. */
@Composable
internal fun RatioBar(
    ratio: Float?,
    threshold: Float,
    passed: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.pill
    Box(modifier = modifier.fillMaxWidth().height(LearnRunTheme.sizes.gaugeMarkerHeight), contentAlignment = Alignment.CenterStart) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(LearnRunTheme.sizes.runProgressBar)
                .clip(shape)
                .background(colors.surfaceSunken),
        ) {
            if (ratio != null) {
                val fill: Brush = if (passed) colors.primary.brush() else SolidColor(colors.textSecondary.copy(alpha = MUTED_FILL_ALPHA))
                Box(
                    Modifier
                        .fillMaxWidth(ratio.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(shape)
                        .background(fill),
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.fillMaxWidth(threshold.coerceIn(0f, 1f)))
            Box(
                Modifier
                    .offset(x = -LearnRunTheme.sizes.gaugeMarkerBorder)
                    .width(LearnRunTheme.sizes.gaugeMarkerBorder * 2)
                    .height(LearnRunTheme.sizes.gaugeMarkerHeight - LearnRunTheme.spacing.xxs)
                    .clip(shape)
                    .background(if (ratio == null) colors.textSecondary else colors.textPrimary),
            )
        }
    }
}

/** 비율 막대 아래 줄. 왼쪽은 목표 페이스 범위, 기준선 아래에 기준 비율. */
@Composable
internal fun RatioCaption(
    range: String?,
    threshold: Float,
    thresholdPercent: Int,
) {
    val style = LearnRunTheme.typography.caption
    val color = LearnRunTheme.colors.textSecondary
    Box(Modifier.fillMaxWidth()) {
        if (range != null) Text(text = range, style = style, color = color)
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.fillMaxWidth(threshold.coerceIn(0f, 1f)))
            Text(
                text = stringResource(R.string.report_percent, thresholdPercent),
                style = style,
                color = color,
                modifier = Modifier.offset(x = -LearnRunTheme.spacing.sm),
            )
        }
    }
}

/** 판정 카드의 한 줄. 앞의 작은 원이 이 줄이 잘 됐는지([good]) 보여 준다. */
@Composable
internal fun CheckRow(
    good: Boolean?,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = LearnRunTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val (background, tint, icon) =
            when (good) {
                true -> Triple(colors.successBackground, colors.successText, DesignR.drawable.ic_lucide_check)
                false -> Triple(colors.surfaceSunken, colors.textSecondary, DesignR.drawable.ic_lucide_minus)
                null -> Triple(colors.surfaceTint, colors.primaryText, DesignR.drawable.ic_lucide_clock)
            }
        Box(
            Modifier
                .size(LearnRunTheme.sizes.voiceBadge)
                .clip(LearnRunTheme.shapes.circle)
                .background(background),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(LearnRunTheme.sizes.iconSmall))
        }
        content()
    }
}

/** 요약 수치 한 칸. 값 아래에 이름을 작게 쓴다. */
@Composable
internal fun RowScope.StatCell(
    value: AnnotatedString,
    label: String,
) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
        // 숫자가 아닌 값("측정 안 됨")은 작은 글자로 쓴다.
        val number = value.text.firstOrNull()?.isDigit() == true
        Text(
            text = value,
            style = if (number) LearnRunTheme.typography.numberCard else LearnRunTheme.typography.label,
            color = if (number) LearnRunTheme.colors.textPrimary else LearnRunTheme.colors.textSecondary,
            maxLines = 1,
        )
        Text(text = label, style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary, maxLines = 1)
    }
}

/** 숫자 뒤 단위를 작게 붙인다. "2.88 km"처럼 글은 한 덩어리로 읽힌다. */
@Composable
internal fun numberWithUnit(text: String): AnnotatedString {
    val split = text.indexOf(' ')
    if (split < 0) return AnnotatedString(text)
    val unit = LearnRunTheme.typography.labelSmall
    return buildAnnotatedString {
        append(text.substring(0, split))
        withStyle(SpanStyle(fontSize = unit.fontSize, fontFamily = unit.fontFamily, fontWeight = unit.fontWeight)) {
            append(text.substring(split))
        }
    }
}

/** 코치 카드 한 줄. 옅은 아이콘 타일, 색 있는 작은 이름, 본문 순서다. */
@Composable
internal fun CoachRow(
    @DrawableRes icon: Int,
    label: String,
    tone: CoachTone,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LearnRunTheme.colors
    val (background, lip, tint) =
        when (tone) {
            CoachTone.WARM -> Triple(colors.cautionBackground, colors.cautionLip, colors.cautionText)
            CoachTone.BLUE -> Triple(colors.surfaceTint, colors.cardLip, colors.primaryText)
            CoachTone.VIOLET -> Triple(colors.surfaceTint, colors.cardLip, colors.accentText)
        }
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
        LearnRunSoftIconTile(icon = icon, background = background, lip = lip, tint = tint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
            Text(text = label, style = LearnRunTheme.typography.labelSmall, color = tint)
            content()
        }
    }
}

internal enum class CoachTone {
    WARM,
    BLUE,
    VIOLET,
}

/** 목표 페이스 범위 글. 범위가 없으면 null. */
@Composable
internal fun paceRangeText(hero: ResultHero?): String? {
    val pace = hero?.targetPace ?: return null
    val time = LocalTimeFormatter.current
    return stringResource(R.string.report_pace_range, time.pace(pace.fastSecPerKm), time.pace(pace.slowSecPerKm))
}

private const val MUTED_FILL_ALPHA = 0.5f

internal const val METERS_PER_KM = 1_000.0
