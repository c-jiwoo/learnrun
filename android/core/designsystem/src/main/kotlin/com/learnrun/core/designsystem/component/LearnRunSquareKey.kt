package com.learnrun.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.Keycap
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 아이콘 하나만 있는 네모 키캡(주간 빈도 −/+ 같은 단계 조절). 누르면 lip이 줄고 면이 내려간다.
 * PRIMARY·SECONDARY만 쓰고, 비활성이면 회색 키가 된다.
 */
@Composable
fun LearnRunSquareKey(
    @DrawableRes icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: LearnRunKeycapStyle = LearnRunKeycapStyle.SECONDARY,
    enabled: Boolean = true,
) {
    val colors = LearnRunTheme.colors
    val elevation = LearnRunTheme.elevation
    val shape = LearnRunTheme.shapes.squareKey
    val face: Brush
    val lipColor: Color
    val tint: Color
    val keycap: Keycap
    when {
        !enabled -> {
            face = SolidColor(colors.keyDisabled)
            lipColor = colors.keyDisabledLip
            tint = colors.textDisabled
            keycap = elevation.key.copy(shadowColor = Color.Transparent)
        }

        style == LearnRunKeycapStyle.SECONDARY -> {
            face = SolidColor(colors.surface)
            lipColor = colors.keyLip
            tint = colors.primaryText
            keycap = elevation.key
        }

        else -> {
            face = colors.primary.brush()
            lipColor = colors.primaryLip
            tint = colors.onAccent
            keycap = elevation.primary
        }
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val sink = if (pressed && enabled) keycap.lip - keycap.pressedLip else 0.dp
    Box(
        modifier =
            modifier
                .size(LearnRunTheme.sizes.squareKey)
                .keycap(shape, lipColor, keycap)
                .semantics { this.contentDescription = contentDescription }
                .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationY = sink.toPx() }
                    .clip(shape)
                    .background(face),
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
}

@Preview(name = "보조 · 주요 · 비활성")
@Composable
private fun LearnRunSquareKeyPreview() {
    PreviewScreen {
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.lg)) {
            LearnRunSquareKey(R.drawable.ic_lucide_minus, "한 번 줄이기", onClick = {})
            LearnRunSquareKey(R.drawable.ic_lucide_plus, "한 번 늘리기", onClick = {}, style = LearnRunKeycapStyle.PRIMARY)
            LearnRunSquareKey(R.drawable.ic_lucide_plus, "한 번 늘리기", onClick = {}, enabled = false)
        }
    }
}
