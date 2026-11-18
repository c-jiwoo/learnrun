package com.learnrun.feature.records.distance.scene

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunDistanceScene
import com.learnrun.core.designsystem.theme.LearnRunFontFamily
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/*
 * 누적 거리 장면의 랜드마크 아이콘 18개. 시안(distance-strip2)의 SVG를 그대로 옮겼다.
 * 좌표는 SVG 숫자 그대로 쓰고, 그리기 전에 unit(1dp의 px)만큼 캔버스를 키운다.
 * 그래서 선 굵기·점선 간격도 SVG처럼 같은 배율로 커진다.
 */

/** (0,0)이 아이콘 바닥 가운데(하늘 아이콘은 가운데)인 좌표계에서 그린다. unit = 1dp의 px. */
fun DrawScope.drawLandmarkIcon(
    key: String,
    palette: LearnRunDistanceScene,
    textMeasurer: TextMeasurer,
    unit: Float,
) {
    val icon = landmarkIcons[key] ?: return
    val pen = IconPen(palette, textMeasurer, unit)
    withTransform({ scale(unit, unit, Offset.Zero) }) { icon(pen) }
}

private class IconPen(
    val p: LearnRunDistanceScene,
    val textMeasurer: TextMeasurer,
    val unit: Float,
)

private typealias IconDraw = DrawScope.(IconPen) -> Unit

private val landmarkIcons: Map<String, IconDraw> =
    mapOf(
        "EIFFEL_TOWER" to { eiffelTower(it.p) },
        "HALLASAN" to { hallasan(it.p) },
        "EVEREST" to { everest(it.p) },
        "MARIANA" to { mariana(it.p) },
        "PANAMA" to { panama(it.p) },
        "LONGEST_BRIDGE" to { longestBridge(it.p) },
        "JEJU_OLLE" to { jejuOlle(it.p) },
        "CAMINO" to { camino(it.p) },
        "SAHARA" to { sahara(it.p) },
        "USA_CROSSING" to { usaCrossing(it.p) },
        "KOREA_DULLE" to { koreaDulle(it.p) },
        "EARTH_CORE" to { earthCore(it.p) },
        "GREAT_WALL" to { greatWall(it.p) },
        "TRANS_SIBERIAN" to { transSiberian(it.p) },
        "POLE_TO_POLE" to { poleToPole(it) },
        "GEO_SATELLITE" to { geoSatellite(it.p) },
        "EARTH_LAP" to { earthLap(it.p) },
        "MOON" to { moon(it.p) },
    )

// ── SVG 도형 도우미 ──

// SVG 경로 문자열은 매 프레임 다시 파싱하지 않게 한 번만 Path로 바꿔 둔다. 그리기는 메인 스레드에서만 한다.
private val pathCache = HashMap<String, Path>()

private fun svg(d: String): Path = pathCache.getOrPut(d) { PathParser().parsePathString(d).toPath() }

private fun DrawScope.fill(
    d: String,
    color: Color,
    alpha: Float = 1f,
) = drawPath(svg(d), color, alpha)

private fun DrawScope.stroke(
    d: String,
    color: Color,
    width: Float,
    alpha: Float = 1f,
    cap: StrokeCap = StrokeCap.Butt,
    join: StrokeJoin = StrokeJoin.Miter,
    dash: FloatArray? = null,
) = drawPath(svg(d), color, alpha, Stroke(width, cap = cap, join = join, pathEffect = dash?.let { PathEffect.dashPathEffect(it) }))

private fun DrawScope.rect(
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    color: Color,
    rx: Float = 0f,
    alpha: Float = 1f,
) {
    if (rx > 0f) {
        drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(rx), alpha = alpha)
    } else {
        drawRect(color, Offset(x, y), Size(w, h), alpha)
    }
}

private fun DrawScope.strokeRect(
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    color: Color,
    width: Float,
    rx: Float = 0f,
) = drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(rx), style = Stroke(width))

private fun DrawScope.circle(
    cx: Float,
    cy: Float,
    r: Float,
    color: Color,
    alpha: Float = 1f,
) = drawCircle(color, r, Offset(cx, cy), alpha)

private fun DrawScope.strokeCircle(
    cx: Float,
    cy: Float,
    r: Float,
    color: Color,
    width: Float,
    alpha: Float = 1f,
) = drawCircle(color, r, Offset(cx, cy), alpha, Stroke(width))

private fun DrawScope.ellipse(
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    color: Color,
    alpha: Float = 1f,
) = drawOval(color, Offset(cx - rx, cy - ry), Size(rx * 2, ry * 2), alpha)

