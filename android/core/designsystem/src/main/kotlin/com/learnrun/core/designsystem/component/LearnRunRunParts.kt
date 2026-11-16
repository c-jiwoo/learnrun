package com.learnrun.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlinx.coroutines.launch

// 달리기 화면(006) 전용 부품. 진행 막대, 음성 안내 말풍선, 상태 알약, 안내 카드, 지표 칸, 길게 누르는 키, 지도 손잡이를 둔다.

/** 진행 막대 채움 색. */
enum class LearnRunProgressTone {
    /** 주요 그라데이션. */
    PRIMARY,

    /** 멈춘 동안의 회색. */
    PAUSED,
}

/** 12dp 진행 막대. [progress]는 0~1이고 바뀌면 `motion.medium`으로 따라간다. */
@Composable
fun LearnRunProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    tone: LearnRunProgressTone = LearnRunProgressTone.PRIMARY,
    track: Color = LearnRunTheme.colors.surfaceSunken,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.pill
    val value by animatedProgress(progress, initial = progress)
    val fill: Brush =
        when (tone) {
            LearnRunProgressTone.PRIMARY -> Brush.horizontalGradient(listOf(colors.primary.start, colors.primary.end))
            LearnRunProgressTone.PAUSED -> SolidColor(colors.paused)
        }
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(LearnRunTheme.sizes.runProgressBar)
                .clip(shape)
                .background(track),
    ) {
        if (value > 0f) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(value)
                    .clip(shape)
                    .background(fill),
            )
        }
    }
}

/** 마지막 음성 안내를 보여 주는 검은 말풍선. 왼쪽 동그라미 [badge] 색으로 안내 종류를 구분한다. */
@Composable
fun LearnRunVoiceBubble(
    text: String,
    @DrawableRes icon: Int,
    badge: Color,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val shape = LearnRunTheme.shapes.pill
    Row(
        modifier =
            modifier
                .keycap(shape, colors.textPrimary, LearnRunTheme.elevation.tag)
                .clip(shape)
                .background(colors.inverseSurface)
                .padding(start = spacing.sm, end = spacing.lg, top = spacing.sm, bottom = spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(LearnRunTheme.sizes.voiceBadge).clip(LearnRunTheme.shapes.circle).background(badge),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = colors.onAccent,
                modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
            )
        }
        Text(text = text, color = colors.onAccent, style = LearnRunTheme.typography.label, maxLines = 1)
    }
}

/** 상태 알약 색. */
enum class RunPillTone {
    /** 회색 면(직접 멈춤·신호 대기). */
    NEUTRAL,

    /** 연한 파랑 면(안내). */
    INFO,

    /** 주요 그라데이션 면(목표 달성). */
    PRIMARY,
}

/** 카드 안 작은 상태 알약. 떠 있지 않은 납작한 모양이라 카드 위에서 [LearnRunTag]보다 가볍다. */
@Composable
fun LearnRunRunPill(
    text: String,
    modifier: Modifier = Modifier,
    tone: RunPillTone = RunPillTone.NEUTRAL,
    @DrawableRes icon: Int? = null,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val shape = LearnRunTheme.shapes.pill
    val (face, content) =
        when (tone) {
            RunPillTone.NEUTRAL -> SolidColor(colors.surfaceSunken) to colors.textStrong
            RunPillTone.INFO -> SolidColor(colors.paceInRange.background) to colors.primaryText
            RunPillTone.PRIMARY -> colors.primary.brush() to colors.onAccent
        }
    // 목표 달성 알약만 주요 키처럼 lip을 깔아 살짝 떠 보이게 한다.
    val lifted = if (tone == RunPillTone.PRIMARY) Modifier.keycap(shape, colors.primaryLip, LearnRunTheme.elevation.mark) else Modifier
    Row(
        modifier =
            modifier
                .then(lifted)
                .clip(shape)
                .background(face)
                .padding(horizontal = spacing.md, vertical = spacing.xxs),
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
            )
        }
        Text(text = text, color = content, style = LearnRunTheme.typography.labelSmall, maxLines = 1)
    }
}

