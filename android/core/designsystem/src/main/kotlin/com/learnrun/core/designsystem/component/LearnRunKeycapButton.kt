package com.learnrun.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.Keycap
import com.learnrun.core.designsystem.theme.LearnRunTheme

enum class LearnRunKeycapStyle {
    PRIMARY,
    SECONDARY,
    DANGER,

    // 계정 삭제처럼 되돌릴 수 없는 마지막 확인. 위험 키보다 짙은 주황이다.
    DESTRUCTIVE,
}

/**
 * 디오라마 3D 키캡 버튼. 누르면 lip이 `pressedLip`으로 줄고 면이 그만큼 내려가며, 키 전체가 `motion.pressScale`로 살짝 줄어든다.
 * 주요·위험은 `primaryButtonHeight`, 보조는 `secondaryButtonHeight`를 쓴다. [compact]면 보조 키와 나란히 둘 수 있게 어느 스타일이든 `secondaryButtonHeight`를 쓴다.
 * [onDisabledClick]이 있으면 잠긴 키를 눌렀을 때 그것을 부른다. 왜 잠겼는지 잠깐 알려 줄 때 쓴다. 키는 비활성으로 읽힌다.
 */
@Composable
fun LearnRunKeycapButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: LearnRunKeycapStyle = LearnRunKeycapStyle.PRIMARY,
    enabled: Boolean = true,
    @DrawableRes leadingIcon: Int? = null,
    compact: Boolean = false,
    onDisabledClick: (() -> Unit)? = null,
) {
    val colors = LearnRunTheme.colors
    val elevation = LearnRunTheme.elevation
    val shape = LearnRunTheme.shapes.pill
    val face: Brush
    val lipColor: Color
    val contentColor: Color
    val keycap: Keycap
    when {
        !enabled -> {
            face = SolidColor(colors.keyDisabled)
            lipColor = colors.keyDisabledLip
            contentColor = colors.textDisabled
            // 비활성 키는 떠 있지 않게 퍼지는 그림자 없이 lip만 둔다.
            keycap = elevation.primary.copy(shadowColor = Color.Transparent)
        }

        style == LearnRunKeycapStyle.PRIMARY -> {
            face = colors.primary.brush()
            lipColor = colors.primaryLip
            contentColor = colors.onAccent
            keycap = elevation.primary
        }

        style == LearnRunKeycapStyle.DANGER -> {
            face = colors.danger.brush()
            lipColor = colors.dangerLip
            contentColor = colors.onAccent
            keycap = elevation.primary
        }

        style == LearnRunKeycapStyle.DESTRUCTIVE -> {
            face = colors.destructive.brush()
            lipColor = colors.destructiveLip
            contentColor = colors.onAccent
            // 퍼지는 그림자도 주요 키의 파랑 대신 주황으로 둔다.
            keycap = elevation.primary.copy(shadowColor = colors.cautionFill)
        }

        else -> {
            face = SolidColor(colors.surface)
            lipColor = colors.keyLip
            contentColor = colors.primaryText
            keycap = elevation.key
        }
    }
    val height =
        if (style == LearnRunKeycapStyle.SECONDARY || compact) {
            LearnRunTheme.sizes.secondaryButtonHeight
        } else {
            LearnRunTheme.sizes.primaryButtonHeight
        }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val motion = LearnRunTheme.motion
    val down = pressed && enabled
    val sink by animateDpAsState(if (down) keycap.lip - keycap.pressedLip else 0.dp, motion.press.tween(), label = "sink")
    val scale by animateFloatAsState(if (down) motion.pressScale else 1f, motion.press.tween(), label = "pressScale")

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(height)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }.keycap(shape, lipColor, keycap)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    enabled = enabled || onDisabledClick != null,
                    role = Role.Button,
                    onClick = if (enabled) onClick else onDisabledClick ?: {},
                ).then(if (enabled) Modifier else Modifier.semantics { disabled() }),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationY = sink.toPx() }
                    .clip(shape)
                    .background(face)
                    .padding(horizontal = LearnRunTheme.spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingIcon != null) {
                Icon(
                    painter = painterResource(leadingIcon),
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(LearnRunTheme.sizes.icon),
                )
            }
            // 버튼 글자는 한 줄이다. 좁은 폰에서 넘치면 줄을 바꾸지 않고 말줄임한다.
            Text(text = text, color = contentColor, style = LearnRunTheme.typography.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Preview(name = "주요 · 아이콘")
@Composable
private fun LearnRunKeycapButtonPrimaryPreview() {
    PreviewScreen { LearnRunKeycapButton("달리기 시작", onClick = {}, leadingIcon = R.drawable.ic_lucide_play) }
}

@Preview(name = "주요 · 비활성")
@Composable
private fun LearnRunKeycapButtonDisabledPreview() {
    PreviewScreen { LearnRunKeycapButton("달리기 시작", onClick = {}, enabled = false, leadingIcon = R.drawable.ic_lucide_play) }
}

@Preview(name = "보조")
@Composable
private fun LearnRunKeycapButtonSecondaryPreview() {
    PreviewScreen { LearnRunKeycapButton("시작 취소", onClick = {}, style = LearnRunKeycapStyle.SECONDARY) }
}

@Preview(name = "위험")
@Composable
private fun LearnRunKeycapButtonDangerPreview() {
    PreviewScreen { LearnRunKeycapButton("달리기 끝내기", onClick = {}, style = LearnRunKeycapStyle.DANGER) }
}

@Preview(name = "삭제 확인")
@Composable
private fun LearnRunKeycapButtonDestructivePreview() {
    PreviewScreen { LearnRunKeycapButton("계정 삭제", onClick = {}, style = LearnRunKeycapStyle.DESTRUCTIVE) }
}

@Preview(name = "보조·주요 compact 나란히")
@Composable
private fun LearnRunKeycapButtonCompactPairPreview() {
    PreviewScreen {
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
            LearnRunKeycapButton("거절", onClick = {}, modifier = Modifier.weight(1f), style = LearnRunKeycapStyle.SECONDARY)
            LearnRunKeycapButton("수락", onClick = {}, modifier = Modifier.weight(1f), compact = true)
        }
    }
}