private fun DrawScope.line(
    x1: Float,
    y1: Float,
    x2: Float,
    y2: Float,
    color: Color,
    width: Float,
) = drawLine(color, Offset(x1, y1), Offset(x2, y2), width)

private fun DrawScope.polygon(
    color: Color,
    vararg xy: Float,
) {
    val path = Path()
    path.moveTo(xy[0], xy[1])
    for (i in 2 until xy.size step 2) path.lineTo(xy[i], xy[i + 1])
    path.close()
    drawPath(path, color)
}

/** SVG `transform="translate(tx,ty) scale(s)"`와 같다. */
private fun DrawScope.group(
    tx: Float = 0f,
    ty: Float = 0f,
    s: Float = 1f,
    block: DrawScope.() -> Unit,
) = withTransform({
    translate(tx, ty)
    scale(s, s, Offset.Zero)
}, block)

/** SVG `rotate(deg cx cy)`와 같다. */
private fun DrawScope.rotated(
    degrees: Float,
    cx: Float = 0f,
    cy: Float = 0f,
    block: DrawScope.() -> Unit,
) = withTransform({ rotate(degrees, Offset(cx, cy)) }, block)

/** SVG `text-anchor="middle"` 글자. 글자가 흐려지지 않게 키운 캔버스를 잠시 되돌리고 실제 px 크기로 그린다. */
private fun DrawScope.label(
    pen: IconPen,
    text: String,
    x: Float,
    baselineY: Float,
    fontSize: Float,
    color: Color,
) {
    val u = pen.unit
    val style =
        TextStyle(color = color, fontFamily = LearnRunFontFamily, fontSize = (fontSize * u).toSp(), fontWeight = FontWeight.ExtraBold)
    val layout = pen.textMeasurer.measure(text, style)
    withTransform({ scale(1f / u, 1f / u, Offset.Zero) }) {
        drawText(layout, topLeft = Offset(x * u - layout.size.width / 2f, baselineY * u - layout.firstBaseline))
    }
}

// ── 아이콘 ──

private fun DrawScope.eiffelTower(p: LearnRunDistanceScene) {
    fill("M0,-112 L-2,-96 L-4,-74 L-8,-52 L-13,-36 L-28,0 L-18,0 Q-12,-19 0,-21 Z", p.iconEiffelLight)
    fill("M0,-112 L2,-96 L4,-74 L8,-52 L13,-36 L28,0 L18,0 Q12,-19 0,-21 Z", p.iconEiffelDark)
    stroke(
        "M-9,-33 L-3,-24 M-3,-33 L-9,-24 M9,-33 L3,-24 M3,-33 L9,-24 M-6,-64 L-2,-58 M-2,-64 L-6,-58 " +
            "M6,-64 L2,-58 M2,-64 L6,-58 M-3,-86 L-1,-80 M3,-86 L1,-80",
        p.iconEiffelLine,
        1.2f,
    )
    rect(-11f, -55f, 22f, 4f, p.iconEiffelDark, rx = 1f)
    rect(-19f, -39f, 38f, 5f, p.iconEiffelDark, rx = 1.5f)
    rect(-19f, -39f, 19f, 2f, p.iconEiffelLine)
}

private fun DrawScope.hallasan(p: LearnRunDistanceScene) {
    fill("M-66,-2 Q-42,-12 -19,-40 L-9,-45 L0,-43 L0,6 Z", p.iconGreenLight)
    fill("M0,-43 L9,-45 L19,-40 Q42,-12 66,-2 L0,6 Z", p.iconGreenDark)
    stroke("M-48,-8 Q-34,-18 -24,-30", p.iconGreenHighlight, 2f, cap = StrokeCap.Round)
    fill("M-58,2 L-50,-9 L-42,3 Z", p.iconGreenLight)
    fill("M-50,-9 L-42,3 L-50,5 Z", p.iconGreenDark)
    fill("M40,3 L47,-7 L54,2 Z", p.iconGreenLight)
    fill("M47,-7 L54,2 L47,4 Z", p.iconGreenDark)
    ellipse(0f, -44f, 8f, 2.6f, p.iconLake)
}

