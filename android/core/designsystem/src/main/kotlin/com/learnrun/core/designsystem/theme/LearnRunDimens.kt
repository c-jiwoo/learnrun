package com.learnrun.core.designsystem.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** DESIGN.md `간격` 절. 4dp 단위 스케일과 용도 이름을 함께 둔다. */
@Immutable
data class LearnRunSpacingScale(
    val xxs: Dp = 4.dp,
    val xs: Dp = 6.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 20.dp,
    val xxl: Dp = 24.dp,
    val screenHorizontal: Dp = 16.dp,
    val section: Dp = 14.dp,
    val cardPadding: Dp = 18.dp,
)

/** DESIGN.md `반경` 절. */
@Immutable
data class LearnRunShapeScale(
    val card: Shape = RoundedCornerShape(26.dp),
    val sheet: Shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
    val key: Shape = RoundedCornerShape(18.dp),
    val segment: Shape = RoundedCornerShape(20.dp),
    val segmentOption: Shape = RoundedCornerShape(15.dp),
    val inset: Shape = RoundedCornerShape(18.dp),
    // 순서 목록의 번호 칸.
    val badge: Shape = RoundedCornerShape(10.dp),
    val pill: Shape = RoundedCornerShape(percent = 50),
    val circle: Shape = CircleShape,
)

/** DESIGN.md `크기` 절. */
@Immutable
data class LearnRunSizeScale(
    val touchTarget: Dp = 48.dp,
    val primaryButtonHeight: Dp = 58.dp,
    val secondaryButtonHeight: Dp = 52.dp,
    val roundButton: Dp = 44.dp,
    val controlButton: Dp = 52.dp,
    val playButton: Dp = 72.dp,
    val icon: Dp = 20.dp,
    val controlIcon: Dp = 22.dp,
    val stepBadge: Dp = 30.dp,
    // 경로 지도 블록 높이·선 두께·출발/도착 점 지름(009 RouteCanvas·KakaoRouteMap).
    val routeMapHeight: Dp = 200.dp,
    val routeLine: Dp = 4.dp,
    val routeMarker: Dp = 12.dp,
    val chartHeight: Dp = 200.dp,
    val chartStroke: Dp = 2.dp,
    val chartMarker: Dp = 8.dp,
)

/**
 * 키캡 입체감. 면 아래에 [lip] 두께만큼 같은 모양의 진한 색을 깔고, 그 아래 퍼지는 그림자를 둔다.
 * 눌린 상태는 [pressedLip]으로 줄이고 면을 그만큼 내린다.
 */
@Immutable
data class Keycap(
    val lip: Dp,
    val pressedLip: Dp,
    val shadowColor: Color,
    val shadowBlur: Dp,
    val shadowOffsetY: Dp,
)

@Immutable
data class LearnRunElevation(
    val card: Keycap = Keycap(lip = 5.dp, pressedLip = 5.dp, shadowColor = Color(0x21243060), shadowBlur = 34.dp, shadowOffsetY = 18.dp),
    val key: Keycap = Keycap(lip = 4.dp, pressedLip = 1.dp, shadowColor = Color(0x1A243060), shadowBlur = 22.dp, shadowOffsetY = 10.dp),
    val primary: Keycap = Keycap(lip = 5.dp, pressedLip = 2.dp, shadowColor = Color(0x523D5AFE), shadowBlur = 26.dp, shadowOffsetY = 16.dp),
)

@Immutable
data class LearnRunDimens(
    val spacing: LearnRunSpacingScale = LearnRunSpacingScale(),
    val shapes: LearnRunShapeScale = LearnRunShapeScale(),
    val sizes: LearnRunSizeScale = LearnRunSizeScale(),
    val elevation: LearnRunElevation = LearnRunElevation(),
)

internal val LocalLearnRunDimens = staticCompositionLocalOf { LearnRunDimens() }
