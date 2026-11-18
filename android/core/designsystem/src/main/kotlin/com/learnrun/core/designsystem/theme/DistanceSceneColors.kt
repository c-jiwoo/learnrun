package com.learnrun.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** 누적 거리 장면의 떠 있는 섬 하나. 윗면·가장자리·흙·바위와 그 섬 뒤 하늘·지평선 색. */
@Immutable
data class LearnRunDistanceIsland(
    val top: Color,
    val lip: Color,
    val soil: Color,
    val rock: Color,
    val sky: Color,
    val horizon: Color,
)

/**
 * 누적 거리 장면(내 기록 > 누적 거리) 전용 색. 장면 배경·경로·목표 막대·마스코트 효과와
 * 랜드마크 아이콘 18개가 쓰는 색을 모았다. 값은 DESIGN.md의 '누적 거리 장면'과 같다.
 */
@Immutable
data class LearnRunDistanceScene(
    // 장면 배경과 경로
    val spaceSkyDeep: Color = Color(0xFF070A22),
    val spaceSkyMid: Color = Color(0xFF121641),
    val star: Color = Color(0xFFFFFFFF),
    val cloud: Color = Color(0xFFFFFFFF),
    val path: Color = Color(0xFF5C76FF),
    val pathTrailDash: Color = Color(0xFFFFFFFF),
    val flightTrail: Color = Color(0xFF9DB0FF),
    val flightPostEmpty: Color = Color(0xFF141A2E),
    val bridgeRope: Color = Color(0xFFA8988C),
    val bridgePlank: Color = Color(0xFFD9B48F),
    // 목표 막대
    val goalBarStart: Color = Color(0xFF5C76FF),
    val goalBarEnd: Color = Color(0xFF7C4DFF),
    val goalBarDoneStart: Color = Color(0xFF2FA4D9),
    val goalBarDoneEnd: Color = Color(0xFF2F9E5B),
    // 마스코트 불꽃·도착 효과
    val flameCore: Color = Color(0xFFFFFBE6),
    val flameMid: Color = Color(0xFFFFD36A),
    val flameOuter: Color = Color(0xFFFF8A4C),
    val spark: Color = Color(0xFFFFD36A),
    val burstGold: Color = Color(0xFFFFC65C),
    val burstBlue: Color = Color(0xFF5C76FF),
    val burstRed: Color = Color(0xFFFF7A68),
    val burstGreen: Color = Color(0xFF5CC9A0),
    val glowInner: Color = Color(0xFFFFE07A),
    val shadow: Color = Color(0xFF141A2E),
    // 섬 지형: 강변 → 숲 → 사막 → 협곡 → 설원
    val islandZones: List<LearnRunDistanceIsland> = DefaultDistanceIslands,
    // 아이콘 공용
    val iconWhite: Color = Color(0xFFFFFFFF),
    val iconInk: Color = Color(0xFF3E4660),
    val iconShade: Color = Color(0xFF000000),
    val iconRed: Color = Color(0xFFFF7A68),
    val iconRedDark: Color = Color(0xFFE5483A),
    val iconBlue: Color = Color(0xFF3D5AFE),
    val iconBlueLip: Color = Color(0xFF2F33B8),
    val iconGold: Color = Color(0xFFFFC65C),
    val iconGoldDark: Color = Color(0xFFE09A2B),
    val iconGreenLight: Color = Color(0xFFA9D899),
    val iconGreenDark: Color = Color(0xFF74B262),
    val iconGreenHighlight: Color = Color(0xFFC6E4B8),
    val iconTealLight: Color = Color(0xFF5CC9A0),
    val iconTealDark: Color = Color(0xFF2F9E7B),
    val iconStoneLight: Color = Color(0xFFE4E8EE),
    val iconStoneDark: Color = Color(0xFFC5CCDC),
    val iconStoneTop: Color = Color(0xFFF4F6FB),
    val iconWood: Color = Color(0xFFD9B48F),
    val iconWoodDark: Color = Color(0xFFA8988C),
    val iconRibbon: Color = Color(0xFFE8892B),
    val iconRibbonBlue: Color = Color(0xFF2FA4D9),
    val iconPole: Color = Color(0xFF9BA9BF),
    val iconPoleLight: Color = Color(0xFFC4D6EB),
    val iconGlass: Color = Color(0xFFDCE8F5),
    val iconWaterLight: Color = Color(0xFF8CCBEE),
    val iconWater: Color = Color(0xFF62B1E2),
    // 에펠탑
    val iconEiffelLight: Color = Color(0xFFCB9165),
    val iconEiffelDark: Color = Color(0xFFB66141),
    val iconEiffelLine: Color = Color(0xFFE3AA86),
    // 한라산
    val iconLake: Color = Color(0xFF6FC0F0),
    // 에베레스트
    val iconSnowLight: Color = Color(0xFFB5C8E2),
    val iconSnowDark: Color = Color(0xFF8E9CB6),
    // 마리아나 해구
    val iconDeepSeaTop: Color = Color(0xFF4F9DF2),
    val iconDeepSeaBottom: Color = Color(0xFF1E2A78),
    val iconSeabed: Color = Color(0xFF141A4E),
    // 파나마 운하
    val iconContainerOrange: Color = Color(0xFFFF8A4C),
    val iconShipWindow: Color = Color(0xFF9DB0FF),
    // 만리장성
    val iconWallHill: Color = Color(0xFF9BBF8A),
    val iconWall: Color = Color(0xFFC9B79C),
    val iconWallTop: Color = Color(0xFFE4D6BE),
    val iconWallTower: Color = Color(0xFFB5A28A),
    val iconWallDoor: Color = Color(0xFF6E5F52),
    val iconWallWindow: Color = Color(0xFF5E5146),
    // 사하라
    val iconSandLight: Color = Color(0xFFF6E3B9),
    val iconSand: Color = Color(0xFFEACB91),
    val iconCamel: Color = Color(0xFFD9A066),
    val iconCamelDark: Color = Color(0xFFB97A45),
    // 제주 올레(돌하르방)
    val iconBasaltLight: Color = Color(0xFF9A948E),
    val iconBasalt: Color = Color(0xFF78726D),
    val iconBasaltDark: Color = Color(0xFF5E5955),
    // 시베리아 횡단 열차
    val iconRail: Color = Color(0xFF8A92A6),
    val iconTrainRoof: Color = Color(0xFFB8352A),
    // 남극에서 북극(펭귄)
    val iconPenguin: Color = Color(0xFF2B3350),
    val iconPenguinWing: Color = Color(0xFF1F2640),
    val iconPenguinBeak: Color = Color(0xFFFFB24A),
    // 지구 중심·지구 한 바퀴
    val iconEarthCrust: Color = Color(0xFFD9B48F),
    val iconEarthMantle: Color = Color(0xFFE8892B),
    val iconEarthOuterCore: Color = Color(0xFFFFB24A),
    val iconEarthInnerCore: Color = Color(0xFFFFE07A),
    val iconOcean: Color = Color(0xFF6FC0F0),
    val iconLand: Color = Color(0xFF74B262),
    // 위성
    val iconSolarPanel: Color = Color(0xFF3D5AFE),
    val iconSolarPanelLine: Color = Color(0xFF9DB0FF),
    // 달
    val iconMoon: Color = Color(0xFFECE8DC),
    val iconMoonDark: Color = Color(0xFFC9C2B0),
)