private fun DrawScope.everest(p: LearnRunDistanceScene) {
    // 뒤쪽 작은 봉우리
    fill("M14,-4 L30,-58 L44,-2 Z", p.iconSnowLight, 0.75f)
    fill("M30,-58 L44,-2 L36,0 Z", p.iconSnowDark, 0.75f)
    fill("M26,-46 L30,-58 L34,-44 L30,-48 Z", p.iconWhite, 0.85f)
    // 주봉과 깃발
    fill("M-52,-2 L-32,-38 L-24,-32 L-6,-94 L0,-102 L0,6 Z", p.iconSnowLight)
    fill("M0,-102 L10,-82 L17,-88 L50,-2 L0,6 Z", p.iconSnowDark)
    fill("M-13,-66 L-6,-94 L0,-102 L10,-82 L7,-73 L2,-80 L-4,-70 L-8,-76 Z", p.iconWhite)
    fill("M-36,-31 L-32,-38 L-27,-34 Z", p.iconWhite)
    fill("M14,-84 L17,-88 L21,-78 Z", p.iconWhite, 0.8f)
    line(0f, -102f, 0f, -122f, p.iconInk, 1.6f)
    fill("M0,-122 L13,-117 L0,-112 Z", p.iconRed)
}

private fun DrawScope.mariana(p: LearnRunDistanceScene) {
    // 깊은 바다 수조: 위가 밝고 아래로 어두워진다(경로 bbox 기준 세로 그라데이션).
    drawPath(
        svg("M-42,0 L-42,-56 Q-42,-64 -34,-64 L34,-64 Q42,-64 42,-56 L42,0 Z"),
        Brush.verticalGradient(listOf(p.iconDeepSeaTop, p.iconDeepSeaBottom), startY = -64f, endY = 0f),
    )
    fill("M-42,-56 Q-42,-64 -34,-64 L34,-64 Q42,-64 42,-56 L42,-52 Q22,-58 0,-52 Q-22,-46 -42,-52 Z", p.iconWaterLight, 0.7f)
    fill("M-42,0 L-30,-14 L-20,-6 L-8,-18 L4,-4 L18,-12 L30,-2 L42,-10 L42,0 Z", p.iconSeabed, 0.7f)
    // 잠수정
    group(tx = 2f, ty = -32f) {
        ellipse(0f, 0f, 20f, 10f, p.iconGold)
        fill("M0,-10 A20,10 0 0 1 20,0 L0,0 Z", p.iconGoldDark, 0.5f)
        rect(-6f, -17f, 12f, 8f, p.iconGold, rx = 3f)
        rect(-1f, -24f, 2f, 8f, p.iconGoldDark)
        rect(-1f, -24f, 6f, 2f, p.iconGoldDark)
        for (cx in floatArrayOf(-8f, 2f)) {
            circle(cx, 0f, 3.2f, p.iconGlass)
            strokeCircle(cx, 0f, 3.2f, p.iconGoldDark, 1.4f)
        }
        fill("M20,0 L27,-6 L27,6 Z", p.iconGoldDark)
        fill("M-20,-3 L-28,-3 L-24,3 Z", p.iconWhite, 0.7f)
    }
    // 거품
    strokeCircle(-18f, -46f, 2.4f, p.iconWhite, 1.2f, 0.8f)
    strokeCircle(-24f, -38f, 1.6f, p.iconWhite, 1f, 0.7f)
    strokeCircle(-14f, -54f, 1.4f, p.iconWhite, 1f, 0.6f)
}

private fun DrawScope.panama(p: LearnRunDistanceScene) =
    group(s = 1.35f) {
        // 갑문 벽과 물
        rect(-46f, -30f, 12f, 30f, p.iconStoneLight)
        rect(34f, -30f, 12f, 30f, p.iconStoneDark)
        rect(-34f, -16f, 68f, 16f, p.iconWater)
        fill("M-34,-16 L34,-16 L34,-13 L-34,-13 Z", p.iconWaterLight)
        // 컨테이너선
        fill("M-30,-16 L28,-16 L22,-4 L-26,-4 Z", p.iconRed)
        fill("M-30,-16 L28,-16 L27,-13 L-29,-13 Z", p.iconRedDark)
        val containers = listOf(p.iconBlue to -26f, p.iconGold to -16f, p.iconTealLight to -6f, p.iconContainerOrange to 4f)
        for ((color, x) in containers) {
            rect(x, -26f, 9f, 10f, color)
            rect(x, -26f, 9f, 2f, p.iconWhite, alpha = 0.35f)
        }
        rect(14f, -34f, 10f, 18f, p.iconWhite)
        rect(14f, -34f, 10f, 4f, p.iconInk)
        rect(16f, -29f, 6f, 3f, p.iconShipWindow)
        rect(18f, -40f, 2f, 6f, p.iconInk)
        fill("M-34,-30 L-30,-30 L-30,-16 L-34,-16 Z M30,-30 L34,-30 L34,-16 L30,-16 Z", p.iconWoodDark)
        rect(-46f, -33f, 12f, 3f, p.iconWhite, alpha = 0.7f)
        rect(34f, -33f, 12f, 3f, p.iconWhite, alpha = 0.5f)
    }

