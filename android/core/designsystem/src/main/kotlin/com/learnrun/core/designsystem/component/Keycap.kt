package com.learnrun.core.designsystem.component

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.learnrun.core.designsystem.theme.Keycap

/**
 * DESIGN.md `그림자·키캡`. 면 아래에 같은 모양의 [lipColor]를 [Keycap.lip]만큼 내려 깔고 그 아래에 퍼지는 그림자를 둔다.
 * lip과 그림자는 레이아웃 크기에 들어가지 않고 면 아래로 그려진다. 면은 이 modifier 뒤에 background로 칠한다.
 */
internal fun Modifier.keycap(
    shape: Shape,
    lipColor: Color,
    keycap: Keycap,
): Modifier =
    dropShadow(
        shape = shape,
        shadow = Shadow(radius = keycap.shadowBlur, color = keycap.shadowColor, offset = DpOffset(0.dp, keycap.shadowOffsetY)),
    ).drawBehind {
        val outline = shape.createOutline(size, layoutDirection, this)
        translate(top = keycap.lip.toPx()) { drawOutline(outline, lipColor) }
    }

/** 두 키캡 사이 값. 선택·눌림 전환을 애니메이션할 때 [fraction](0이면 [start], 1이면 [stop])만큼 섞는다. */
internal fun lerpKeycap(
    start: Keycap,
    stop: Keycap,
    fraction: Float,
): Keycap =
    Keycap(
        lip = lerp(start.lip, stop.lip, fraction),
        pressedLip = lerp(start.pressedLip, stop.pressedLip, fraction),
        shadowColor = lerp(start.shadowColor, stop.shadowColor, fraction),
        shadowBlur = lerp(start.shadowBlur, stop.shadowBlur, fraction),
        shadowOffsetY = lerp(start.shadowOffsetY, stop.shadowOffsetY, fraction),
    )
