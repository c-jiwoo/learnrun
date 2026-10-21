package com.learnrun.core.designsystem.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/** DESIGN.md의 간격·크기·반경. 새 화이트 글래스 화면에서만 사용한다. */
object LearnRunSpacing {
    val screenHorizontal = 20.dp
    val section = 12.dp
    val cardPadding = 16.dp
    val element = 8.dp
    val primaryButtonHeight = 58.dp
    val glassBorder = 1.dp
}

object LearnRunShapes {
    val largeCardShape = RoundedCornerShape(28.dp)
    val smallCardShape = RoundedCornerShape(22.dp)
    val pillShape = RoundedCornerShape(percent = 50)
}