private fun DrawScope.longestBridge(p: LearnRunDistanceScene) {
    // 오른쪽으로 갈수록 상판이 높고 얇아져 멀리 사라지는 다리처럼 보인다.
    val x0 = -58f
    val x1 = 58f
    val yT0 = -40f
    val yT1 = -50f
    val th0 = 7f
    val th1 = 2.5f

    fun deckY(x: Float) = yT0 + (yT1 - yT0) * ((x - x0) / (x1 - x0))

    fun thickness(x: Float) = th0 + (th1 - th0) * ((x - x0) / (x1 - x0))

    fill("M-60,0 L-60,-10 Q-30,-14 0,-10 Q30,-6 60,-12 L60,0 Z", p.iconWater)
    stroke("M-60,-10 Q-30,-14 0,-10 Q30,-6 60,-12", p.iconWaterLight, 2f)
    for (i in 0 until 9) {
        val f = (i / 8f).pow(0.8f)
        val x = x0 + 6f + (x1 - x0 - 10f) * f
        val top = deckY(x) + thickness(x)
        val w = 6f - 4f * f
        rect(x - w / 2f, top, w, -8f - top, p.iconStoneDark)
        rect(x - w / 2f, top, w / 2f, -8f - top, p.iconStoneLight)
    }
    polygon(p.iconPole, x0, yT0, x1, yT1, x1, yT1 + th1, x0, yT0 + th0)
    polygon(p.iconGlass, x0, yT0, x1, yT1, x1, yT1 + 1.2f, x0, yT0 + 2.4f)
    line(x0, yT0 - 3f, x1, yT1 - 1f, p.iconPoleLight, 1.2f)
    // 다리 위 차 한 대와 물결
    rect(-44f, -47f, 12f, 6f, p.iconRed, rx = 2f)
    rect(-42f, -46f, 5f, 3f, p.iconGlass)
    stroke("M-20,-14 Q-16,-16 -12,-14 M10,-9 Q14,-11 18,-9", p.iconWhite, 1.2f, 0.7f)
}

private fun DrawScope.jejuOlle(p: LearnRunDistanceScene) {
    // 돌하르방과 올레길 리본 말뚝
    val light = p.iconBasaltLight
    val mid = p.iconBasalt
    val dark = p.iconBasaltDark
    fill("M-24,4 L-18,-4 L18,-4 L24,4 L0,8 Z", mid)
    fill("M-24,4 L-18,-4 L0,-4 L0,8 Z", light)
    fill("M-14,-2 L-17,-36 Q-17,-46 -10,-48 L0,-48 L0,-2 Z", light)
    fill("M14,-2 L17,-36 Q17,-46 10,-48 L0,-48 L0,-2 Z", mid)
    circle(0f, -62f, 15f, light)
    fill("M0,-77 A15,15 0 0 1 0,-47 Z", mid)
    fill("M-12,-72 Q-12,-94 0,-95 L0,-72 Z", light)
    fill("M12,-72 Q12,-94 0,-95 L0,-72 Z", mid)
    rect(-16f, -74f, 32f, 4f, dark, rx = 2f)
    circle(-6f, -64f, 4.4f, dark)
    circle(-6f, -64f, 2.2f, light)
    circle(6f, -64f, 4.4f, dark)
    circle(6f, -64f, 2.2f, mid)
    fill("M-2.5,-62 L-3.5,-53 Q0,-51 3.5,-53 L2.5,-62 Z", dark, 0.8f)
    stroke("M-5,-50 Q0,-48 5,-50", dark, 1.4f, cap = StrokeCap.Round)
    rect(-14f, -38f, 17f, 6f, light, rx = 3f)
    strokeRect(-14f, -38f, 17f, 6f, dark, 0.8f, rx = 3f)
    rect(-3f, -27f, 17f, 6f, mid, rx = 3f)
    strokeRect(-3f, -27f, 17f, 6f, dark, 0.8f, rx = 3f)
    val pores = listOf(-9f to -40f, -5f to -18f, 7f to -34f, 10f to -12f, -11f to -70f, 9f to -58f, -6f to -84f)
    for ((x, y) in pores) circle(x, y, 1f, dark, 0.45f)
    rect(27f, -40f, 3f, 42f, p.iconWood)
    rect(30f, -40f, 2f, 42f, p.iconWoodDark)
    fill("M30,-37 Q38,-31 36,-20 L33,-21 Q34,-30 29,-34 Z", p.iconRibbonBlue)
    fill("M30,-35 Q42,-30 42,-18 L39,-18 Q38,-28 29,-32 Z", p.iconRibbon)
}

