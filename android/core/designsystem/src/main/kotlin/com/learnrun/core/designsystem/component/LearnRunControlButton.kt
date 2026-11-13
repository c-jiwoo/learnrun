package com.learnrun.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.Keycap
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 달리기 원형 조작 키의 면 색. */
enum class LearnRunControlTone {
    /** 흰 키캡. */
    DEFAULT,

    /** 켜짐. 주요 그라데이션 키캡(메트로놈 켜짐 등). */
    ON,

    /** 꺼 둔 상태를 눈에 띄게 알릴 때. 위험 그라데이션 키캡(코칭 음소거 등). */
    MUTED,
}

private class ControlFace(
    val face: Brush,
    val lip: Color,
    val content: Color,
    val keycap: Keycap,
)

@Composable
private fun controlFace(
    tone: LearnRunControlTone,
    enabled: Boolean,
): ControlFace {
    val colors = LearnRunTheme.colors
    val key = LearnRunTheme.elevation.key
    return when {
        // 비활성 키는 떠 있지 않게 퍼지는 그림자 없이 lip만 둔다.
        !enabled -> {
            ControlFace(
                SolidColor(colors.keyDisabled),
                colors.keyDisabledLip,
                colors.textDisabled,
                key.copy(shadowColor = Color.Transparent),
            )
        }

        tone == LearnRunControlTone.ON -> {
            ControlFace(colors.primary.brush(), colors.primaryLip, colors.onAccent, key)
        }

        tone == LearnRunControlTone.MUTED -> {
            ControlFace(colors.danger.brush(), colors.dangerLip, colors.onAccent, key)
        }

        else -> {
            ControlFace(SolidColor(colors.surface), colors.keyLip, colors.textStrong, key)
        }
    }
}

/** 원형 키캡 면. 눌리면 lip이 `pressedLip`으로 줄고 면이 그만큼 내려간다. 크기·입력은 [modifier]가 정한다. */
@Composable
private fun RoundKeycap(
    face: ControlFace,
    pressed: Boolean,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val shape = LearnRunTheme.shapes.circle
    val sink = if (pressed) face.keycap.lip - face.keycap.pressedLip else 0.dp
    Box(modifier = modifier.keycap(shape, face.lip, face.keycap)) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationY = sink.toPx() }
                    .clip(shape)
                    .background(face.face),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

@Composable
private fun ControlIcon(
    @DrawableRes icon: Int,
    tint: Color,
    size: Dp,
) {
    Icon(painter = painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(size))
}

/** 달리기 화면 아래 원형 조작 키(52dp). 아이콘만 보이므로 [contentDescription]에 하는 일을 쓴다. */
@Composable
fun LearnRunControlButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: LearnRunControlTone = LearnRunControlTone.DEFAULT,
    enabled: Boolean = true,
) {
    val face = controlFace(tone, enabled)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    RoundKeycap(
        face = face,
        pressed = pressed && enabled,
        modifier =
            modifier
                .size(LearnRunTheme.sizes.controlButton)
                .semantics { this.contentDescription = contentDescription }
                .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
    ) { ControlIcon(icon, face.content, LearnRunTheme.sizes.controlIcon) }
}

/** 켜고 끄는 원형 조작 키(메트로놈·코칭 음소거). 켜지면 [checkedTone] 면으로 바뀐다. */
@Composable
fun LearnRunControlToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    @DrawableRes icon: Int,
    contentDescription: String,
    modifier: Modifier = Modifier,
    checkedTone: LearnRunControlTone = LearnRunControlTone.ON,
    enabled: Boolean = true,
) {
    val face = controlFace(if (checked) checkedTone else LearnRunControlTone.DEFAULT, enabled)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    RoundKeycap(
        face = face,
        pressed = pressed && enabled,
        modifier =
            modifier
                .size(LearnRunTheme.sizes.controlButton)
                .semantics { this.contentDescription = contentDescription }
                .toggleable(
                    value = checked,
                    interactionSource = interaction,
                    indication = null,
                    enabled = enabled,
                    role = Role.Switch,
                    onValueChange = onCheckedChange,
                ),
    ) { ControlIcon(icon, face.content, LearnRunTheme.sizes.controlIcon) }
}