private val DefaultDistanceIslands =
    listOf(
        // 강변
        LearnRunDistanceIsland(
            top = Color(0xFFBFE3AE),
            lip = Color(0xFF8CC377),
            soil = Color(0xFFD9B48F),
            rock = Color(0xFFA8988C),
            sky = Color(0xFF9CCFF5),
            horizon = Color(0xFFE1F1DA),
        ),
        // 숲
        LearnRunDistanceIsland(
            top = Color(0xFFA9D899),
            lip = Color(0xFF74B262),
            soil = Color(0xFFC9A07A),
            rock = Color(0xFF97887D),
            sky = Color(0xFF94CBEB),
            horizon = Color(0xFFDDEFD3),
        ),
        // 사막
        LearnRunDistanceIsland(
            top = Color(0xFFF6E3B9),
            lip = Color(0xFFEACB91),
            soil = Color(0xFFE4BA84),
            rock = Color(0xFFCB9165),
            sky = Color(0xFF8FC4F0),
            horizon = Color(0xFFF7DDAE),
        ),
        // 협곡
        LearnRunDistanceIsland(
            top = Color(0xFFF1D4BA),
            lip = Color(0xFFE3AA86),
            soil = Color(0xFFD98860),
            rock = Color(0xFFB66141),
            sky = Color(0xFF9A88D8),
            horizon = Color(0xFFF4C2A6),
        ),
        // 설원
        LearnRunDistanceIsland(
            top = Color(0xFFF1F6FC),
            lip = Color(0xFFDCE8F5),
            soil = Color(0xFFC4D6EB),
            rock = Color(0xFF9BA9BF),
            sky = Color(0xFF3B4A9A),
            horizon = Color(0xFFDCE8F5),
        ),
    )

val LocalLearnRunDistanceScene = staticCompositionLocalOf { LearnRunDistanceScene() }