private val caminoRayAngles = floatArrayOf(-150f, -125f, -100f, -80f, -55f, -30f)

private fun DrawScope.camino(p: LearnRunDistanceScene) =
    // 다른 대상보다 작아 보여서 1.2배로 그린다(시안과 같다).
    group(s = 1.2f) {
        fill("M-12,2 L-12,-50 L0,-54 L0,6 Z", p.iconStoneLight)
        fill("M0,-54 L12,-50 L12,2 L0,6 Z", p.iconStoneDark)
        fill("M-12,-50 L0,-56 L12,-50 L0,-54 Z", p.iconStoneTop)
        rect(-10f, -46f, 20f, 25f, p.iconBlue, rx = 2f)
        // 가리비 표식과 방향 화살표
        fill("M0,-25 L-7.4,-29.3 A8.5,8.5 0 0 1 7.4,-29.3 Z", p.iconGold)
        for (deg in caminoRayAngles) {
            val r = Math.toRadians(deg.toDouble())
            line(0f, -25f, (8.5 * cos(r)).toFloat(), (-25 + 8.5 * sin(r)).toFloat(), p.iconBlueLip, 0.9f)
        }
        fill("M-5,-15 L3,-15 L3,-17.5 L7,-13 L3,-8.5 L3,-11 L-5,-11 Z", p.iconGold)
    }

private fun DrawScope.sahara(p: LearnRunDistanceScene) {
    fill("M-50,0 Q-34,-16 -14,-8 Q4,-2 18,-12 Q36,-22 52,0 Z", p.iconSandLight)
    fill("M-50,0 Q-30,-8 -14,-8 Q4,-2 18,-12 Q30,-10 52,0 Z", p.iconSand)
    circle(36f, -66f, 9f, p.iconGold, 0.9f)
    // 낙타
    stroke("M-20,-32 L-22,-10 M-14,-32 L-15,-10 M6,-32 L7,-12 M12,-32 L14,-12", p.iconCamelDark, 3.6f, cap = StrokeCap.Round)
    ellipse(-4f, -36f, 21f, 10f, p.iconCamel)
    fill("M-16,-42 Q-10,-62 -2,-44 Q4,-58 10,-42 Z", p.iconCamel)
    fill("M-4,-26 Q8,-27 16,-34 L17,-36 Q10,-30 -4,-28 Z", p.iconCamelDark, 0.6f)
    fill("M13,-40 Q22,-46 22,-58 L29,-58 Q29,-44 19,-32 Z", p.iconCamel)
    ellipse(29f, -60f, 8f, 4.6f, p.iconCamel)
    fill("M26,-63 L25,-67 L28,-64 Z", p.iconCamelDark)
    circle(31f, -61f, 1.2f, p.iconInk)
    stroke("M-25,-38 Q-30,-34 -29,-28", p.iconCamelDark, 2f, cap = StrokeCap.Round)
    fill("M-10,-46 L-4,-46 L-2,-40 L-12,-40 Z", p.iconRed, 0.85f)
}

private fun DrawScope.usaCrossing(p: LearnRunDistanceScene) {
    // 자유의 여신상
    fill("M-16,0 L-14,-30 L0,-30 L0,0 Z", p.iconStoneLight)
    fill("M0,0 L0,-30 L14,-30 L16,0 Z", p.iconStoneDark)
    rect(-17f, -33f, 34f, 4f, p.iconStoneDark, rx = 1f)
    fill("M-10,-33 L-6,-72 L0,-72 L0,-33 Z", p.iconTealLight)
    fill("M0,-33 L0,-72 L6,-72 L10,-33 Z", p.iconTealDark)
    rotated(-10f, -9f, -59f) { rect(-12f, -64f, 6f, 10f, p.iconTealDark, rx = 1f) }
    fill("M3,-70 L7,-71 L12,-98 L8,-99 Z", p.iconTealDark)
    rect(8.5f, -104f, 5f, 6f, p.iconGoldDark, rx = 1f)
    fill("M11,-117 Q16,-109 11,-104 Q6,-109 11,-117 Z", p.iconGold)
    circle(0f, -77f, 5.5f, p.iconTealLight)
    fill("M0,-82.5 A5.5,5.5 0 0 1 0,-71.5 Z", p.iconTealDark)
    stroke(
        "M-8,-80 L-6,-82 M-4,-85 L-3,-82 M0,-87 L0,-83 M4,-85 L3,-82 M8,-80 L6,-82",
        p.iconTealDark,
        1.6f,
        cap = StrokeCap.Round,
    )
}