/** 가운데 큰 재생/일시정지 키(72dp). [playing]이면 일시정지 아이콘, 아니면 재생 아이콘을 보인다. */
@Composable
fun LearnRunPlayButton(
    playing: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LearnRunTheme.colors
    val face =
        if (enabled) {
            ControlFace(colors.primary.brush(), colors.primaryLip, colors.onAccent, LearnRunTheme.elevation.primary)
        } else {
            controlFace(LearnRunControlTone.DEFAULT, enabled = false)
        }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    RoundKeycap(
        face = face,
        pressed = pressed && enabled,
        modifier =
            modifier
                .size(LearnRunTheme.sizes.playButton)
                .semantics { this.contentDescription = contentDescription }
                .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
    ) {
        ControlIcon(
            icon = if (playing) R.drawable.ic_lucide_pause else R.drawable.ic_lucide_play,
            tint = face.content,
            size = LearnRunTheme.sizes.playIcon,
        )
    }
}

object LearnRunHoldButtonTags {
    const val HINT = "hold_button_hint"
}

/** 일찍 뗐을 때 안내 말풍선을 보이는 시간. */
private const val HOLD_HINT_MILLIS = 2_000L

/**
 * 길게 눌러야 동작하는 원형 조작 키(달리기 종료). [holdMillis] 동안 누르고 있으면 [onHoldComplete]를 부르고,
 * 그 전에 손을 떼면 끝나지 않는다. 누르는 동안 둘레에 진행 링을 그린다.
 * [releaseHint]가 있으면 일찍 뗐을 때 키 위에 그 문구를 잠깐 띄워 길게 눌러야 한다고 알린다(S15P31E104-575).
 */
@Composable
fun LearnRunHoldButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    holdMillis: Int,
    onHoldComplete: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    releaseHint: String? = null,
) {
    // 일찍 뗄 때마다 늘려 안내 시간을 처음부터 다시 센다. 0이면 안내가 없다.
    var hintTaps by remember { mutableIntStateOf(0) }
    var hintShown by remember { mutableStateOf(false) }
    LaunchedEffect(hintTaps) {
        if (hintTaps == 0) return@LaunchedEffect
        hintShown = true
        delay(HOLD_HINT_MILLIS)
        hintShown = false
    }
    Box {
        HoldKeycap(icon, contentDescription, holdMillis, onHoldComplete, modifier, enabled, onReleasedEarly = {
            if (releaseHint != null) hintTaps++
        })
        if (hintShown && releaseHint != null) {
            Popup(popupPositionProvider = rememberAboveAnchor()) { HoldHintBubble(releaseHint) }
        }
    }
}

@Composable
private fun rememberAboveAnchor(): PopupPositionProvider {
    val gap = with(LocalDensity.current) { LearnRunTheme.spacing.sm.roundToPx() }
    return remember(gap) { AboveAnchor(gap) }
}

/** 종료 키 위에 잠깐 뜨는 안내 말풍선. 화면 읽기 프로그램도 읽도록 바뀐 내용을 알린다. */
@Composable
internal fun HoldHintBubble(text: String) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Text(
        text = text,
        color = colors.onAccent,
        style = LearnRunTheme.typography.label,
        modifier =
            Modifier
                .clip(LearnRunTheme.shapes.pill)
                .background(colors.inverseSurface)
                .padding(horizontal = spacing.lg, vertical = spacing.sm)
                .semantics { liveRegion = LiveRegionMode.Polite }
                .testTag(LearnRunHoldButtonTags.HINT),
    )
}

@Preview(name = "종료 키 길게 누르기 안내")
@Composable
private fun HoldHintBubblePreview() {
    LearnRunTheme(darkTheme = false) { HoldHintBubble("길게 눌러 끝내요") }
}

/** 기준 키의 가운데 위에 [gap]만큼 띄워 놓는다. 화면 밖으로 나가지 않게 가로는 창 안으로 붙인다. */
private class AboveAnchor(
    private val gap: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val maxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(0, maxX)
        val y = (anchorBounds.top - popupContentSize.height - gap).coerceAtLeast(0)
        return IntOffset(x, y)
    }
}

