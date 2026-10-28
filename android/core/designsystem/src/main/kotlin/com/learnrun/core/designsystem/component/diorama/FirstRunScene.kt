package com.learnrun.core.designsystem.component.diorama

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.component.LearnRunIconTile
import com.learnrun.core.designsystem.component.keycap
import com.learnrun.core.designsystem.theme.IconTileColors
import com.learnrun.core.designsystem.theme.LearnRunColors
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.designsystem.theme.LearnRunZones
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/** 첫 실행 화면 머리의 디오라마. 화면마다 도시 섬 앞마당 소품과 하늘(새벽 → 아침)이 다르다. */
enum class FirstRunScene {
    /** 로그인: 도시에서 우주까지 떠 있는 섬 10개와 하늘길. */
    JOURNEY,

    /** 닉네임: 앞마당 팻말에 이름을 적는다. */
    NICKNAME,

    /** 가입 동의·재동의: 앞마당 금고와 방패 배지. */
    CONSENT,

    /** 달리기 경험: 앞마당 트랙. */
    EXPERIENCE,

    /** 쉬지 않고 달린 시간: 앞마당 시계탑. */
    RUN_ANSWER,

    /** 목표: 앞마당 이정표. */
    GOAL,

    /** 주간 빈도: 앞마당 깃발 세 개. */
    FREQUENCY,

    /** 권한 안내: 섬 가운데 위치 핀. */
    PERMISSION,

    /** 배터리 안내: 섬 위 배터리. */
    BATTERY,

    /** 알림 안내: 아침 하늘, 앞마당 가로등과 벤치. */
    REMINDER,
}

// 캔버스 원본은 390px 폭이고 1px을 화면 폭 / 390으로 늘려 그린다. 하늘은 844px 높이 기준이다.
private const val VIEW_WIDTH = 390f
private const val SKY_HEIGHT = 844f
private const val CIRCLE_FARTHEST_CORNER = 0.7071f
private const val SIGN_SKEW_DEGREES = 26.57
private const val SIGN_FONT = 13f
private const val NODE_BOX = 72f
private const val NODE_SCALE = 0.62f
private const val NODE_LIFT = 22f
private const val LOCK_SIZE = 34f
private const val LOCK_ICON = 18f
private const val TILE_SIZE = 46f
private const val BLOB_ALPHA = 0.55f

// 로그인 장면 이름표·출발 라벨(원본 labels·node.tx/ty). 설원(7) 위로는 어두운 하늘이라 반투명 흰 이름표를 쓴다.
private const val DARK_LABEL_ZONE = 7
private val DARK_LABEL = Color.White.copy(alpha = 0.16f)
private const val START_TAG_DX = 24.0
private const val START_TAG_DY = 62.0
private val START_TAG_SHAPE = RoundedCornerShape(CornerSize(50), CornerSize(50), CornerSize(50), CornerSize(4.dp))
private const val BLOB_BLUR = 48f

private class Glow(
    val left: Float,
    val top: Float,
    val size: Float,
    val stops: List<Pair<Float, Color>>,
)