// 남한 땅 모양(주요 해안 좌표를 단순화)
private const val KOREA_LAND =
    "M-18,-68 L-6,-78 L8,-83 L14,-69 L20,-57 L23,-41 L21,-33 L16,-27 L11,-24 L8,-22 L4,-23 L0,-20 L-4,-22 L-8,-18 " +
        "L-12,-19 L-17,-14 L-19,-18 L-17,-22 L-19,-27 L-15,-33 L-16,-41 L-22,-46 L-20,-52 L-13,-56 L-16,-61 L-14,-64 Z"

private fun DrawScope.koreaDulle(p: LearnRunDistanceScene) {
    ellipse(0f, 2f, 34f, 4.5f, p.shadow, 0.08f)
    group(tx = -4f, s = 1.15f) {
        group(tx = 1.2f, ty = 3f) { fill(KOREA_LAND, p.iconGreenDark) }
        fill(KOREA_LAND, p.iconGreenLight)
        // 테두리 안쪽을 따라 도는 둘레길 점선: (0,-48)을 중심으로 0.8배
        group(ty = -48f, s = 0.8f) {
            group(ty = 48f) {
                stroke(KOREA_LAND, p.iconRibbon, 1.9f, join = StrokeJoin.Round, dash = floatArrayOf(3.5f, 2.5f))
            }
        }
        ellipse(-14f, -4f, 5.5f, 2.4f, p.iconGreenDark)
        ellipse(-14f, -5f, 5.5f, 2.4f, p.iconGreenLight)
    }
    rect(30f, -40f, 3f, 40f, p.iconWood)
    rect(33f, -40f, 2f, 40f, p.iconWoodDark)
    fill("M33,-37 Q41,-31 39,-20 L36,-21 Q37,-30 32,-34 Z", p.iconRibbonBlue)
    fill("M33,-35 Q45,-30 45,-18 L42,-18 Q41,-28 32,-32 Z", p.iconRibbon)
}

private fun DrawScope.earthCore(p: LearnRunDistanceScene) {
    circle(0f, -38f, 36f, p.iconOcean)
    fill(
        "M-30,-56 Q-20,-70 -6,-66 Q-2,-56 -12,-50 Q-24,-46 -30,-56 Z M-28,-24 Q-14,-30 -4,-18 Q-10,-6 -22,-12 Q-32,-16 -28,-24 Z " +
            "M8,-20 Q20,-26 28,-16 Q20,-6 8,-10 Z",
        p.iconLand,
    )
    fill("M0,-2 A36,36 0 0 0 36,-38 L0,-38 Z", p.iconShade, 0.12f)
    // 오른쪽 위 4분의 1을 잘라 지각·맨틀·외핵·내핵을 보여 준다.
    clipPath(svg("M0,-38 L0,-74 A36,36 0 0 1 36,-38 Z")) {
        circle(0f, -38f, 36f, p.iconEarthCrust)
        circle(0f, -38f, 31f, p.iconEarthMantle)
        circle(0f, -38f, 19f, p.iconEarthOuterCore)
        circle(0f, -38f, 9f, p.iconEarthInnerCore)
    }
    circle(0f, -38f, 2.2f, p.iconRedDark)
}

private fun DrawScope.greatWall(p: LearnRunDistanceScene) {
    // 기울어진 성벽 한 토막과 위쪽 성가퀴
    fun segment(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        t: Float,
    ) {
        polygon(p.iconWall, x1, y1, x2, y2, x2, y2 + t, x1, y1 + t)
        polygon(p.iconWallTop, x1, y1, x2, y2, x2, y2 + 3f, x1, y1 + 3f)
        val n = floor(hypot(x2 - x1, y2 - y1) / 7f).toInt()
        for (i in 0 until n) {
            val f = (i + 0.3f) / n
            val x = x1 + (x2 - x1) * f
            val y = y1 + (y2 - y1) * f
            rect(x - 2f, y - 4f, 4f, 4f, p.iconWall)
        }
    }
    fill("M-60,2 Q-40,-22 -16,-14 Q6,-8 24,-30 Q40,-46 60,-34 L60,2 Z", p.iconWallHill)
    fill("M-60,2 Q-36,-10 -12,-6 Q12,-2 30,-18 Q46,-28 60,-20 L60,2 Z", p.iconGreenDark)
    segment(-58f, -6f, -16f, -24f, 9f)
    segment(2f, -26f, 54f, -46f, 9f)
    // 망루
    rect(-18f, -46f, 22f, 32f, p.iconWallTower)
    rect(-7f, -46f, 11f, 32f, p.iconWoodDark)
    for (x in floatArrayOf(-18f, -11f, -4f, 3f)) rect(x, -51f, 4f, 5f, p.iconWallTower)
    fill("M-12,-14 L-12,-24 Q-7,-30 -2,-24 L-2,-14 Z", p.iconWallDoor)
    rect(-14f, -40f, 5f, 5f, p.iconWallDoor)
    rect(-3f, -40f, 5f, 5f, p.iconWallWindow)
}