/** 노란 안내 카드. 왼쪽 동그라미 아이콘, 굵은 [title], 아래 [body]. [body]가 null이면 제목 한 줄만 둔다. 달리기를 다시 시작할 때 알아 둘 점 등에 쓴다. */
@Composable
fun LearnRunNoticeCard(
    title: String,
    body: String? = null,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int = R.drawable.ic_lucide_triangle_alert,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val shape = LearnRunTheme.shapes.card
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .keycap(shape, colors.noticeLip, LearnRunTheme.elevation.card)
                .clip(shape)
                .background(colors.noticeBackground)
                // 제목 줄 상자가 글자보다 커서 위는 좁게, 아래는 조금 넓게 둔다(시안 위 15·아래 15 글자 기준).
                // 제목만 있으면 위아래를 같게 두고 아이콘과 제목을 가운데로 맞춘다.
                .padding(
                    start = spacing.cardPadding,
                    end = spacing.cardPadding,
                    top = if (body == null) spacing.md else spacing.xxs + spacing.xs,
                    bottom = if (body == null) spacing.md else spacing.lg,
                ),
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
        verticalAlignment = if (body == null) Alignment.CenterVertically else Alignment.Top,
    ) {
        Box(
            modifier =
                Modifier
                    .padding(top = if (body == null) 0.dp else spacing.xxs)
                    .size(LearnRunTheme.sizes.noticeIcon)
                    .clip(LearnRunTheme.shapes.circle)
                    .background(colors.warningLip),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = colors.tileAmber.lip,
                modifier = Modifier.size(LearnRunTheme.sizes.iconSmall + spacing.xxs),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
            Text(text = title, color = colors.warningText, style = LearnRunTheme.typography.title)
            body?.let { Text(text = it, color = colors.warningText, style = LearnRunTheme.typography.bodySmall) }
        }
    }
}

/** 카드 안 한 줄 안내 상자 색. */
enum class RunNoteTone {
    INFO,
    WARNING,
}

/** 카드 안에 넣는 둥근 안내 상자. 아이콘과 짧은 글 한두 줄. */
@Composable
fun LearnRunInlineNote(
    text: String,
    modifier: Modifier = Modifier,
    tone: RunNoteTone = RunNoteTone.INFO,
    @DrawableRes icon: Int = if (tone == RunNoteTone.INFO) R.drawable.ic_lucide_info else R.drawable.ic_lucide_triangle_alert,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val (background, content, tint) =
        when (tone) {
            RunNoteTone.INFO -> Triple(colors.surfaceTint, colors.textStrong, colors.primaryText)
            RunNoteTone.WARNING -> Triple(colors.warningBackground, colors.warningText, colors.warningText)
        }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.inset)
                .background(background)
                .padding(horizontal = spacing.section, vertical = spacing.md),
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painter = painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(LearnRunTheme.sizes.icon))
        Text(text = text, color = content, style = LearnRunTheme.typography.bodySmall, modifier = Modifier.weight(1f))
    }
}

/** 카드 안 지표 칸(값 + 이름). [highlighted]면 연한 파랑 면과 파란 글자로 강조한다. */
@Composable
fun LearnRunStatTile(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val shape = LearnRunTheme.shapes.inset
    val background = if (highlighted) colors.surfaceTint else colors.field
    val lip = if (highlighted) colors.paceInRange.background else colors.keyDisabled
    val ink = if (highlighted) colors.primaryText else colors.textPrimary
    val caption = if (highlighted) colors.primaryText else colors.textSecondary
    val lipHeight = LearnRunTheme.elevation.key.lip
    Column(
        modifier =
            modifier
                .clip(shape)
                .background(lip)
                .padding(bottom = lipHeight)
                .clip(shape)
                .background(background)
                .padding(start = spacing.md, end = spacing.sm, top = spacing.md, bottom = spacing.sm),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Text(text = value, color = ink, style = LearnRunTheme.typography.numberMedium, maxLines = 1)
        Text(text = label, color = caption, style = LearnRunTheme.typography.micro, maxLines = 1)
    }
}

/** 길게 눌러 끝내는 키의 기본값. */
object LearnRunHoldDefaults {
    /** 러닝·측정을 끝내기 전 길게 누르는 시간. */
    const val FINISH_MS = 1_500
}

/**
 * 끝내기 전에 묻는 자리의 버튼 한 쌍(2026-11-16). 측정 10분·300m 전 확인 창과 러닝 목표 전 종료 확인이 같이 쓴다.
 * 위는 주 키 [continueText](계속 달리기), 아래는 길게 눌러야 끝나는 주의 키 [endText]다.
 */