private class Blob(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

private class FloatingTile(
    val left: Float,
    val top: Float,
    val rotation: Float,
    @param:DrawableRes val icon: Int,
    val colors: (LearnRunColors) -> IconTileColors,
)

private class SceneSpec(
    val height: Float,
    val sky: List<Pair<Float, Color>>,
    val shapes: List<IsoShape>,
    val sun: Glow? = null,
    val sunOnTop: Boolean = false,
    val blob: Blob? = null,
    val sign: IsoPoint? = null,
    val lock: IsoPoint? = null,
    val node: IsoPoint? = null,
    val tiles: List<FloatingTile> = emptyList(),
    val zoneLabels: List<ZoneLabel> = emptyList(),
    val startTag: IsoPoint? = null,
)

/** 로그인 하늘길 섬 옆 이름표. [x]는 [alignEnd]면 오른쪽 끝, 아니면 왼쪽 끝이고 [y]는 위쪽이다. */
private class ZoneLabel(
    val zone: Int,
    val x: Float,
    val y: Float,
    val alignEnd: Boolean,
)

private fun stops(vararg pairs: Pair<Float, Int>) = pairs.map { (at, rgb) -> at to hex(rgb) }

private fun glow(
    left: Float,
    top: Float,
    size: Float,
    core: Int,
    warm: Int,
    halo: Triple<Int, Int, Int>,
) = Glow(
    left,
    top,
    size,
    listOf(
        0f to hex(core),
        0.26f to hex(warm),
        0.46f to rgba(halo.first, halo.second, halo.third, .45),
        0.70f to rgba(halo.first, halo.second, halo.third, 0.0),
    ),
)

private val SKY_CITY = stops(0f to 0xA9CDF2, 0.28f to 0xC7DCF3, 0.50f to 0xE8ECF2, 0.66f to 0xF6F7FB, 1f to 0xFFFFFF)
private val DAWN_PUFF = puffColors(0xFFF4EE, 0xF6DCD2)
private val DAY_PUFF = puffColors(0xFFFFFF, 0xE6EEF9)
private val POST = tri(0xB08A68, 0x9A7558, 0x7E5E46)

private fun FirstRunScene.spec(): SceneSpec =
    when (this) {
        FirstRunScene.JOURNEY -> journey()
        FirstRunScene.NICKNAME -> nickname()
        FirstRunScene.CONSENT -> consent()
        FirstRunScene.EXPERIENCE -> experience()
        FirstRunScene.RUN_ANSWER -> runAnswer()
        FirstRunScene.GOAL -> goal()
        FirstRunScene.FREQUENCY -> frequency()
        FirstRunScene.PERMISSION -> permission()
        FirstRunScene.BATTERY -> battery()
        FirstRunScene.REMINDER -> reminder()
    }

private fun journey(): SceneSpec {
    val xs = listOf(195, 300, 92, 290, 100, 284, 110, 276, 120, 250)

    class Isle(
        val x: Double,
        val y: Double,
        val a: Double,
    )
    val isles =
        xs.mapIndexed { z, x ->
            Isle(
                x.toDouble(),
                if (z == 0) 404.0 else Math.round(318 - (z - 1) * 34.5).toDouble(),
                if (z == 0) 12.0 else r1(12 - (z - 1) * 0.6),
            )
        }
    val scene = mutableListOf<IsoShape>()
    scene +=
        stars(
            listOf(
                doubleArrayOf(24.0, 18.0, 1.2),
                doubleArrayOf(70.0, 46.0, 0.9, 0.7),
                doubleArrayOf(118.0, 14.0, 1.4),
                doubleArrayOf(168.0, 34.0, 0.8, 0.6),
                doubleArrayOf(212.0, 10.0, 1.1),
                doubleArrayOf(300.0, 58.0, 0.9, 0.7),
                doubleArrayOf(44.0, 84.0, 0.8, 0.5),
                doubleArrayOf(356.0, 92.0, 0.9, 0.5),
                doubleArrayOf(148.0, 70.0, 0.7, 0.5),
            ),
        )
    scene += puff(46.0, 196.0, 1.2, DAY_PUFF) + puff(352.0, 262.0, 1.0, DAY_PUFF) + puff(40.0, 360.0, 1.3, DAY_PUFF)
    // 하늘길: 섬 가운데를 잇는 점선(섬보다 먼저 그려 뒤에 깔린다)
    val road = StringBuilder("M " + num(isles[0].x) + " " + num(isles[0].y - 10))
    for (i in 1 until isles.size) {
        val p = isles[i - 1]
        val q = isles[i]
        road.append(" Q " + num((p.x + q.x) / 2 + if (q.x > p.x) -20 else 20) + " " + num((p.y + q.y) / 2 + 14))
        road.append(" " + num(q.x) + " " + num(q.y))
    }
    scene += line(road.toString(), WHITE, 3.4, floatArrayOf(0.1f, 8f), alpha = 0.9)
    for (z in 9 downTo 1) scene += miniIsle(z, isles[z].x, isles[z].y, isles[z].a)
    val city = cityHero(195.0, 404.0, 12.0, depth = 26.0)
    scene += city.shapes
    val pad = city.p(2.5, 3.6, 0)
    // 이름표: 왼쪽 섬은 섬 오른쪽에, 오른쪽 섬은 섬 왼쪽에 붙인다(원본 labels).
    val labels =
        isles.drop(1).mapIndexed { i, s ->
            val z = i + 1
            val left = s.x < isles[0].x
            ZoneLabel(
                zone = z,
                x = (if (left) s.x + s.a * 3 + 6 else s.x - s.a * 3 - 6).roundToInt().toFloat(),
                y = (s.y - 10).toFloat(),
                alignEnd = !left,
            )
        }
    return SceneSpec(
        height = 500f,
        sky =
            stops(
                0f to 0x070A22,
                0.06f to 0x121641,
                0.11f to 0x2E3F9E,
                0.16f to 0x4F9DF2,
                0.26f to 0x8CC2F7,
                0.36f to 0xB5D3FA,
                0.46f to 0xD3E3F3,
                0.56f to 0xE8ECF2,
                0.66f to 0xF6F7FB,
                1f to 0xFFFFFF,
            ),
        shapes = scene,
        sun =
            Glow(
                318f,
                10f,
                56f,
                listOf(0f to hex(0xFFF6D8), 0.34f to hex(0xFFD98A), 0.52f to rgba(255, 200, 110, .35), 0.72f to rgba(255, 200, 110, 0.0)),
            ),
        sunOnTop = true,
        node = IsoPoint(pad.x, pad.y - NODE_LIFT),
        zoneLabels = labels,
        startTag = IsoPoint(pad.x + START_TAG_DX, pad.y - START_TAG_DY),
    )
}

private fun nickname(): SceneSpec {
    val board = tri(0xFFFFFF, 0xFFFBF3, 0xE3D9C8)
    val city =
        cityHero(195.0, 170.0, 15.0, depth = 34.0, lit = true) { p ->
            listOf(
                IsoProp(
                    6.1,
                    box(p, 1.4, 3.6, 0.13, 0.13, 1.9, POST) + box(p, 3.5, 3.6, 0.13, 0.13, 1.9, POST) +
                        box(p, 1.1, 3.55, 2.8, 0.16, 1.1, board, 0.85),
                ),
            )
        }
    val scene =
        stars(
            listOf(
                doubleArrayOf(34.0, 26.0, 1.1),
                doubleArrayOf(92.0, 18.0, 0.8, 0.7),
                doubleArrayOf(150.0, 40.0, 0.9, 0.6),
                doubleArrayOf(62.0, 70.0, 0.7, 0.5),
                doubleArrayOf(208.0, 22.0, 0.8, 0.5),
            ),
        ) + puff(60.0, 214.0, 1.3, DAWN_PUFF) + puff(350.0, 236.0, 1.0, DAWN_PUFF) + city.shapes
    return SceneSpec(
        height = 280f,
        sky = stops(0f to 0x2E2A6B, 0.16f to 0x7D68B8, 0.28f to 0xE7A4A0, 0.36f to 0xF7C9AE, 0.44f to 0xFCE8DC, 0.58f to 0xFFFFFF),
        shapes = scene,
        sun = glow(236f, 64f, 130f, 0xFFF1CF, 0xFFD39A, Triple(255, 190, 140)),
        sign = city.p(2.5, 3.71, 1.4),
    )
}

private fun consent(): SceneSpec {
    val safe = tri(0xEEF1FF, 0xC7CEF5, 0xA8B1E4)
    val city =
        cityHero(195.0, 150.0, 13.0, depth = 30.0, lit = true) { p ->
            listOf(
                IsoProp(
                    6.0,
                    box(p, 2.0, 3.0, 1.1, 1.1, 1.1, safe) +
                        listOf(
                            sh(poly(listOf(p(2.2, 4.1, 0.9), p(2.9, 4.1, 0.9), p(2.9, 4.1, 0.2), p(2.2, 4.1, 0.2))), hex(0xB3BCEB)),
                            sh(ell(p(2.55, 4.1, 0.55), 2.6, 2.6), hex(0x5C76FF)),
                        ),
                ),
            )
        }
    val scene =
        stars(listOf(doubleArrayOf(30.0, 24.0, 1.0), doubleArrayOf(96.0, 16.0, 0.8, 0.7), doubleArrayOf(146.0, 34.0, 0.8, 0.6))) +
            puff(54.0, 196.0, 1.2, DAWN_PUFF) + puff(344.0, 210.0, 0.9, DAWN_PUFF) + city.shapes
    val top = city.p(2.55, 3.55, 1.1)
    return SceneSpec(
        height = 236f,
        sky = stops(0f to 0x3A3277, 0.13f to 0x8C70BA, 0.24f to 0xEDAFA0, 0.31f to 0xF9D3BC, 0.38f to 0xFDEDE3, 0.52f to 0xFFFFFF),
        shapes = scene,
        sun = glow(244f, 58f, 120f, 0xFFF3D6, 0xFFD9A2, Triple(255, 196, 146)),
        lock = IsoPoint(Math.round(top.x - LOCK_SIZE / 2).toDouble(), Math.round(top.y - 44).toDouble()),
    )
}

private fun experience(): SceneSpec {
    // 앞마당 트랙: 바깥 고리(적갈색) → 안쪽 잔디 → 레인 점선
    fun ring(
        p: Iso,
        k: Double,
    ) = poly(
        (0 until 28).map {
            val t = it / 28.0 * PI * 2
            p(2.5 + cos(t) * 1.25 * k, 3.7 + sin(t) * 0.8 * k, 0)
        },
    )
    val city =
        cityHero(195.0, 158.0, 14.0, depth = 32.0, lit = true) { p ->
            listOf(
                IsoProp(
                    -1.0,
                    listOf(
                        sh(ring(p, 1.0), hex(0xE58A6B)),
                        sh(ring(p, 0.66), hex(0xBFE3AE)),
                        line(ring(p, 0.83), WHITE, 1.2, floatArrayOf(3f, 4f)),
                    ),
                ),
            )
        }
    val scene =
        stars(
            listOf(
                doubleArrayOf(28.0, 22.0, 1.1),
                doubleArrayOf(86.0, 14.0, 0.8, 0.7),
                doubleArrayOf(140.0, 38.0, 0.9, 0.6),
                doubleArrayOf(56.0, 72.0, 0.7, 0.5),
                doubleArrayOf(214.0, 20.0, 0.8, 0.5),
                doubleArrayOf(180.0, 64.0, 0.6, 0.4),
            ),
        ) + puff(56.0, 214.0, 1.3, DAWN_PUFF) + puff(352.0, 226.0, 1.0, DAWN_PUFF) + city.shapes
    return SceneSpec(
        height = 250f,
        sky = stops(0f to 0x2E2A6B, 0.14f to 0x8A6CB4, 0.26f to 0xEBAAA0, 0.34f to 0xF8D3BE, 0.42f to 0xFDEFE6, 0.56f to 0xFFFFFF),
        shapes = scene,
        sun = glow(246f, 116f, 120f, 0xFFEFC8, 0xFFCF94, Triple(255, 186, 140)),
    )
}

private fun runAnswer(): SceneSpec {
    // 앞마당 시계탑: 몸통 → 지붕 → 앞면 시계(바늘이 15분 언저리)
    val tower = tri(0xFFFFFF, 0xF1EEE8, 0xD8D2C6)
    val roof = listOf(hex(0x8E7BE8), hex(0x6C58D6))
    val ink = hex(0x141A2E)
    val city =
        cityHero(195.0, 158.0, 14.0, depth = 32.0, lit = true) { p ->
            val ap = p(2.5, 3.6, 3.5)
            val c = p(2.5, 4.0, 2.05)
            listOf(
                IsoProp(
                    6.1,
                    box(p, 2.1, 3.2, 0.8, 0.8, 2.7, tower) +
                        listOf(
                            sh(poly(listOf(ap, p(2.0, 4.1, 2.7), p(3.0, 4.1, 2.7))), roof[0]),
                            sh(poly(listOf(ap, p(3.0, 4.1, 2.7), p(3.0, 3.1, 2.7))), roof[1]),
                            IsoShape(ell(c, 5.2, 5.6), WHITE, stroke = roof[1], strokeWidth = 1.4f),
                            line(pl(listOf(c, pt(c.x, c.y - 4))), ink, 1.4),
                            line(pl(listOf(c, pt(c.x + 3.4, c.y + 0.6))), ink, 1.4),
                            sh(poly(listOf(p(2.35, 4.0, 0.7), p(2.65, 4.0, 0.7), p(2.65, 4.0, 0), p(2.35, 4.0, 0))), hex(0xC7BFF5)),
                        ),
                ),
            )
        }
    val morningPuff = puffColors(0xFFF6F0, 0xF6DFD4)
    val scene =
        stars(listOf(doubleArrayOf(34.0, 20.0, 1.0), doubleArrayOf(104.0, 14.0, 0.8, 0.6), doubleArrayOf(158.0, 36.0, 0.7, 0.5))) +
            puff(52.0, 210.0, 1.3, morningPuff) + puff(350.0, 226.0, 1.0, morningPuff) + city.shapes
    return SceneSpec(
        height = 250f,
        sky = stops(0f to 0x4A4C93, 0.14f to 0xA684B8, 0.26f to 0xF2BBA4, 0.34f to 0xF9DCC8, 0.42f to 0xFEF2EA, 0.56f to 0xFFFFFF),
        shapes = scene,
        sun = glow(250f, 96f, 120f, 0xFFF2D0, 0xFFD7A0, Triple(255, 196, 146)),
    )
}

private fun goal(): SceneSpec {
    val arrowShadow = rgba(0, 0, 0, .14)
    val city =
        cityHero(195.0, 150.0, 14.0, depth = 30.0) { p ->
            // 앞마당 이정표: 기둥 + 목표별 지형색 화살표 판 네 개
            val b = p(2.5, 3.7, 0)
            val out = box(p, 2.42, 3.62, 0.16, 0.16, 2.9, POST).toMutableList()

            fun arrow(
                y: Double,
                dir: Int,
                col: Color,
            ): List<IsoShape> {
                val x0 = b.x + if (dir > 0) 3 else -3
                val x1 = x0 + dir * 34
                val h = 9.0
                return listOf(
                    sh(
                        poly(listOf(pt(x0, y + 3), pt(x1, y + 3), pt(x1 + dir * 7, y + 3 + h / 2), pt(x1, y + 3 + h), pt(x0, y + 3 + h))),
                        arrowShadow,
                    ),
                    sh(poly(listOf(pt(x0, y), pt(x1, y), pt(x1 + dir * 7, y + h / 2), pt(x1, y + h), pt(x0, y + h))), col),
                )
            }
            val t = b.y - 2.9 * 14 * 0.9
            out += arrow(t + 4, 1, hex(0x2FA4D9)) + arrow(t + 15, -1, hex(0x1E9BD7)) + arrow(t + 26, 1, hex(0xD0643C)) +
                arrow(t + 37, -1, hex(0x3D8BF2))
            listOf(IsoProp(6.2, out))
        }
    val goalPuff = puffColors(0xFFFFFF, 0xF3E6E0)
    return SceneSpec(
        height = 236f,
        sky = stops(0f to 0x6F8FD8, 0.14f to 0xB7A6D6, 0.26f to 0xF5CDB4, 0.34f to 0xFAE4D4, 0.42f to 0xFFF5EE, 0.54f to 0xFFFFFF),
        shapes = puff(54.0, 200.0, 1.3, goalPuff) + puff(350.0, 216.0, 1.0, goalPuff) + city.shapes,
        sun = glow(254f, 72f, 120f, 0xFFF6DA, 0xFFE1AE, Triple(255, 214, 160)),
    )
}

private fun frequency(): SceneSpec {
    // 앞마당 깃발 세 개: 디딤돌 위에 하나씩
    val flagColors = listOf(hex(0xFF6B4A), hex(0xD9482A))
    val spots = listOf(1.5 to 3.95, 2.5 to 3.55, 3.5 to 3.15)
    val city =
        cityHero(195.0, 158.0, 14.0, depth = 32.0) { p ->
            spots.map { (x, y) -> IsoProp(x + y, box(p, x - 0.32, y - 0.32, 0.64, 0.64, 0.06, WHT) + flag(p, x, y, 2.0, flagColors)) }
        }
    val freqPuff = puffColors(0xFFFFFF, 0xEEE4DE)
    return SceneSpec(
        height = 250f,
        sky = stops(0f to 0x8DB8EE, 0.14f to 0xBCD3F2, 0.26f to 0xF4DCC8, 0.34f to 0xF9EBDF, 0.42f to 0xFFF8F2, 0.56f to 0xFFFFFF),
        shapes = puff(54.0, 210.0, 1.3, freqPuff) + puff(350.0, 222.0, 1.0, freqPuff) + city.shapes,
        sun = glow(258f, 52f, 120f, 0xFFFAE6, 0xFFEBC0, Triple(255, 232, 180)),
    )
}

private fun reminder(): SceneSpec {
    // 앞마당 가로등(기둥 + 등)과 벤치(앉는 판 + 등받이). 질문 5/5라 하늘은 다 밝았다.
    val pole = tri(0x5C6680, 0x4B5570, 0x3A4359)
    val lamp = tri(0xFFF6D8, 0xFFE6A3, 0xF2CC73)
    val bench = tri(0xE5C29F, 0xC99D74, 0xA87D58)
    val city =
        cityHero(195.0, 158.0, 14.0, depth = 32.0) { p ->
            listOf(
                IsoProp(6.3, box(p, 3.05, 3.15, 0.12, 0.12, 2.6, pole) + box(p, 2.93, 3.03, 0.36, 0.36, 0.3, lamp, 2.6)),
                IsoProp(5.8, box(p, 1.5, 3.9, 1.1, 0.35, 0.35, bench) + box(p, 1.5, 3.9, 1.1, 0.08, 0.35, bench, 0.35)),
            )
        }
    return SceneSpec(
        height = 248f,
        sky = stops(0f to 0xA9CDF2, 0.16f to 0xC7DCF3, 0.30f to 0xE8ECF2, 0.42f to 0xF6F7FB, 0.56f to 0xFFFFFF),
        shapes = puff(54.0, 206.0, 1.3, DAY_PUFF) + puff(352.0, 220.0, 1.0, DAY_PUFF) + puff(90.0, 112.0, 0.8, DAY_PUFF) + city.shapes,
        sun = glow(276f, 26f, 110f, 0xFFFFFF, 0xFFF4D2, Triple(255, 244, 210)),
    )
}

private fun permission(): SceneSpec {
    val p = Iso(195.0, 116.0, 17.0)
    val scene = mutableListOf<IsoShape>()
    scene += puff(62.0, 112.0, 1.1, DAY_PUFF) + puff(342.0, 236.0, 0.9, DAY_PUFF)
    scene += island(p, 5, 1.2, 42.0, 0)
    // 가운데 핀을 피해서 뒤쪽엔 건물, 앞쪽엔 나무
    val objs =
        mutableListOf(
            IsoProp(1.0, building(p, 0.3, 0.3, 0.9, 0.9, 2.2, LAV)),
            IsoProp(2.2, building(p, 1.6, 0.3, 0.8, 0.7, 1.4, WHT)),
            IsoProp(2.6, building(p, 0.3, 1.6, 0.7, 0.8, 1.2, BLU)),
            IsoProp(3.6, building(p, 3.4, 0.4, 0.8, 0.8, 1.8, BLU)),
            IsoProp(5.0, tree(p, 0.8, 4.2, 1.0, GRN)),
            IsoProp(7.7, tree(p, 4.3, 3.4, 1.05, GRN)),
            IsoProp(8.8, tree(p, 4.4, 4.4, 0.85, GRN)),
        )
    // 위치 핀: 바닥 그림자 → 몸통 → 오른쪽 그늘 → 하이라이트 → 구멍
    val base = p(2.7, 2.7, 0)
    val cx = base.x
    val ty = base.y
    val r = 21.0
    val cy = ty - 46
    val body =
        "M " + num(cx) + " " + num(ty) + " C " + num(cx - 6) + " " + num(ty - 12) + ", " + num(cx - r) + " " + num(cy + r * 0.6) + ", " +
            num(cx - r) + " " + num(cy) + " A " + num(r) + " " + num(r) + " 0 1 1 " + num(cx + r) + " " + num(cy) + " C " + num(cx + r) +
            " " + num(cy + r * 0.6) + ", " + num(cx + 6) + " " + num(ty - 12) + ", " + num(cx) + " " + num(ty) + " Z"
    val shade =
        "M " + num(cx) + " " + num(ty) + " C " + num(cx + 6) + " " + num(ty - 12) + ", " + num(cx + r) + " " + num(cy + r * 0.6) + ", " +
            num(cx + r) + " " + num(cy) + " A " + num(r) + " " + num(r) + " 0 0 0 " + num(cx) + " " + num(cy - r) + " L " + num(cx) + " " +
            num(ty) + " Z"
    objs +=
        IsoProp(
            5.4,
            listOf(
                sh(ell(base, 18.0, 7.0), rgba(24, 34, 64, .22)),
                sh(body, hex(0x5C76FF)),
                sh(shade, hex(0x3346D9)),
                sh(ell(pt(cx - 9, cy - 9), 6.0, 4.0), WHITE, 0.45),
                sh(ell(pt(cx, cy), 8.0, 8.0), WHITE),
            ),
        )
    objs.sortedBy { it.depth }.forEach { scene += it.shapes }
    scene += cube(96.0, 246.0, 4.4, ROCK) + cube(292.0, 252.0, 3.6, ROCK)
    return SceneSpec(
        height = 280f,
        sky = SKY_CITY,
        shapes = scene,
        blob = Blob(-70f, 120f, 240f, 160f),
        tiles =
            listOf(
                FloatingTile(44f, 150f, -9f, R.drawable.ic_lucide_activity) { it.tileGreen },
                FloatingTile(300f, 116f, 8f, R.drawable.ic_lucide_bell) { it.tileViolet },
            ),
    )
}

private fun battery(): SceneSpec {
    val p = Iso(195.0, 116.0, 17.0)
    val scene = mutableListOf<IsoShape>()
    scene += puff(66.0, 108.0, 1.1, DAY_PUFF) + puff(340.0, 238.0, 0.9, DAY_PUFF)
    scene += island(p, 5, 1.2, 42.0, 0)
    scene +=
        building(p, 0.3, 0.3, 0.8, 0.8, 1.6, LAV) + building(p, 3.6, 0.3, 0.8, 0.7, 1.2, WHT) + building(p, 0.3, 3.4, 0.7, 0.8, 1.0, WHT)
    // 배터리: 몸통 → 앞 두 면의 초록 칸 → 꼭지
    val x0 = 1.7
    val y0 = 1.7
    val s = 1.6
    val h = 3.4
    val xf = x0 + s
    val yf = y0 + s
    scene += sh(ell(p(x0 + s / 2, y0 + s / 2, 0), 44.0, 17.0), rgba(24, 34, 64, .16))
    scene += box(p, x0, y0, s, s, h, tri(0xFFFFFF, 0xE9EDFB, 0xC9D1EF))
    for (k in 0 until 3) {
        val z0 = 0.3 + k * 1.02
        val z1 = z0 + 0.82
        scene += sh(poly(listOf(p(x0 + 0.2, yf, z1), p(xf - 0.2, yf, z1), p(xf - 0.2, yf, z0), p(x0 + 0.2, yf, z0))), hex(0x4CC38A))
        scene += sh(poly(listOf(p(xf, y0 + 0.2, z1), p(xf, yf - 0.2, z1), p(xf, yf - 0.2, z0), p(xf, y0 + 0.2, z0))), hex(0x2F9E5B))
    }
    scene += box(p, x0 + 0.5, y0 + 0.5, 0.6, 0.6, 0.35, tri(0xE3E7F5, 0xC8CFEA, 0xAEB7DC), h)
    scene += tree(p, 4.3, 3.6, 1.05, GRN) + tree(p, 1.0, 4.4, 0.9, GRN) + tree(p, 4.4, 4.5, 0.8, GRN)
    scene += cube(98.0, 248.0, 4.4, ROCK) + cube(290.0, 254.0, 3.6, ROCK)
    return SceneSpec(
        height = 280f,
        sky = SKY_CITY,
        shapes = scene,
        blob = Blob(VIEW_WIDTH + 80f - 240f, 110f, 240f, 170f),
        tiles =
            listOf(
                FloatingTile(46f, 140f, -8f, R.drawable.ic_lucide_smartphone) { it.tileBlue },
                FloatingTile(298f, 120f, 9f, R.drawable.ic_lucide_zap) { it.tileAmber },
            ),
    )
}

// ---- 그리기 ----

/** 도시 섬 장면(권한·배터리)과 같은 하늘을 [Brush]로 준다. 그리는 높이 전체에 비율대로 칠한다(첫 측정 결과 화면). */
fun firstRunCitySky(): Brush = Brush.verticalGradient(*SKY_CITY.toTypedArray())

/** 화면 바탕에 [scene]의 하늘을 깐다. 하늘은 화면 폭 기준 844px 높이까지 이어지고 그 아래는 흰색이다. */
fun Modifier.firstRunSky(scene: FirstRunScene): Modifier =
    drawBehind {
        val stops = scene.sky()
        val k = size.width / VIEW_WIDTH
        drawRect(Brush.verticalGradient(*stops.toTypedArray(), startY = 0f, endY = SKY_HEIGHT * k))
    }

private val skies = mutableMapOf<FirstRunScene, List<Pair<Float, Color>>>()

private fun FirstRunScene.sky(): List<Pair<Float, Color>> = skies.getOrPut(this) { spec().sky }

private fun DrawScope.drawGlow(glow: Glow) {
    val center = Offset(glow.left + glow.size / 2, glow.top + glow.size / 2)
    val brush = Brush.radialGradient(*glow.stops.toTypedArray(), center = center, radius = glow.size * CIRCLE_FARTHEST_CORNER)
    drawCircle(brush, radius = glow.size / 2, center = center)
}

// CSS filter: blur(48px)를 흰 타원에서 바깥으로 옅어지는 방사형 그라데이션으로 옮긴다.
private fun DrawScope.drawBlob(blob: Blob) {
    val rx = blob.width / 2
    val center = Offset(blob.left + rx, blob.top + blob.height / 2)
    withTransform({ scale(1f, blob.height / blob.width, pivot = center) }) {
        val reach = rx + BLOB_BLUR * 2
        val brush =
            Brush.radialGradient(
                0f to Color.White.copy(alpha = BLOB_ALPHA),
                (rx - BLOB_BLUR) / reach to Color.White.copy(alpha = BLOB_ALPHA),
                1f to Color.White.copy(alpha = 0f),
                center = center,
                radius = reach,
            )
        drawCircle(brush, radius = reach, center = center)
    }
}

/**
 * 첫 실행 화면 머리 그림. 폭에 맞춰 원본 비율대로 늘린다. 장식이라 접근성 문구는 두지 않는다.
 * [signText]는 닉네임 화면 팻말에 적을 글자다.
 */
@Composable
fun FirstRunSceneArt(
    scene: FirstRunScene,
    modifier: Modifier = Modifier,
    signText: String? = null,
) {
    val spec = remember(scene) { scene.spec() }
    val parsed = remember(scene) { spec.shapes.parse() }
    val measurer = rememberTextMeasurer()
    val signStyle = LearnRunTheme.typography.headline.copy(color = LearnRunTheme.colors.primaryText)
    BoxWithConstraints(modifier.fillMaxWidth().aspectRatio(VIEW_WIDTH / spec.height)) {
        val unit = maxWidth / VIEW_WIDTH
        Canvas(Modifier.fillMaxSize()) {
            val k = size.width / VIEW_WIDTH
            withTransform({ scale(k, k, pivot = Offset.Zero) }) {
                spec.blob?.let { drawBlob(it) }
                spec.sun?.takeUnless { spec.sunOnTop }?.let { drawGlow(it) }
                drawIso(parsed)
                spec.sun?.takeIf { spec.sunOnTop }?.let { drawGlow(it) }
            }
            val sign = spec.sign
            if (sign != null && !signText.isNullOrBlank()) {
                val style = signStyle.copy(fontSize = (SIGN_FONT * k).toSp(), lineHeight = (SIGN_FONT * k).toSp())
                val layout = measurer.measure(signText, style, maxLines = 1)
                val skew = Matrix().apply { this[0, 1] = tan(Math.toRadians(SIGN_SKEW_DEGREES)).toFloat() }
                withTransform({
                    translate(sign.x.toFloat() * k, sign.y.toFloat() * k)
                    transform(skew)
                }) {
                    drawText(layout, topLeft = Offset(-layout.size.width / 2f, -layout.size.height / 2f))
                }
            }
        }
        spec.node?.let { node ->
            val box = unit * NODE_BOX
            Box(
                Modifier.offset(unit * node.x.toFloat() - box / 2, unit * node.y.toFloat() - box / 2).size(box),
                contentAlignment = Alignment.Center,
            ) {
                StageNode(stage = 1, state = StageNodeState.CURRENT, scale = NODE_SCALE * unit.value)
            }
        }
        spec.zoneLabels.forEach { ZoneNameTag(it, unit) }
        spec.startTag?.let { StartTag(Modifier.offset(unit * it.x.toFloat(), unit * it.y.toFloat())) }
        spec.lock?.let { LockBadge(Modifier.offset(unit * it.x.toFloat(), unit * it.y.toFloat()), unit * LOCK_SIZE, unit * LOCK_ICON) }
        val colors = LearnRunTheme.colors
        spec.tiles.forEach { tile ->
            LearnRunIconTile(
                icon = tile.icon,
                colors = tile.colors(colors),
                modifier = Modifier.offset(unit * tile.left, unit * tile.top).rotate(tile.rotation),
                size = unit * TILE_SIZE,
            )
        }
    }
}

/** 하늘길 섬 이름표("강변 · 4~6단계"). 우주 쪽 어두운 하늘(설원부터)에서는 반투명 흰 면에 흰 글자다. */
@Composable
private fun ZoneNameTag(
    label: ZoneLabel,
    unit: Dp,
) {
    val colors = LearnRunTheme.colors
    val dark = label.zone >= DARK_LABEL_ZONE
    val name = LearnRunTheme.zones.all[label.zone].name
    val first = label.zone * LearnRunZones.STAGES_PER_ZONE + 1
    Text(
        text = stringResource(R.string.first_run_zone_label, name, first, first + LearnRunZones.STAGES_PER_ZONE - 1),
        style = LearnRunTheme.typography.micro,
        color = if (dark) colors.onAccent else colors.textStrong,
        maxLines = 1,
        modifier =
            Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity))
                    val left = (unit * label.x).roundToPx() - if (label.alignEnd) placeable.width else 0
                    layout(0, 0) { placeable.place(left, (unit * label.y).roundToPx()) }
                }.clip(LearnRunTheme.shapes.pill)
                .background(if (dark) DARK_LABEL else colors.glass)
                .padding(horizontal = LearnRunTheme.spacing.sm, vertical = LearnRunTheme.spacing.xxs / 2),
    )
}