@Composable
private fun HoldKeycap(
    @DrawableRes icon: Int,
    contentDescription: String,
    holdMillis: Int,
    onHoldComplete: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    onReleasedEarly: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val base = controlFace(LearnRunControlTone.DEFAULT, enabled)
    // 종료는 주의 글자색으로 다른 키와 구분한다.
    val face = if (enabled) ControlFace(base.face, base.lip, colors.cautionText, base.keycap) else base
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var pressed by remember { mutableStateOf(false) }
    val onComplete by rememberUpdatedState(onHoldComplete)
    val onEarly by rememberUpdatedState(onReleasedEarly)
    val ring = colors.cautionText
    val stroke = LearnRunTheme.sizes.holdRingStroke
    RoundKeycap(
        face = face,
        pressed = pressed,
        modifier =
            modifier
                .size(LearnRunTheme.sizes.controlButton)
                .semantics {
                    this.contentDescription = contentDescription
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
                            // 손을 뗐으면 true, 다른 창이 터치를 가져가는 등으로 취소되면 false다. 취소는 일찍 뗀 것으로 보지 않는다.
                            val released = tryAwaitRelease()
                            pressed = false
                            if (hold.isActive) {
                                hold.cancel()
                                if (released) onEarly()
                            }
                            scope.launch { progress.snapTo(0f) }
                        },
                    )
                }.drawWithContent {
                    drawContent()
                    val width = stroke.toPx()
                    if (progress.value > 0f) {
                        drawArc(
                            color = ring,
                            startAngle = -90f,
                            sweepAngle = 360f * progress.value,
                            useCenter = false,
                            topLeft = Offset(width / 2, width / 2),
                            size = Size(size.width - width, size.height - width),
                            style = Stroke(width = width, cap = StrokeCap.Round),
                        )
                    }
                },
    ) { ControlIcon(icon, face.content, LearnRunTheme.sizes.controlIcon) }
}

/** 달리기 조작 키를 담는 흰 알약 독. 화면 아래 가운데에 띄운다. 위치·아래 여백은 쓰는 쪽에서 정한다. */
@Composable
fun LearnRunControlDock(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val shape = LearnRunTheme.shapes.pill
    Row(
        modifier =
            modifier
                .keycap(shape, LearnRunTheme.colors.glassLip, LearnRunTheme.elevation.card)
                .clip(shape)
                .background(LearnRunTheme.colors.surface)
                .padding(horizontal = LearnRunTheme.spacing.section, vertical = LearnRunTheme.spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.section),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Preview(name = "기본 · 켜짐 · 음소거 · 비활성")
@Composable
private fun LearnRunControlButtonTonesPreview() {
    PreviewScreen {
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.lg)) {
            LearnRunControlToggle(false, {}, R.drawable.ic_lucide_metronome, "메트로놈 켜기")
            LearnRunControlToggle(true, {}, R.drawable.ic_lucide_metronome, "메트로놈 끄기")
            LearnRunControlButton(R.drawable.ic_lucide_info, "코칭 음성 켜기", {}, tone = LearnRunControlTone.MUTED)
            LearnRunControlButton(R.drawable.ic_lucide_info, "비활성", {}, enabled = false)
        }
    }
}

@Preview(name = "재생 · 일시정지 · 비활성")
@Composable
private fun LearnRunPlayButtonPreview() {
    PreviewScreen {
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.lg)) {
            LearnRunPlayButton(playing = true, contentDescription = "일시정지", onClick = {})
            LearnRunPlayButton(playing = false, contentDescription = "다시 달리기", onClick = {})
            LearnRunPlayButton(playing = true, contentDescription = "일시정지", onClick = {}, enabled = false)
        }
    }
}

@Preview(name = "달리기 조작 독")
@Composable
private fun LearnRunControlDockPreview() {
    PreviewScreen {
        LearnRunControlDock {
            LearnRunControlToggle(true, {}, R.drawable.ic_lucide_metronome, "메트로놈 끄기")
            LearnRunPlayButton(playing = true, contentDescription = "일시정지", onClick = {})
            LearnRunHoldButton(R.drawable.ic_lucide_square, "길게 눌러 종료", holdMillis = 1_500, onHoldComplete = {})
        }
    }
}