@Composable
fun LearnRunEndConfirmButtons(
    continueText: String,
    endText: String,
    onContinue: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
    continueModifier: Modifier = Modifier,
    endModifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
        LearnRunKeycapButton(text = continueText, onClick = onContinue, modifier = continueModifier)
        LearnRunHoldKeycapButton(
            text = endText,
            holdMillis = LearnRunHoldDefaults.FINISH_MS,
            onHoldComplete = onEnd,
            style = LearnRunHoldStyle.CAUTION,
            modifier = endModifier,
        )
    }
}

/** 길게 누르는 큰 키 모양. */
enum class LearnRunHoldStyle {
    /** 주요 그라데이션 키(목표 달성 뒤 끝내기). */
    PRIMARY,

    /** 흰 키에 주의 글자(목표 전 끝내기). */
    CAUTION,
}

/**
 * [holdMillis] 동안 누르고 있어야 [onHoldComplete]를 부르는 가로 키. 누르는 동안 왼쪽부터 면이 차오르고, 그 전에 떼면 아무 일도 없다.
 * 길게 눌러야 한다는 것은 [text]에 글로 쓴다.
 */
@Composable
fun LearnRunHoldKeycapButton(
    text: String,
    holdMillis: Int,
    onHoldComplete: () -> Unit,
    modifier: Modifier = Modifier,
    style: LearnRunHoldStyle = LearnRunHoldStyle.PRIMARY,
    @DrawableRes leadingIcon: Int? = R.drawable.ic_lucide_square,
    enabled: Boolean = true,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.pill
    val primary = style == LearnRunHoldStyle.PRIMARY
    val face = if (primary) colors.primary.brush() else SolidColor(colors.surface)
    val lip = if (primary) colors.primaryLip else colors.cautionLip
    val content = if (primary) colors.onAccent else colors.cautionText
    val fill = if (primary) colors.onAccent.copy(alpha = HOLD_FILL_ALPHA) else colors.cautionFill
    val keycap = if (primary) LearnRunTheme.elevation.primary else LearnRunTheme.elevation.key
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var pressed by remember { mutableStateOf(false) }
    val onComplete by rememberUpdatedState(onHoldComplete)
    val sink = if (pressed) keycap.lip - keycap.pressedLip else 0.dp
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(LearnRunTheme.sizes.primaryButtonHeight)
                .keycap(shape, lip, keycap)
                .semantics {
                    contentDescription = text
                    role = Role.Button
                    if (!enabled) disabled()
                }.pointerInput(enabled, holdMillis) {
                    if (!enabled) return@pointerInput
                    detectTapGestures(
                        onPress = {
                            pressed = true
                            val hold =
                                scope.launch {
                                    progress.snapTo(0f)
                                    progress.animateTo(1f, tween(holdMillis, easing = LinearEasing))
                                    onComplete()
                                }
                            tryAwaitRelease()
                            pressed = false
                            if (hold.isActive) hold.cancel()
                            scope.launch { progress.snapTo(0f) }
                        },
                    )
                },
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationY = sink.toPx() }
                    .clip(shape)
                    .background(face)
                    .drawWithContent {
                        drawRect(fill, topLeft = Offset.Zero, size = Size(size.width * progress.value, size.height))
                        drawContent()
                    }.padding(horizontal = LearnRunTheme.spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingIcon != null) {
                Icon(
                    painter = painterResource(leadingIcon),
                    contentDescription = null,
                    tint = content,
                    modifier = Modifier.size(LearnRunTheme.sizes.icon),
                )
            }
            Text(text = text, color = content, style = LearnRunTheme.typography.title, textAlign = TextAlign.Center)
        }
    }
}

// 주요 키를 누르는 동안 차오르는 흰 채움의 불투명도
private const val HOLD_FILL_ALPHA = 0.22f

/** 지도 위 주의 배너(GPS 약함 등). 노란 면에 동그란 아이콘, 굵은 [title]과 한 줄 [body]. */
@Composable
fun LearnRunBanner(
    title: String,
    body: String,
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val shape = LearnRunTheme.shapes.segment
    Row(
        modifier =
            modifier
                .keycap(shape, colors.warningLip, LearnRunTheme.elevation.key)
                .clip(shape)
                .background(colors.warningBackground)
                .padding(start = spacing.sm, end = spacing.section, top = spacing.sm, bottom = spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .size(
                        LearnRunTheme.sizes.noticeIcon,
                    ).clip(LearnRunTheme.shapes.circle)
                    .background(colors.tileAmber.face.brush()),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = colors.onAccent,
                modifier =
                    Modifier.size(LearnRunTheme.sizes.iconSmall + spacing.xxs),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs / 2)) {
            Text(text = title, color = colors.warningText, style = LearnRunTheme.typography.label)
            Text(text = body, color = colors.warningText, style = LearnRunTheme.typography.caption)
        }
    }
}