/** 1단계 노드 옆 "여기서 출발해요" 말풍선. 아래 왼쪽 모서리만 덜 둥글다. */
@Composable
private fun StartTag(modifier: Modifier) {
    val colors = LearnRunTheme.colors
    val shape = START_TAG_SHAPE
    Text(
        text = stringResource(R.string.first_run_start_here),
        style = LearnRunTheme.typography.labelSmall,
        color = colors.onAccent,
        maxLines = 1,
        modifier =
            modifier
                .keycap(shape, Color.Black, LearnRunTheme.elevation.tag.copy(shadowColor = Color.Transparent))
                .clip(shape)
                .background(colors.inverseSurface)
                .padding(horizontal = LearnRunTheme.spacing.md, vertical = LearnRunTheme.spacing.xxs),
    )
}

@Composable
private fun LockBadge(
    modifier: Modifier,
    size: Dp,
    iconSize: Dp,
) {
    val shape = LearnRunTheme.shapes.circle
    Box(
        modifier =
            modifier
                .size(size)
                .keycap(shape, LearnRunTheme.colors.keyLip, LearnRunTheme.elevation.option)
                .clip(shape)
                .background(LearnRunTheme.colors.surface),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_lucide_shield_check),
            contentDescription = null,
            tint = LearnRunTheme.colors.primaryText,
            modifier = Modifier.size(iconSize),
        )
    }
}