private fun DrawScope.transSiberian(p: LearnRunDistanceScene) {
    fun windows(
        x: Float,
        count: Int,
    ) {
        for (i in 0 until count) rect(x + i * 10f, -23f, 6f, 6f, p.iconGlass, rx = 1f)
    }
    // 침목과 선로
    for (i in 0 until 13) rect(-60f + i * 10f, 0f, 5f, 3f, p.iconWoodDark)
    rect(-64f, -2f, 128f, 2.4f, p.iconRail)
    // 뒤 객차
    rect(-60f, -28f, 50f, 22f, p.iconBlue, rx = 3f)
    rect(-60f, -28f, 50f, 4f, p.iconBlueLip, rx = 2f)
    windows(-55f, 4)
    rect(-60f, -12f, 50f, 2.4f, p.iconGold)
    rect(-10f, -17f, 6f, 4f, p.iconInk)
    // 기관차
    rect(-4f, -32f, 44f, 26f, p.iconRedDark, rx = 3f)
    fill("M40,-32 Q60,-30 60,-12 L60,-6 L40,-6 Z", p.iconRed)
    rect(-4f, -32f, 44f, 4f, p.iconTrainRoof, rx = 2f)
    windows(2f, 3)
    rect(40f, -27f, 11f, 8f, p.iconGlass, rx = 2f)
    rect(-4f, -14f, 64f, 3f, p.iconWhite)
    circle(57f, -9f, 1.8f, p.iconGold)
    for (x in floatArrayOf(-50f, -22f, 4f, 26f, 48f)) {
        circle(x, -4f, 4f, p.iconInk)
        circle(x, -4f, 1.4f, p.iconRail)
    }
    // 연기
    stroke("M-30,-40 Q-26,-46 -20,-42 Q-14,-48 -8,-42", p.iconWhite, 2.4f, 0.8f, cap = StrokeCap.Round)
}

private fun DrawScope.poleToPole(pen: IconPen) {
    val p = pen.p
    // 얼음판과 N·S 표지판
    fill("M-44,2 L-38,-8 L22,-8 L28,2 Z", p.iconGlass)
    fill("M-44,2 L28,2 L26,6 L-42,6 Z", p.iconSnowLight)
    rect(24f, -66f, 3f, 60f, p.iconWood)
    rect(27f, -66f, 2f, 60f, p.iconWoodDark)
    fill("M27,-64 L52,-64 L58,-58 L52,-52 L27,-52 Z", p.iconBlue)
    fill("M26,-46 L2,-46 L-4,-40 L2,-34 L26,-34 Z", p.iconRed)
    label(pen, "N", 43f, -54.5f, 10f, p.iconWhite)
    label(pen, "S", 12f, -36.5f, 10f, p.iconWhite)
    // 펭귄
    ellipse(-16f, -30f, 15f, 22f, p.iconPenguin)
    ellipse(-14f, -26f, 10f, 17f, p.iconWhite)
    circle(-16f, -50f, 11f, p.iconPenguin)
    ellipse(-12f, -49f, 6f, 6.5f, p.iconWhite)
    circle(-10f, -50f, 1.8f, p.iconPenguin)
    fill("M-6,-47 L2,-45 L-6,-43 Z", p.iconPenguinBeak)
    fill("M-30,-36 Q-36,-24 -30,-16 Q-27,-26 -27,-34 Z", p.iconPenguinWing)
    fill("M-22,-9 L-14,-9 L-12,-6 L-24,-6 Z M-12,-9 L-4,-9 L-2,-6 L-14,-6 Z", p.iconPenguinBeak)
}

