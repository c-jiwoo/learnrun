package com.learnrun.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** 지형 하나의 하늘·땅·섬 색. 하늘은 위에서 지평선까지 세 단계로 잇는다. */
@Immutable
data class ZonePalette(
    val name: String,
    val skyTop: Color,
    val skyMiddle: Color,
    val skyHorizon: Color,
    val ground: Color,
    val accent: Color,
    val islandTop: Color,
    val islandLip: Color,
    val islandSoil: Color,
    val islandRock: Color,
    val onSky: Color,
) {
    fun skyBrush(): Brush = Brush.verticalGradient(listOf(skyTop, skyMiddle, skyHorizon))
}

/** 도시부터 우주까지 10개 지형. 지형마다 3단계씩, 단계 번호로 지형을 고를 때는 [forStage]를 쓴다. */
@Immutable
data class LearnRunZones(
    val all: List<ZonePalette>,
) {
    fun forStage(stage: Int): ZonePalette = all[((stage - 1) / STAGES_PER_ZONE).coerceIn(0, all.lastIndex)]

    companion object {
        const val STAGES_PER_ZONE = 3
    }
}

private val darkText = Color(0xFF141A2E)

private fun zone(
    name: String,
    sky: Triple<Long, Long, Long>,
    ground: Long,
    accent: Long,
    island: List<Long>,
    onSky: Color = darkText,
) = ZonePalette(
    name = name,
    skyTop = Color(sky.first),
    skyMiddle = Color(sky.second),
    skyHorizon = Color(sky.third),
    ground = Color(ground),
    accent = Color(accent),
    islandTop = Color(island[0]),
    islandLip = Color(island[1]),
    islandSoil = Color(island[2]),
    islandRock = Color(island[3]),
    onSky = onSky,
)

internal val DioramaZones =
    LearnRunZones(
        listOf(
            zone(
                "도시",
                Triple(0xFFA9CDF2, 0xFFD3E3F3, 0xFFE8ECF2),
                ground = 0xFFE4E8EE,
                accent = 0xFF5C76FF,
                island = listOf(0xFFCFE6C1, 0xFF93C27F, 0xFFDDB892, 0xFFAE9E91),
            ),
            zone(
                "강변",
                Triple(0xFF9CCFF5, 0xFFCDE8F5, 0xFFE1F1DA),
                ground = 0xFFD3EDC6,
                accent = 0xFF2FA4D9,
                island = listOf(0xFFBFE3AE, 0xFF8CC377, 0xFFD9B48F, 0xFFA8988C),
            ),
            zone(
                "숲",
                Triple(0xFF94CBEB, 0xFFC9E6DA, 0xFFDDEFD3),
                ground = 0xFFC6E4B8,
                accent = 0xFF2F9E5B,
                island = listOf(0xFFA9D899, 0xFF74B262, 0xFFC9A07A, 0xFF97887D),
            ),
            zone(
                "바다",
                Triple(0xFF6FC0F0, 0xFFA9DDF7, 0xFFE6F2F2),
                ground = 0xFF8CCBEE,
                accent = 0xFF1E9BD7,
                island = listOf(0xFF8CCBEE, 0xFF62B1E2, 0xFFEED7A8, 0xFFB3A18D),
            ),
            zone(
                "사막",
                Triple(0xFF8FC4F0, 0xFFF7DDAE, 0xFFF6E3B9),
                ground = 0xFFF6E3B9,
                accent = 0xFFE09A2B,
                island = listOf(0xFFF6E3B9, 0xFFEACB91, 0xFFE4BA84, 0xFFCB9165),
            ),
            zone(
                "협곡",
                Triple(0xFFB9A6E8, 0xFFF4C2A6, 0xFFF1D4BA),
                ground = 0xFFF1D4BA,
                accent = 0xFFD0643C,
                island = listOf(0xFFF1D4BA, 0xFFE3AA86, 0xFFD98860, 0xFFB66141),
            ),
            zone(
                "설원",
                Triple(0xFFB7D2EE, 0xFFDCE8F5, 0xFFF1F6FC),
                ground = 0xFFF1F6FC,
                accent = 0xFF6FA3D8,
                island = listOf(0xFFF1F6FC, 0xFFDCE8F5, 0xFFC4D6EB, 0xFF9BA9BF),
            ),
            zone(
                "설산",
                Triple(0xFF7FB2F5, 0xFFB5D3FA, 0xFFDCE9FA),
                ground = 0xFFE4ECF7,
                accent = 0xFF5A7FD6,
                island = listOf(0xFFE4ECF7, 0xFFCCDAEE, 0xFFB5C8E2, 0xFF8E9CB6),
            ),
            zone(
                "하늘",
                Triple(0xFF4F9DF2, 0xFF8CC2F7, 0xFFC4E0FB),
                ground = 0xFFDDEEFF,
                accent = 0xFF3D8BF2,
                island = listOf(0xFFFFFFFF, 0xFFE8F1FC, 0xFFEDF4FD, 0xFFD2E1F5),
            ),
            zone(
                "우주",
                Triple(0xFF070A22, 0xFF121641, 0xFF161A4A),
                ground = 0xFF22266A,
                accent = 0xFF7C4DFF,
                island = listOf(0xFF3A3F8F, 0xFF8A63FF, 0xFF2D3176, 0xFF1E2155),
                onSky = Color.White,
            ),
        ),
    )

internal val LocalLearnRunZones = staticCompositionLocalOf { DioramaZones }

/**
 * 지형 하늘 위에 바탕 없이 바로 쓰는 글자의 색. 홈이 화면에 보이는 하늘 지형의 [ZonePalette.onSky]를 넣고,
 * 홈 위 줄처럼 다른 모듈이 그리는 하늘 위 글자가 읽는다. 하늘 밖이면 [Color.Unspecified]다(S15P31E104-673).
 */
val LocalSkyContentColor = compositionLocalOf { Color.Unspecified }