// 미니 섬은 60px 칸 가운데에 그린다.
private const val MINI_VIEW = 60f
private const val MINI_CENTER_Y = 28.0
private const val MINI_UNIT = 8.5

/**
 * 지형 [zone]의 작은 떠 있는 섬 타일. 지형 하늘색을 깔고 섬을 높이에 맞춰 가운데 그린다.
 * [fullSky]면 하늘 맨 위색부터, 아니면 가운데색부터 지평선색까지 칠한다. 모양은 부르는 쪽 [modifier]의 clip을 따른다.
 */
@Composable
fun MiniIslandTile(
    zone: Int,
    modifier: Modifier = Modifier,
    fullSky: Boolean = false,
) {
    val index = zone.coerceIn(0, LearnRunTheme.zones.all.lastIndex)
    val palette = LearnRunTheme.zones.all[index]
    val parsed = remember(index) { miniIsle(index, MINI_VIEW / 2.0, MINI_CENTER_Y, MINI_UNIT).parse() }
    val sky = Brush.verticalGradient(listOf(if (fullSky) palette.skyTop else palette.skyMiddle, palette.skyHorizon))
    Canvas(modifier.background(sky)) {
        val k = size.height / MINI_VIEW
        val left = (size.width - MINI_VIEW * k) / 2
        withTransform({
            translate(left, 0f)
            scale(k, k, pivot = Offset.Zero)
        }) { drawIso(parsed) }
    }
}