private fun DrawScope.geoSatellite(p: LearnRunDistanceScene) {
    line(-14f, 0f, 14f, 0f, p.iconPole, 2f)
    for (x in floatArrayOf(-44f, 16f)) {
        rect(x, -6f, 28f, 12f, p.iconSolarPanel, rx = 1f)
        for (d in floatArrayOf(7f, 14f, 21f)) line(x + d, -6f, x + d, 6f, p.iconSolarPanelLine, 0.8f)
    }
    rect(-9f, -9f, 9f, 18f, p.iconGold)
    rect(0f, -9f, 9f, 18f, p.iconGoldDark)
    line(0f, -9f, 0f, -15f, p.iconPole, 1.4f)
    fill("M-7,-15 Q0,-23 7,-15 Z", p.iconWhite)
}

private val orbitDash = floatArrayOf(4f, 4f)

private fun DrawScope.earthLap(p: LearnRunDistanceScene) {
    // 궤도 뒤쪽 반은 지구 뒤로, 앞쪽 반은 지구 위로 그린다.
    rotated(-14f) {
        drawOval(
            p.iconWhite,
            Offset(-52f, -13f),
            Size(104f, 26f),
            alpha = 0.7f,
            style = Stroke(1.4f, pathEffect = PathEffect.dashPathEffect(orbitDash)),
        )
    }
    circle(0f, 0f, 32f, p.iconOcean)
    fill(
        "M-24,-16 Q-12,-30 2,-24 Q6,-12 -6,-8 Q-20,-4 -24,-16 Z M-10,6 Q2,0 10,10 Q6,24 -6,22 Q-14,16 -10,6 Z " +
            "M14,-20 Q26,-18 28,-6 Q20,0 14,-8 Z",
        p.iconLand,
    )
    fill("M0,-32 A32,32 0 0 1 0,32 A20,32 0 0 0 0,-32 Z", p.iconShade, 0.14f)
    rotated(-14f) { stroke("M-52,13 A52,13 0 0 0 52,-13", p.iconWhite, 1.4f, 0.95f, dash = orbitDash) }
    circle(44f, -18f, 4f, p.iconRed)
    strokeCircle(44f, -18f, 4f, p.iconWhite, 1.5f)
}

private fun DrawScope.moon(p: LearnRunDistanceScene) {
    circle(0f, 0f, 38f, p.iconMoon)
    fill("M0,-38 A38,38 0 0 1 0,38 A24,38 0 0 0 0,-38 Z", p.iconMoonDark, 0.7f)
    circle(-14f, -10f, 7f, p.iconMoonDark)
    circle(8f, 14f, 9f, p.iconMoonDark, 0.8f)
    circle(-6f, 20f, 4f, p.iconMoonDark)
    circle(16f, -16f, 4.5f, p.iconMoonDark, 0.8f)
    line(-4f, -37f, -4f, -58f, p.iconInk, 1.6f)
    fill("M-4,-58 L10,-53 L-4,-48 Z", p.iconRed)
}

// ── 미리보기 ──

private val previewKeys =
    listOf(
        "EIFFEL_TOWER",
        "HALLASAN",
        "EVEREST",
        "MARIANA",
        "PANAMA",
        "LONGEST_BRIDGE",
        "JEJU_OLLE",
        "CAMINO",
        "SAHARA",
        "USA_CROSSING",
        "KOREA_DULLE",
        "EARTH_CORE",
        "GREAT_WALL",
        "TRANS_SIBERIAN",
        "POLE_TO_POLE",
        "GEO_SATELLITE",
        "EARTH_LAP",
        "MOON",
    )

private val skyKeys = setOf("GEO_SATELLITE", "EARTH_LAP", "MOON")

@Composable
private fun LandmarkIconCell(key: String) {
    val scene = LearnRunTheme.distanceScene
    val textMeasurer = rememberTextMeasurer()
    val sky = key in skyKeys
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(
            Modifier
                .size(140.dp)
                .background(if (sky) scene.spaceSkyDeep else scene.islandZones.first().sky),
        ) {
            val unit = 1.dp.toPx()
            // 바닥 아이콘은 아래 가운데, 하늘 아이콘은 칸 가운데에 맞춘다.
            val anchor = if (sky) center else Offset(size.width / 2f, size.height - 10.dp.toPx())
            withTransform({ translate(anchor.x, anchor.y) }) {
                drawLandmarkIcon(key, scene, textMeasurer, unit)
            }
        }
        Text(key, style = LearnRunTheme.typography.micro, color = LearnRunTheme.colors.textPrimary)
    }
}

@Preview(name = "랜드마크 아이콘 18개", widthDp = 460, heightDp = 1000, showBackground = true)
@Composable
private fun LandmarkIconsPreview() {
    LearnRunTheme {
        Column(
            Modifier.padding(LearnRunTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
        ) {
            previewKeys.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
                    row.forEach { LandmarkIconCell(it) }
                }
            }
        }
    }
}
