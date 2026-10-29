package com.learnrun.core.designsystem.component

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 켜짐·꺼짐 스위치. 켜짐은 주요 그라데이션 면 아래쪽에 진한 lip을, 꺼짐은 회색 홈 위쪽에 그늘을 둬 오목하게 보인다.
 * 손잡이는 흰 키캡이다. 보이는 크기는 `switchWidth`×`switchHeight`이고 터치 영역은 48dp 이상으로 넓힌다.
 * 문구는 옆 [androidx.compose.material3.Text]로 두거나 [modifier]의 semantics로 붙인다.
 */
@Composable
fun LearnRunSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LearnRunTheme.colors
    val sizes = LearnRunTheme.sizes
    val elevation = LearnRunTheme.elevation
    val shape = LearnRunTheme.shapes.pill
    val inset = (sizes.switchHeight - sizes.switchThumb) / 2
    val motion = LearnRunTheme.motion
    val thumbX by animateDpAsState(
        if (checked) sizes.switchWidth - sizes.switchThumb - inset else inset,
        motion.medium.tween(),
        label = "thumb",
    )
    val lit = checked && enabled
    // 켜짐 정도(0~1). 면 색과 홈 그늘을 이 값으로 섞어 손잡이와 함께 바뀌게 한다.
    val litFraction by animateFloatAsState(if (lit) 1f else 0f, motion.medium.tween(), label = "lit")
    val groove = elevation.switchTrack.lip

    Box(
        modifier =
            modifier
                .minimumInteractiveComponentSize()
                .then(
                    if (onCheckedChange != null) {
                        Modifier.toggleable(
                            value = checked,
                            enabled = enabled,
                            role = Role.Switch,
                            interactionSource = null,
                            indication = null,
                            onValueChange = onCheckedChange,
                        )
                    } else {
                        Modifier
                    },
                ).size(sizes.switchWidth, sizes.switchHeight)
                // 손잡이 lip과 그림자가 홈 밖으로 나가도록 자식은 자르지 않고 면만 모양대로 칠한다.
                .drawBehind {
                    val outline = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawBehind)) }
                    drawPath(outline, colors.keyDisabled)
                    drawPath(outline, colors.primary.brush(), alpha = litFraction)

                    // 켜짐은 아래쪽 안에 lip, 꺼짐은 위쪽 안에 그늘을 깐다.
                    fun drawGroove(
                        shift: Float,
                        color: Color,
                        alpha: Float,
                    ) {
                        val shifted = Path().apply { addPath(outline, Offset(0f, shift)) }
                        drawPath(Path.combine(PathOperation.Difference, outline, shifted), color, alpha = alpha)
                    }
                    drawGroove(groove.toPx(), colors.line, 1f - litFraction)
                    drawGroove(-groove.toPx(), colors.primaryLip, litFraction)
                },
    ) {
        Box(
            Modifier
                .offset(x = thumbX, y = inset)
                .size(sizes.switchThumb)
                .keycap(LearnRunTheme.shapes.circle, colors.thumbLip, elevation.switchThumb)
                .clip(LearnRunTheme.shapes.circle)
                .background(if (enabled) colors.surface else colors.field),
        )
    }
}

@Preview(name = "켜짐 · 꺼짐")
@Composable
private fun LearnRunSwitchPreview() {
    PreviewScreen {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LearnRunSwitch(checked = true, onCheckedChange = {})
            LearnRunSwitch(checked = false, onCheckedChange = {})
        }
    }
}

@Preview(name = "비활성")
@Composable
private fun LearnRunSwitchDisabledPreview() {
    PreviewScreen {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LearnRunSwitch(checked = true, onCheckedChange = {}, enabled = false)
            LearnRunSwitch(checked = false, onCheckedChange = {}, enabled = false)
        }
    }
}