// ---- 디오라마 그리기 도구 ----

// 디자인 캔버스 첫 실행 화면의 디오라마 그리기 도구(renderVals)를 그대로 옮겼다.
// 아이소메트릭 좌표(x, y, 높이 z)를 화면 좌표로 바꾸고, 도형을 SVG path 문자열로 만든 뒤 한 번만 Path로 읽는다.
// 색과 좌표는 그림 데이터라 이 파일 안 상수로 둔다.

private data class IsoPoint(
    val x: Double,
    val y: Double,
)

/** JS `pj(ox, oy, a)`. 단위 길이 [a]로 (x, y, z)를 화면 좌표로 옮긴다. */
private class Iso(
    private val ox: Double,
    private val oy: Double,
    val a: Double,
) {
    operator fun invoke(
        x: Number,
        y: Number,
        z: Number = 0,
    ): IsoPoint {
        val xx = x.toDouble()
        val yy = y.toDouble()
        return IsoPoint(ox + (xx - yy) * a, oy + (xx + yy) * a * 0.5 - z.toDouble() * a * 0.9)
    }
}

/** SVG path 하나. [alpha]는 fill-opacity·stroke-opacity, [dash]는 stroke-dasharray다. */
private class IsoShape(
    val d: String,
    val fill: Color?,
    val alpha: Float = 1f,
    val stroke: Color? = null,
    val strokeWidth: Float = 0f,
    val dash: FloatArray? = null,
)

private class ParsedIsoShape(
    val path: Path,
    val shape: IsoShape,
)

private fun List<IsoShape>.parse(): List<ParsedIsoShape> {
    val parser = PathParser()
    return map { ParsedIsoShape(parser.parsePathString(it.d).toPath(), it) }
}

private fun DrawScope.drawIso(shapes: List<ParsedIsoShape>) {
    shapes.forEach { parsed ->
        val shape = parsed.shape
        shape.fill?.let { drawPath(parsed.path, it, alpha = shape.alpha) }
        shape.stroke?.let {
            val effect = shape.dash?.let { dash -> PathEffect.dashPathEffect(dash) }
            drawPath(
                parsed.path,
                it,
                alpha = shape.alpha,
                style = Stroke(shape.strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = effect),
            )
        }
    }
}

// ---- 문자열 도구 ----

/** JS `r1`: 소수 한 자리로 반올림한다. */
private fun r1(n: Double): Double = Math.round(n * 10) / 10.0

private fun num(n: Double): String {
    val r = r1(n)
    return if (r == floor(r)) r.toLong().toString() else r.toString()
}

private fun pts(ps: List<IsoPoint>) = ps.map { num(it.x) + " " + num(it.y) }

private fun poly(ps: List<IsoPoint>) = "M " + pts(ps).joinToString(" L ") + " Z"

private fun pl(ps: List<IsoPoint>) = "M " + pts(ps).joinToString(" L ")

