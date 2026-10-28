package com.learnrun.core.designsystem.component

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** [RunMap] 바탕 그림. */
enum class RunMapScenery {
    /** 누리강·새벽교가 있는 가상 강변 동네. 달리기·결과 화면 기본 지도다. */
    RIVERSIDE,

    /** 길만 있는 도심 격자(시안 218:2·219:2). 출발 전 카드 지도에 쓰고, 경로·이름표는 그리지 않는다. */
    CITY_GRID,
}

// 시안의 도심 격자 지도를 옮긴 것이다. 아래 색·거리 값은 지도 그림 데이터라 토큰으로 빼지 않는다. 단위는 dp다.
private val GridRoad = Color(0xFFFFFFFF)
private val GridBlock = Color(0xFFF2F0EB)
private val GridBlockLine = Color(0xFFE6E2DA)
private val GridBuilding = Color(0xFFE3DFD6)
private val GridPark = Color(0xFFCDE7BF)

// 블록 크기(가로·세로)와 길 폭. 블록마다 조금씩 다르게 잡는다.
private const val BLOCK_W_MIN = 34f
private const val BLOCK_W_MAX = 50f
private const val BLOCK_H_MIN = 28f
private const val BLOCK_H_MAX = 34f
private const val ROAD = 4f
private const val LOT_GAP = 3f
private const val LOT_INSET = 2.5f
private const val LOT_W_MIN = 9f
private const val LOT_W_MAX = 15f
private const val LOT_H_MIN = 8f
private const val LOT_H_MAX = 11f
private const val LOT_CHANCE = 0.85f
private const val PARK_CHANCE = 0.18f

// 격자를 조금 기울인다(라디안, 시계 반대 방향).
private const val TILT = -0.08f
private const val SEED = 218

/** 도심 격자 장면. 지금 위치는 [padTop]·[padBottom]을 뺀 영역 가운데에 둔다. */
internal fun buildCityGridScene(
    width: Float,
    height: Float,
    padTop: Float,
    padBottom: Float,
): RunMapScene {
    val random = Random(SEED)
    val center = Offset(width / 2f, padTop + (height - padTop - padBottom) / 2f)
    val cos = cos(TILT)
    val sin = sin(TILT)

    // 기울여도 모서리가 비지 않게 화면보다 넓게 깐다.
    val margin = BLOCK_W_MAX * 2
    val shapes = mutableListOf<MapShape>()
    shapes += MapShape(rect(-margin, -margin, width + margin, height + margin, center, cos, sin), fill = GridRoad)
    var top = -margin
    while (top < height + margin) {
        val rowHeight = BLOCK_H_MIN + random.nextFloat() * (BLOCK_H_MAX - BLOCK_H_MIN)
        // 줄마다 시작점을 어긋나게 해 세로 길이 조금씩 꺾여 보이게 한다.
        var left = -margin - random.nextFloat() * BLOCK_W_MIN
        while (left < width + margin) {
            val blockWidth = BLOCK_W_MIN + random.nextFloat() * (BLOCK_W_MAX - BLOCK_W_MIN)
            val x0 = left + ROAD / 2
            val y0 = top + ROAD / 2
            val x1 = left + blockWidth - ROAD / 2
            val y1 = top + rowHeight - ROAD / 2
            if (random.nextFloat() < PARK_CHANCE) {
                shapes += MapShape(rect(x0, y0, x1, y1, center, cos, sin), fill = GridPark)
            } else {
                shapes +=
                    MapShape(
                        rect(x0, y0, x1, y1, center, cos, sin),
                        fill = GridBlock,
                        stroke = GridBlockLine,
                        strokeWidth = 1f,
                        cap = StrokeCap.Butt,
                    )
                shapes +=
                    lots(x0, y0, x1, y1, random).map { MapShape(rect(it[0], it[1], it[2], it[3], center, cos, sin), fill = GridBuilding) }
            }
            left += blockWidth
        }
        top += rowHeight
    }
    return RunMapScene(shapes = shapes, labels = emptyList(), me = center, heading = 0f)
}

// 블록 안 건물. 위·아래 두 줄로 작은 건물을 늘어놓고 군데군데 비운다.
private fun lots(
    x0: Float,
    y0: Float,
    x1: Float,
    y1: Float,
    random: Random,
): List<FloatArray> {
    val out = mutableListOf<FloatArray>()
    // 두 줄이 들어가면 줄 높이를 블록에 맞춰 줄인다.
    val maxH = minOf(LOT_H_MAX, (y1 - y0 - LOT_INSET * 2 - LOT_GAP) / 2)
    val rows = if (maxH >= LOT_H_MIN) 2 else 1
    for (r in 0 until rows) {
        var x = x0 + LOT_INSET
        while (true) {
            val w = LOT_W_MIN + random.nextFloat() * (LOT_W_MAX - LOT_W_MIN)
            if (x + w > x1 - LOT_INSET) break
            val h =
                if (rows ==
                    2
                ) {
                    LOT_H_MIN + random.nextFloat() * (maxH - LOT_H_MIN)
                } else {
                    LOT_H_MIN + random.nextFloat() * (LOT_H_MAX - LOT_H_MIN)
                }
            if (random.nextFloat() < LOT_CHANCE) {
                val top = if (r == 0) y0 + LOT_INSET else y1 - LOT_INSET - h
                out += floatArrayOf(x, top, x + w, top + h)
            }
            x += w + LOT_GAP
        }
    }
    return out
}

// 직사각형을 [center] 기준으로 기울인 닫힌 경로.
private fun rect(
    x0: Float,
    y0: Float,
    x1: Float,
    y1: Float,
    center: Offset,
    cos: Float,
    sin: Float,
): Path {
    fun point(
        x: Float,
        y: Float,
    ): Offset {
        val dx = x - center.x
        val dy = y - center.y
        return Offset(center.x + dx * cos - dy * sin, center.y + dx * sin + dy * cos)
    }
    val corners = listOf(point(x0, y0), point(x1, y0), point(x1, y1), point(x0, y1))
    return Path().apply {
        moveTo(corners[0].x, corners[0].y)
        corners.drop(1).forEach { lineTo(it.x, it.y) }
        close()
    }
}