/** 원 안 아이콘(카드 머리). 연한 [background] 면 아래쪽에 [lip] 띠를 둔다. */
@Composable
fun LearnRunIconBadge(
    @DrawableRes icon: Int,
    background: Color,
    lip: Color,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = LearnRunTheme.sizes.iconTile,
) {
    val lipHeight = LearnRunTheme.elevation.option.lip
    Box(
        modifier =
            modifier
                .size(size)
                .clip(LearnRunTheme.shapes.circle)
                .background(lip)
                .padding(bottom = lipHeight)
                .clip(LearnRunTheme.shapes.circle)
                .background(background),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(LearnRunTheme.sizes.controlIcon),
        )
    }
}

/** 지도 아래 손잡이. 누르면 [onClick]. 지도를 크게 보는 화면으로 가는 입구다. */
@Composable
fun LearnRunMapHandle(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = LearnRunTheme.colors.surface,
) {
    val sizes = LearnRunTheme.sizes
    Box(
        modifier =
            modifier
                .width(sizes.touchTarget + sizes.sheetHandleHeight * 2)
                .height(LearnRunTheme.spacing.xxl)
                .semantics { this.contentDescription = contentDescription }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                    onClick = onClick,
                ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .width(sizes.sheetHandleWidth)
                .height(sizes.sheetHandleHeight)
                .keycap(RoundedCornerShape(sizes.sheetHandleHeight), LearnRunTheme.colors.thumbLip, LearnRunTheme.elevation.mark)
                .clip(LearnRunTheme.shapes.pill)
                .background(color),
        )
    }
}

@Preview(name = "진행 막대 · 말풍선 · 알약")
@Composable
private fun LearnRunRunPartsPreview() {
    PreviewScreen {
        LearnRunProgressBar(0.55f)
        LearnRunProgressBar(0.42f, tone = LearnRunProgressTone.PAUSED)
        LearnRunVoiceBubble("코칭 음성을 껐어요", R.drawable.ic_lucide_volume_x, LearnRunTheme.colors.danger.end)
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
            LearnRunRunPill("직접 멈춤", icon = R.drawable.ic_lucide_pause)
            LearnRunRunPill("신호 찾는 중", tone = RunPillTone.INFO, icon = R.drawable.ic_lucide_timer)
            LearnRunRunPill("목표 달성", tone = RunPillTone.PRIMARY, icon = R.drawable.ic_lucide_check)
        }
        LearnRunMapHandle("지도 크게 보기", onClick = {})
    }
}

@Preview(name = "안내 카드 · 배너 · 안내 상자")
@Composable
private fun LearnRunRunNoticePreview() {
    PreviewScreen {
        LearnRunNoticeCard("다시 달리면 새 구간이에요", "기록 유지는 22분을 한 번에 이어 달려야 완료돼요.")
        LearnRunNoticeCard("28초 뒤 러닝이 끝나요")
        LearnRunBanner("위치 신호가 약해요", "이 구간은 판정에서 빼요", R.drawable.ic_lucide_signal_low)
        LearnRunInlineNote("더 달려도 통과 판정은 22분 구간까지만 해요.")
        LearnRunInlineNote("이번 기록은 목표 미달로 저장돼요.", tone = RunNoteTone.WARNING)
    }
}

@Preview(name = "지표 칸 · 아이콘 · 길게 누르는 키")
@Composable
private fun LearnRunRunKeysPreview() {
    PreviewScreen {
        val colors = LearnRunTheme.colors
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
            LearnRunStatTile("22:00", "연속 달성", Modifier.weight(1f), highlighted = true)
            LearnRunStatTile("2.80", "거리 km", Modifier.weight(1f))
            LearnRunStatTile("7'52\"", "평균 페이스", Modifier.weight(1f))
        }
        LearnRunIconBadge(R.drawable.ic_lucide_triangle_alert, colors.warningBackground, colors.warningLip, colors.tileAmber.lip)
        LearnRunHoldKeycapButton("길게 눌러 끝내고 결과 보기", holdMillis = 1_500, onHoldComplete = {})
        LearnRunHoldKeycapButton("길게 눌러 끝내기", holdMillis = 1_500, onHoldComplete = {}, style = LearnRunHoldStyle.CAUTION)
    }
}