private fun ell(
    c: IsoPoint,
    rx: Double,
    ry: Double,
): String {
    val a = num(rx) + " " + num(ry) + " 0 1 0 "
    return "M " + num(c.x - rx) + " " + num(c.y) + " A " + a + num(c.x + rx) + " " + num(c.y) + " A " + a + num(c.x - rx) + " " +
        num(c.y) + " Z"
}

private fun lerp(
    p: IsoPoint,
    q: IsoPoint,
    t: Double,
) = IsoPoint(p.x + (q.x - p.x) * t, p.y + (q.y - p.y) * t)

private fun pt(
    x: Number,
    y: Number,
) = IsoPoint(x.toDouble(), y.toDouble())

private fun hex(rgb: Int): Color = Color(0xFF000000L or rgb.toLong())

private fun rgba(
    r: Int,
    g: Int,
    b: Int,
    a: Double,
): Color = Color(r, g, b, (a * 255).roundToInt())

private fun sh(
    d: String,
    fill: Color?,
    alpha: Double = 1.0,
) = IsoShape(d, fill, alpha.toFloat())

private fun line(
    d: String,
    stroke: Color,
    width: Double,
    dash: FloatArray? = null,
    alpha: Double = 1.0,
) = IsoShape(d, null, alpha.toFloat(), stroke, width.toFloat(), dash)

/** 세 겹 색(윗면·앞왼쪽 면·앞오른쪽 면 순서). */
private typealias Tri = List<Color>

private fun tri(
    a: Int,
    b: Int,
    c: Int,
): Tri = listOf(hex(a), hex(b), hex(c))

private val WHITE = hex(0xFFFFFF)
private val WIN = listOf(rgba(255, 255, 255, .8), rgba(255, 255, 255, .5))
private val LIT = listOf(hex(0xFFE3A3), hex(0xF3C06A))
private val LAV = tri(0xE9ECFF, 0xC7CEF5, 0xA8B1E4)
private val WHT = tri(0xFFFFFF, 0xE3E7F0, 0xC9CFDC)
private val BLU = tri(0xDDEBFF, 0xB5CDF2, 0x94B0DE)
private val GRN = tri(0x86C973, 0x6AAE5C, 0xB3E39E)
private val ROCK = tri(0xB9AA9C, 0xA08F81, 0x85766A)

// ---- 섬 ----

/** 지형별 섬 색: 윗면 두 톤, 옆면(왼쪽 밝게·오른쪽 어둡게) 띠 세 겹, 밑동 바위, 넝쿨. */
private class IslePalette(
    val top: Color,
    val alt: Color,
    val lip: List<Color>,
    val soil: List<Color>,
    val rock: List<Color>,
    val under: List<Color>,
    val vine: Color?,
)

private fun isle(
    top: Int,
    alt: Int,
    lip: Pair<Int, Int>,
    soil: Pair<Int, Int>,
    rock: Pair<Int, Int>,
    under: Pair<Int, Int>,
    vine: Int? = null,
) = IslePalette(
    hex(top),
    hex(alt),
    listOf(hex(lip.first), hex(lip.second)),
    listOf(hex(soil.first), hex(soil.second)),
    listOf(hex(rock.first), hex(rock.second)),
    listOf(hex(under.first), hex(under.second)),
    vine?.let(::hex),
)

private val PAL =
    listOf(
        isle(0xCFE6C1, 0xD8EBCC, 0x93C27F to 0x7BAE69, 0xDDB892 to 0xC29A72, 0xAE9E91 to 0x918276, 0x9A8A7D to 0x7A6B60, 0x7BAE69),
        isle(0xBFE3AE, 0xC9E8BA, 0x8CC377 to 0x76AE62, 0xD9B48F to 0xBE966F, 0xA8988C to 0x8C7D72, 0x968578 to 0x77685E, 0x6FA95C),
        isle(0xA9D899, 0xB4DDA5, 0x74B262 to 0x5F9D4F, 0xC9A07A to 0xAD845F, 0x97887D to 0x7B6D63, 0x87786D to 0x695C53, 0x4F8F43),
        isle(0x8CCBEE, 0x98D2F1, 0x62B1E2 to 0x4A9AD0, 0xEED7A8 to 0xD6BC8A, 0xB3A18D to 0x968572, 0x9F8E7B to 0x807062),
        isle(0xF6E3B9, 0xF9EAC8, 0xEACB91 to 0xD7B57A, 0xE4BA84 to 0xCA9E69, 0xCB9165 to 0xAD7850, 0xB98057 to 0x966545),
        isle(0xF1D4BA, 0xF4DCC6, 0xE3AA86 to 0xCF9171, 0xD98860 to 0xBE6F4B, 0xB66141 to 0x974D33, 0xA3563A to 0x80432D),
        isle(0xF1F6FC, 0xF8FAFE, 0xDCE8F5 to 0xC8D9EC, 0xC4D6EB to 0xAAC0DB, 0x9BA9BF to 0x808EA6, 0x8C9AB1 to 0x6F7D95),
        isle(0xE4ECF7, 0xECF2FA, 0xCCDAEE to 0xB6C9E4, 0xB5C8E2 to 0x9AB0D0, 0x8E9CB6 to 0x74829C, 0x7F8DA7 to 0x64728C),
        isle(0xFFFFFF, 0xF3F8FF, 0xE8F1FC to 0xD5E4F7, 0xEDF4FD to 0xDAE7F8, 0xD2E1F5 to 0xBDD1EE, 0xE3EDFA to 0xC9DAF2),
        isle(0x3A3F8F, 0x42489C, 0x8A63FF to 0x7048F0, 0x2D3176 to 0x242862, 0x1E2155 to 0x171944, 0x171A47 to 0x101233),
    )

private val CRACK = rgba(0, 0, 0, .12)
private val EDGE_LIGHT = rgba(255, 255, 255, .75)

/** 떠 있는 섬: 밑동 바위 → 옆면 지층 → 윗면 바둑판 → 앞쪽 모서리 하이라이트. */
private fun island(
    p: Iso,
    w: Int,
    t: Double,
    depth: Double,
    zone: Int,
    noVine: Boolean = false,
): List<IsoShape> {
    val c = PAL[zone]
    val out = mutableListOf<IsoShape>()
    if (depth > 0) {
        val left = p(0, w, -t)
        val front = p(w, w, -t)
        val right = p(w, 0, -t)
        val tip = IsoPoint(front.x, front.y + depth)

        fun jag(
            from: IsoPoint,
            to: IsoPoint,
            dir: Int,
        ): List<IsoPoint> =
            (1 until 6).map { i ->
                val k = i / 6.0
                val b = lerp(from, to, k)
                val bow = sin(PI * k) * depth * 0.3
                val j = (if (i % 2 == 1) 1 else -1) * depth * 0.07
                IsoPoint(b.x + dir * bow * 0.55, b.y + bow * 0.5 + j)
            }
        out += sh(poly(listOf(left, front, tip) + jag(left, tip, -1).reversed()), c.under[0])
        out += sh(poly(listOf(front, right) + jag(right, tip, 1) + tip), c.under[1])
        out +=
            line(
                pl(listOf(lerp(front, tip, 0.25), IsoPoint(tip.x - depth * 0.12, tip.y - depth * 0.35), lerp(front, tip, 0.8))),
                CRACK,
                1.5,
            )
    }
    val bands = listOf(0.0, min(0.22, t * 0.3), t * 0.58, t)

    fun face(
        edge: (Double, Double) -> IsoPoint,
        cols: List<Color>,
        ph: Double,
    ) {
        fun bd(
            k: Int,
            u: Double,
        ): Double =
            if (k == 0 || k == bands.lastIndex) {
                -bands[k]
            } else {
                -(bands[k] + sin(u * 9 + ph + k * 2) * min(0.07, t * 0.08))
            }
        for (k in 0 until 3) {
            val top = (0..10).map { edge(it / 10.0, bd(k, it / 10.0)) }
            val bot = (0..10).map { edge(it / 10.0, bd(k + 1, it / 10.0)) }
            out += sh(poly(top + bot.reversed()), cols[k])
        }
    }
    face({ u, zz -> p(u * w, w, zz) }, listOf(c.lip[0], c.soil[0], c.rock[0]), 0.0)
    face({ u, zz -> p(w, w - u * w, zz) }, listOf(c.lip[1], c.soil[1], c.rock[1]), 1.3)
    if (c.vine != null && !noVine) {
        listOf(0.18, 0.42, 0.7).forEachIndexed { i, u ->
            val b = p(u * w, w, -t)
            out += line("M " + num(b.x) + " " + num(b.y - 2) + " q 3 " + (6 + i * 3) + " -1 " + (12 + i * 5), c.vine, 2.0)
        }
    }
    for (i in 0 until w) {
        for (j in 0 until w) {
            out += sh(poly(listOf(p(i, j, 0), p(i + 1, j, 0), p(i + 1, j + 1, 0), p(i, j + 1, 0))), if ((i + j) % 2 == 1) c.alt else c.top)
        }
    }
    out += line(pl(listOf(p(0, w, 0), p(w, w, 0), p(w, 0, 0))), EDGE_LIGHT, 1.6)
    return out
}

