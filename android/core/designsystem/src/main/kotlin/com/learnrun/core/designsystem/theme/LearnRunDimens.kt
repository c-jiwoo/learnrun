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
    val segmentInset: Dp = 5.dp,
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
    val swatch: Shape = RoundedCornerShape(7.dp),
    // 순서 목록의 번호 칸.
    val badge: Shape = RoundedCornerShape(10.dp),
    val pill: Shape = RoundedCornerShape(percent = 50),
    val circle: Shape = CircleShape,
    val choice: Shape = RoundedCornerShape(22.dp),
    val field: Shape = RoundedCornerShape(20.dp),
    val squareKey: Shape = RoundedCornerShape(20.dp),
    val iconTile: Shape = RoundedCornerShape(16.dp),
    val checkbox: Shape = RoundedCornerShape(10.dp),
    val iconKey: Shape = RoundedCornerShape(percent = 34),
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
    val playIcon: Dp = 30.dp,
    val holdRingStroke: Dp = 4.dp,
    val runMap: Dp = 300.dp,
    val gaugeHeight: Dp = 16.dp,
    val gaugeMarkerWidth: Dp = 8.dp,
    val gaugeMarkerHeight: Dp = 30.dp,
    val gaugeMarkerBorder: Dp = 2.dp,
    val icon: Dp = 20.dp,
    val controlIcon: Dp = 22.dp,
    val iconSmall: Dp = 14.dp,
    val segmentOption: Dp = 46.dp,
    val swatch: Dp = 22.dp,
    val statusDot: Dp = 8.dp,
    val stepDot: Dp = 10.dp,
    val stepDotActive: Dp = 28.dp,
    val countdownRing: Dp = 196.dp,
    val mapPreview: Dp = 240.dp,
    val switchWidth: Dp = 54.dp,
    val switchHeight: Dp = 34.dp,
    val switchThumb: Dp = 28.dp,
    val navItemHeight: Dp = 52.dp,
    val navItemWidth: Dp = 80.dp,
    val navIslandPadding: Dp = 7.dp,
    val sheetHandleWidth: Dp = 44.dp,
    val sheetHandleHeight: Dp = 5.dp,
    val progressBar: Dp = 8.dp,
    val radio: Dp = 26.dp,
    val checkbox: Dp = 30.dp,
    val field: Dp = 58.dp,
    val iconTile: Dp = 46.dp,
    val choiceTile: Dp = 60.dp,
    val squareKey: Dp = 60.dp,
    val selectionBorder: Dp = 2.dp,
    val fieldBorder: Dp = 1.5.dp,
    // 흰 알약(LearnRunPillTone.SURFACE·SURFACE_CAUTION) 테두리.
    val tagBorder: Dp = 1.dp,
    val focusRing: Dp = 6.dp,
    val iconKey: Dp = 32.dp,
    val settingsRow: Dp = 58.dp,
    val avatar: Dp = 64.dp,
    val avatarSmall: Dp = 44.dp,
    // 프로필 화면 머리의 큰 아바타와 그 오른쪽 아래에 붙는 카메라 배지.
    val avatarLarge: Dp = 84.dp,
    val avatarBadge: Dp = 32.dp,
    val settingsHeader: Dp = 176.dp,
    val settingsObject: Dp = 160.dp,
    val settingsObjectLarge: Dp = 168.dp,
    val settingsObjectSmall: Dp = 132.dp,
    val runProgressBar: Dp = 12.dp,
    val voiceBadge: Dp = 26.dp,
    val noticeIcon: Dp = 30.dp,
    // 주의 안내 배너(LearnRunNoticeBanner) 머리 아이콘 타일
    val noticeTile: Dp = 38.dp,
    val stepBadge: Dp = 30.dp,
    // 경로 지도 블록 높이·선 두께·출발/도착 점 지름(009 RouteCanvas·KakaoRouteMap).
    val routeMapHeight: Dp = 200.dp,
    val routeLine: Dp = 4.dp,
    val routeMarker: Dp = 12.dp,
    val chartHeight: Dp = 200.dp,
    val chartCompactHeight: Dp = 120.dp,
    val chartNoticeWidth: Dp = 240.dp,
    val chartStroke: Dp = 2.dp,
    val chartGapStroke: Dp = 3.dp,
    val chartMarker: Dp = 8.dp,
    // 011 기록: 누적 거리 그림 높이, 기록 상세 머리 섬 칸 높이, 이번 주 달린 날 블록 크기.
    val recordScene: Dp = 230.dp,
    val recordHero: Dp = 300.dp,
    val recordBlock: Dp = 56.dp,
    // 휠 피커 한 줄 높이. 보이는 줄 5개라 열 높이는 이 값의 다섯 배다.
    val wheelRow: Dp = 44.dp,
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
    val option: Keycap = Keycap(lip = 3.dp, pressedLip = 1.dp, shadowColor = Color(0x1A243060), shadowBlur = 12.dp, shadowOffsetY = 6.dp),
    val optionPrimary: Keycap =
        Keycap(lip = 3.dp, pressedLip = 1.dp, shadowColor = Color(0x473D5AFE), shadowBlur = 12.dp, shadowOffsetY = 6.dp),
    val tag: Keycap = Keycap(lip = 3.dp, pressedLip = 3.dp, shadowColor = Color(0x1F243060), shadowBlur = 16.dp, shadowOffsetY = 8.dp),
    val switchTrack: Keycap =
        Keycap(lip = 2.dp, pressedLip = 2.dp, shadowColor = Color.Transparent, shadowBlur = 0.dp, shadowOffsetY = 0.dp),
    val switchThumb: Keycap =
        Keycap(lip = 3.dp, pressedLip = 3.dp, shadowColor = Color(0x1F141A2E), shadowBlur = 8.dp, shadowOffsetY = 4.dp),
    val navIsland: Keycap =
        Keycap(lip = 5.dp, pressedLip = 5.dp, shadowColor = Color(0x33141E3C), shadowBlur = 34.dp, shadowOffsetY = 18.dp),
    val sheet: Keycap =
        Keycap(lip = 6.dp, pressedLip = 6.dp, shadowColor = Color(0x38141E3C), shadowBlur = 40.dp, shadowOffsetY = (-18).dp),
    val mark: Keycap =
        Keycap(lip = 2.dp, pressedLip = 2.dp, shadowColor = Color.Transparent, shadowBlur = 0.dp, shadowOffsetY = 0.dp),
    val choice: Keycap =
        Keycap(lip = 5.dp, pressedLip = 2.dp, shadowColor = Color(0x17243060), shadowBlur = 22.dp, shadowOffsetY = 12.dp),
    val choiceSelected: Keycap =
        Keycap(lip = 2.dp, pressedLip = 2.dp, shadowColor = Color(0x2E3D5AFE), shadowBlur = 14.dp, shadowOffsetY = 6.dp),
    val fieldFocus: Keycap =
        Keycap(lip = 4.dp, pressedLip = 4.dp, shadowColor = Color.Transparent, shadowBlur = 0.dp, shadowOffsetY = 0.dp),
    val iconKey: Keycap =
        Keycap(lip = 3.dp, pressedLip = 3.dp, shadowColor = Color.Transparent, shadowBlur = 0.dp, shadowOffsetY = 0.dp),
)

@Immutable
data class LearnRunDimens(
    val spacing: LearnRunSpacingScale = LearnRunSpacingScale(),
    val shapes: LearnRunShapeScale = LearnRunShapeScale(),
    val sizes: LearnRunSizeScale = LearnRunSizeScale(),
    val elevation: LearnRunElevation = LearnRunElevation(),
)

internal val LocalLearnRunDimens = staticCompositionLocalOf { LearnRunDimens() }