// ---- 소품 ----

/** 상자(건물·받침대): 앞왼쪽 면, 앞오른쪽 면, 윗면. */
private fun box(
    p: Iso,
    x: Double,
    y: Double,
    w: Double,
    d: Double,
    h: Double,
    col: Tri,
    z0: Double = 0.0,
): List<IsoShape> =
    listOf(
        sh(poly(listOf(p(x, y + d, z0 + h), p(x + w, y + d, z0 + h), p(x + w, y + d, z0), p(x, y + d, z0))), col[1]),
        sh(poly(listOf(p(x + w, y, z0 + h), p(x + w, y + d, z0 + h), p(x + w, y + d, z0), p(x + w, y, z0))), col[2]),
        sh(poly(listOf(p(x, y, z0 + h), p(x + w, y, z0 + h), p(x + w, y + d, z0 + h), p(x, y + d, z0 + h))), col[0]),
    )

private fun windows(
    p: Iso,
    x: Double,
    y: Double,
    w: Double,
    d: Double,
    h: Double,
    ink: List<Color>,
): List<IsoShape> {
    val s = mutableListOf<IsoShape>()
    var zz = 0.35
    while (zz < h - 0.3) {
        s +=
            sh(
                poly(
                    listOf(
                        p(x + w * 0.2, y + d, zz + 0.2),
                        p(x + w * 0.8, y + d, zz + 0.2),
                        p(x + w * 0.8, y + d, zz),
                        p(
                            x + w * 0.2,
                            y + d,
                            zz,
                        ),
                    ),
                ),
                ink[0],
            )
        s +=
            sh(
                poly(
                    listOf(
                        p(x + w, y + d * 0.2, zz + 0.2),
                        p(x + w, y + d * 0.8, zz + 0.2),
                        p(x + w, y + d * 0.8, zz),
                        p(
                            x + w,
                            y + d * 0.2,
                            zz,
                        ),
                    ),
                ),
                ink[1],
            )
        zz += 0.5
    }
    return s
}

private fun building(
    p: Iso,
    x: Double,
    y: Double,
    w: Double,
    d: Double,
    h: Double,
    col: Tri,
    ink: List<Color> = WIN,
) = box(p, x, y, w, d, h, col) + windows(p, x, y, w, d, h, ink)

private val TREE_SHADOW = rgba(30, 50, 30, .18)

/** 둥근 나무: 그림자 → 줄기 → 수관(밝은 면·그늘·하이라이트). */
private fun tree(
    p: Iso,
    x: Double,
    y: Double,
    s: Double,
    col: Tri,
): List<IsoShape> {
    val a = p.a
    val b = p(x, y, 0)
    val t = p(x, y, 0.5 * s)
    return listOf(
        sh(ell(b, a * 0.34 * s, a * 0.16 * s), TREE_SHADOW),
        sh(poly(listOf(pt(b.x - a * 0.06, b.y), pt(b.x + a * 0.06, b.y), pt(t.x + a * 0.06, t.y), pt(t.x - a * 0.06, t.y))), hex(0x8A6A4E)),
        sh(ell(pt(t.x, t.y - a * 0.22 * s), a * 0.36 * s, a * 0.34 * s), col[0]),
        sh(ell(pt(t.x + a * 0.11 * s, t.y - a * 0.14 * s), a * 0.22 * s, a * 0.2 * s), col[1]),
        sh(ell(pt(t.x - a * 0.11 * s, t.y - a * 0.36 * s), a * 0.12 * s, a * 0.11 * s), col[2]),
    )
}

/** 뾰족한 나무(숲·설원). */
private fun pine(
    p: Iso,
    x: Double,
    y: Double,
    s: Double,
    col: List<Color>,
): List<IsoShape> {
    val a = p.a
    val b = p(x, y, 0)
    val h = a * 1.05 * s
    val w = a * 0.34 * s
    val cx = b.x

    fun tier(
        ay: Double,
        by: Double,
        hw: Double,
    ) = listOf(
        sh(poly(listOf(pt(cx, b.y - ay), pt(cx - hw, b.y - by), pt(cx, b.y - by + hw * 0.3))), col[0]),
        sh(poly(listOf(pt(cx, b.y - ay), pt(cx + hw, b.y - by), pt(cx, b.y - by + hw * 0.3))), col[1]),
    )
    return listOf(
        sh(ell(b, a * 0.28 * s, a * 0.13 * s), TREE_SHADOW),
        sh(
            poly(
                listOf(pt(cx - a * 0.05, b.y), pt(cx + a * 0.05, b.y), pt(cx + a * 0.05, b.y - h * 0.2), pt(cx - a * 0.05, b.y - h * 0.2)),
            ),
            hex(0x7A5B42),
        ),
    ) + tier(h * 0.72, h * 0.14, w) + tier(h, h * 0.46, w * 0.74)
}

/** 사각뿔 산(설산), 눈 덮인 꼭대기. */
private fun peak(
    p: Iso,
    x0: Double,
    y0: Double,
    x1: Double,
    y1: Double,
    h: Double,
    col: List<Color>,
): List<IsoShape> {
    val ap = p((x0 + x1) / 2, (y0 + y1) / 2, h)
    val lc = p(x0, y1, 0)
    val fc = p(x1, y1, 0)
    val rc = p(x1, y0, 0)

    fun cap(
        from: IsoPoint,
        to: IsoPoint,
    ) = lerp(ap, from, 0.34) to lerp(ap, to, 0.34)
    val (l0, l1) = cap(lc, fc)
    val (q0, q1) = cap(fc, rc)
    val lm = lerp(l0, l1, 0.5)
    val rm = lerp(q0, q1, 0.5)
    return listOf(
        sh(poly(listOf(ap, lc, fc)), col[0]),
        sh(poly(listOf(ap, fc, rc)), col[1]),
        sh(poly(listOf(ap, l0, lerp(l0, l1, 0.35), pt(lm.x, lm.y - 4), l1)), WHITE),
        sh(poly(listOf(ap, q0, pt(rm.x, rm.y - 3), q1)), hex(0xE3ECF8)),
    )
}

/** 뭉게구름. */
private fun puff(
    cx: Double,
    cy: Double,
    s: Double,
    col: List<Color>,
): List<IsoShape> =
    listOf(
        sh(ell(pt(cx - 9 * s, cy), 9 * s, 7 * s), col[1]),
        sh(ell(pt(cx + 9 * s, cy), 10 * s, 7 * s), col[1]),
        sh(ell(pt(cx, cy - 6 * s), 12 * s, 10 * s), col[0]),
        sh(ell(pt(cx - 10 * s, cy - 1 * s), 8 * s, 6 * s), col[0]),
    )

private fun puffColors(
    light: Int,
    shade: Int,
) = listOf(hex(light), hex(shade))

/** 작은 섬 위 지형 표식. */
private fun landmark(
    p: Iso,
    zone: Int,
    w: Int,
): List<IsoShape> {
    val a = p.a
    val m = w / 2.0
    val s = mutableListOf<IsoShape>()
    when (zone) {
        0 -> {
            s += building(p, m - 0.75, m - 0.75, 0.6, 0.6, 1.5, LAV)
            s += building(p, m + 0.1, m - 0.5, 0.5, 0.5, 1.0, WHT)
            s += tree(p, m + 0.3, m + 0.6, 0.9, GRN)
        }

        1 -> {
            s += sh(poly(listOf(p(w, m - 0.55, 0), p(w, m - 0.05, 0), p(0, m + 0.75, 0), p(0, m + 0.25, 0))), hex(0x8CCBEE))
            val leaf = tri(0x7CC46A, 0x5FA954, 0xA6DD8F)
            s += tree(p, m - 0.5, m - 0.6, 1.0, leaf)
            s += tree(p, m + 0.5, m + 0.7, 0.9, leaf)
        }

        2 -> {
            val col = listOf(hex(0x3E9450), hex(0x2C7A3D))
            listOf(
                Triple(m - 0.5, m - 0.4, 1.0),
                Triple(m + 0.3, m - 0.5, 1.1),
                Triple(m - 0.1, m + 0.4, 1.2),
                Triple(m + 0.6, m + 0.5, 0.9),
            ).forEach { (x, y, k) -> s += pine(p, x, y, k, col) }
        }

        3 -> {
            s += sh(ell(p(m - 0.2, m + 0.2, 0), a * 0.55, a * 0.28), hex(0xF3E2BC))
            s += box(p, m + 0.15, m - 0.55, 0.36, 0.36, 1.3, tri(0xFFFFFF, 0xF2F4F8, 0xD9DEE8))
            s += box(p, m + 0.15, m - 0.55, 0.36, 0.36, 0.3, tri(0xFF8A6B, 0xFF6B4A, 0xD9482A), 1.3)
        }

        4 -> {
            s += sh(ell(p(m - 0.2, m - 0.2, 0), a * 0.8, a * 0.32), hex(0xEFCF95))
            s += sh(ell(p(m - 0.25, m - 0.25, 0.15), a * 0.5, a * 0.2), hex(0xF6DDA9))
            val cactus = tri(0x7CC46A, 0x5FA954, 0x4C8F45)
            s += box(p, m + 0.35, m + 0.3, 0.22, 0.22, 0.9, cactus)
            s += box(p, m + 0.12, m + 0.35, 0.22, 0.18, 0.18, cactus, 0.45)
        }

        5 -> {
            s += box(p, m - 0.8, m - 0.8, 0.9, 0.9, 1.1, tri(0xE9B08D, 0xD98860, 0xB66141))
            s += box(p, m + 0.1, m - 0.6, 0.6, 0.7, 0.6, tri(0xF1C2A0, 0xE09A72, 0xC1714E))
        }

        6 -> {
            val col = listOf(hex(0xE8F0FA), hex(0xBFD0E6))
            listOf(Triple(m - 0.4, m - 0.4, 1.0), Triple(m + 0.4, m - 0.2, 0.9), Triple(m, m + 0.5, 1.0))
                .forEach { (x, y, k) -> s += pine(p, x, y, k, col) }
        }

        7 -> {
            s += peak(p, m - 0.85, m - 0.85, m + 0.85, m + 0.85, 2.2, listOf(hex(0xA9BCDA), hex(0x8197BF)))
        }

        8 -> {
            val c = p(m, m, 0.4)
            val col = puffColors(0xFFFFFF, 0xE3ECF9)
            s += puff(c.x - a * 0.3, c.y, a / 22, col)
            s += puff(c.x + a * 0.45, c.y + a * 0.25, a / 30, col)
        }

        else -> {
            val c = p(m, m, 0.9)
            s += IsoShape(ell(pt(c.x, c.y + a * 0.05), a * 0.75, a * 0.2), null, stroke = hex(0xC9B6FF), strokeWidth = 2f)
            s += sh(ell(c, a * 0.42, a * 0.42), hex(0x9C7BFF))
            s += sh(ell(pt(c.x - a * 0.12, c.y - a * 0.14), a * 0.14, a * 0.12), hex(0xC6B3FF))
            s +=
                line(
                    "M " + num(c.x - a * 0.75) + " " + num(c.y + a * 0.05) + " A " + num(a * 0.75) + " " + num(a * 0.2) + " 0 0 0 " +
                        num(c.x + a * 0.75) + " " + num(c.y + a * 0.05),
                    hex(0xE4DAFF),
                    2.0,
                )
        }
    }
    return s
}

private fun cube(
    cx: Double,
    cy: Double,
    a: Double,
    col: Tri,
) = box(Iso(cx, cy, a), 0.0, 0.0, 1.0, 1.0, 1.0, col)

/** 미니 섬: 지형 [zone], 윗면 가운데 (cx, cy). */
private fun miniIsle(
    zone: Int,
    cx: Double,
    cy: Double,
    a: Double,
): List<IsoShape> {
    val p = Iso(cx, cy - 1.5 * a, a)
    return island(p, 3, 0.7, a * 1.3, zone, noVine = true) + landmark(p, zone, 3)
}

private val FLAG_POLE_SHADOW = rgba(30, 40, 60, .2)

/** 깃대(이번 주 회차 깃발). */
private fun flag(
    p: Iso,
    x: Double,
    y: Double,
    h: Double,
    col: List<Color>,
): List<IsoShape> {
    val b = p(x, y, 0)
    val t = p(x, y, h)
    return listOf(
        sh(ell(b, 4.0, 2.0), FLAG_POLE_SHADOW),
        line(pl(listOf(b, t)), hex(0x4B5570), 2.2),
        sh(poly(listOf(pt(t.x + 1, t.y), pt(t.x + 20, t.y + 6), pt(t.x + 1, t.y + 12))), col[0]),
        sh(poly(listOf(pt(t.x + 1, t.y + 6), pt(t.x + 20, t.y + 6), pt(t.x + 1, t.y + 12))), col[1]),
    )
}

/** 별. 항목은 (x, y, 반지름, 투명도)이고 투명도가 없으면 0.9다. */
private fun stars(list: List<DoubleArray>): List<IsoShape> =
    list.map { s -> sh(ell(pt(s[0], s[1]), s[2], s[2]), WHITE, if (s.size > 3) s[3] else 0.9) }

/** 앞마당 소품 한 묶음. [depth] 순서로 그린다. */
private class IsoProp(
    val depth: Double,
    val shapes: List<IsoShape>,
)

private class CityHero(
    val p: Iso,
    val shapes: List<IsoShape>,
)

private val ROAD = hex(0xDCE1EA)

/** 도시 섬(W=5): 뒤쪽 건물 → 차도 → 앞마당. [extra]는 앞마당 소품을 더한다. */
private fun cityHero(
    cx: Double,
    cy: Double,
    a: Double,
    depth: Double = a * 2.3,
    thickness: Double = 1.2,
    lit: Boolean = false,
    bare: Boolean = false,
    extra: (Iso) -> List<IsoProp> = { emptyList() },
): CityHero {
    val w = 5
    val p = Iso(cx, cy - w * a * 0.5, a)
    val out = mutableListOf<IsoShape>()
    out += island(p, w, thickness, depth, 0)
    out += sh(poly(listOf(p(0, 1.95, 0), p(w, 1.95, 0), p(w, 2.45, 0), p(0, 2.45, 0))), ROAD)
    out += line(pl(listOf(p(0.2, 2.2, 0), p(w - 0.2, 2.2, 0))), WHITE, 1.4, floatArrayOf(4f, 5f))
    val win = if (lit) LIT else WIN
    val objs =
        mutableListOf(
            IsoProp(1.1, building(p, 0.3, 0.3, 0.9, 0.8, 1.6, WHT, win)),
            IsoProp(2.0, building(p, 1.5, 0.2, 1.0, 0.9, 2.5, LAV, win)),
            IsoProp(3.0, building(p, 2.8, 0.3, 0.8, 0.8, 1.9, BLU, win)),
            IsoProp(4.2, building(p, 3.9, 0.4, 0.7, 0.7, 1.2, WHT, win)),
        )
    if (!bare) {
        objs += IsoProp(3.8, tree(p, 0.6, 3.2, 1.0, GRN))
        objs += IsoProp(5.0, tree(p, 0.6, 4.4, 0.9, GRN))
        objs += IsoProp(8.9, tree(p, 4.5, 4.4, 1.0, GRN))
        objs += IsoProp(7.8, tree(p, 4.4, 3.4, 0.85, GRN))
    }
    objs += extra(p)
    objs.sortedBy { it.depth }.forEach { out += it.shapes }
    return CityHero(p, out)
}
