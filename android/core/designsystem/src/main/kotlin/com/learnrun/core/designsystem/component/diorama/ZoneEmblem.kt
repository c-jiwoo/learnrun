package com.learnrun.core.designsystem.component.diorama

import android.graphics.BlurMaskFilter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.component.PreviewScreen
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

// 원본 Emblem.dc.html의 100×100 viewBox. 그림 좌표는 모두 이 단위다.
private const val VIEWBOX = 100f
private const val ZONE_COUNT = 10

// 지형별 땅 색과 아래 두께(lip) 색. 하늘 색은 LearnRunTheme.zones를 쓰고, 엠블럼에만 쓰는 이 두 색은 여기 둔다.
// 순서는 LearnRunZones.all(도시 → 우주)과 같다.
private val groundColors =
    longArrayOf(0xFFDDE2EA, 0xFFC9E8BA, 0xFFBFE1B1, 0xFFF3E6C4, 0xFFF1D59E, 0xFFEBC3A2, 0xFFF4F8FD, 0xFFE4ECF7, 0xFFDDEEFF, 0xFF22266A)
private val lipColors =
    longArrayOf(0xFF9AA6C4, 0xFF86B97A, 0xFF6FA36A, 0xFF4E9CC8, 0xFFC9A061, 0xFFB8774F, 0xFF9DB4D4, 0xFF6E8FC8, 0xFF4F86CF, 0xFF3A2E8C)

private const val PADDING_RATIO = 0.06f
private const val PADDING_MIN = 2f
private const val LIP_RATIO = 0.06f
private const val LIP_MIN = 3f
private const val SHADOW_OFFSET_RATIO = 0.16f
private const val SHADOW_BLUR_RATIO = 0.18f
private const val SHADOW_SPREAD_RATIO = 0.05f
private val lipShadowColor = Color(0x47182240)
private val flatShadowColor = Color(0x24182240)
private const val FLAT_SHADOW_OFFSET = 4f
private const val FLAT_SHADOW_BLUR = 12f
private const val DIM_ALPHA = 0.55f

// CSS grayscale(.85)를 채도 0.15로 옮겼다.
private const val DIM_SATURATION = 0.15f
private const val SKY_MIDDLE_STOP = 0.6f

// 원본 feGaussianBlur stdDeviation 1.5. Android 블러 반지름은 sigma = r × 0.577 + 0.5로 바뀐다.
private const val SOFT_BLUR_RADIUS = 1.7f
private const val SHADOW_SOFT = 0x33182240

/**
 * 지형 엠블럼. 원형 창 안에 지형 하늘과 땅, 지형마다 정해진 소품(건물·나무·산 등)을 그린다.
 * [zone]은 0(도시)~9(우주)이고 범위를 벗어나면 가장 가까운 지형으로 맞춘다.
 * [lip]이면 지형색 아래 두께와 진한 그림자를, [dim]이면 아직 가지 않은 지형처럼 흐리고 회색으로 그린다.
 */
@Composable
fun ZoneEmblem(
    zone: Int,
    modifier: Modifier = Modifier,
    size: Dp = 96.dp,
    lip: Boolean = true,
    dim: Boolean = false,
) {
    val index = zone.coerceIn(0, ZONE_COUNT - 1)
    val palette = LearnRunTheme.zones.all[index]
    val shapes = remember(index) { buildEmblem(index) }
    val label = stringResource(R.string.zone_emblem, palette.name)
    val sizePx = size.value
    val pad = max(PADDING_MIN, (sizePx * PADDING_RATIO).roundToInt().toFloat()).dp
    val lipHeight = max(LIP_MIN, (sizePx * LIP_RATIO).roundToInt().toFloat()).dp
    val lipColor = Color(lipColors[index])
    val ground = Color(groundColors[index])
    val groundTop = if (index == 3 || index >= 8) VIEWBOX else 72f
    val shadow =
        if (lip) {
            Shadow(
                radius = (sizePx * SHADOW_BLUR_RATIO).roundToInt().dp,
                color = lipShadowColor,
                spread = -(sizePx * SHADOW_SPREAD_RATIO).roundToInt().dp,
                offset = DpOffset(0.dp, (sizePx * SHADOW_OFFSET_RATIO).roundToInt().dp),
            )
        } else {
            Shadow(radius = FLAT_SHADOW_BLUR.dp, color = flatShadowColor, offset = DpOffset(0.dp, FLAT_SHADOW_OFFSET.dp))
        }
    val shape = LearnRunTheme.shapes.circle
    val surface = LearnRunTheme.colors.surface
    val sky =
        Brush.verticalGradient(
            0f to palette.skyTop,
            SKY_MIDDLE_STOP to palette.skyMiddle,
            1f to palette.skyHorizon,
            startY = 0f,
            endY = VIEWBOX,
        )

    Box(
        modifier =
            modifier
                .size(size)
                .graphicsLayer { alpha = if (dim) DIM_ALPHA else 1f }
                .dropShadow(shape, shadow)
                .drawBehind {
                    if (lip) drawCircle(lipColor, this.size.minDimension / 2, center + Offset(0f, lipHeight.toPx()))
                }.clip(shape)
                .background(surface)
                .padding(pad),
    ) {
        Canvas(Modifier.fillMaxSize(), contentDescription = label) {
            val unit = this.size.minDimension / VIEWBOX
            withGrayscale(dim) {
                withTransform({ scale(unit, unit, pivot = Offset.Zero) }) {
                    clipPath(Path().apply { addOval(Rect(Offset(VIEWBOX / 2, VIEWBOX / 2), VIEWBOX / 2)) }) {
                        drawRect(sky, size = Size(VIEWBOX, VIEWBOX))
                        drawRect(ground, Offset(0f, groundTop), Size(VIEWBOX, VIEWBOX - groundTop))
                        shapes.forEach { drawEmblemShape(it) }
                    }
                }
            }
        }
    }
}

private inline fun DrawScope.withGrayscale(
    enabled: Boolean,
    block: DrawScope.() -> Unit,
) {
    if (!enabled) {
        block()
        return
    }
    val paint = Paint().apply { colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(DIM_SATURATION) }) }
    drawIntoCanvas { it.saveLayer(Rect(Offset.Zero, size), paint) }
    block()
    drawIntoCanvas { it.restore() }
}

// ---- 그림 데이터 ----

/** 원본 SVG의 fill 종류. 그라데이션은 SVG 기본값처럼 도형 자기 경계 상자 기준이다. */
private sealed interface EmblemFill {
    data class Solid(
        val color: Color,
    ) : EmblemFill

    /** 위는 밝고 아래는 어두운 입체감(#vol). */
    data object Volume : EmblemFill

    /** 바다 깊이(#deep). */
    data object Deep : EmblemFill

    /** 구름 아래 그늘(#cloudSh). */
    data object CloudShade : EmblemFill

    /** 왼쪽 위가 밝은 구(#sphere). */
    data object Sphere : EmblemFill
}

/** 확대 그룹(원본 transform). 점 p를 center + factor × (p − center)로 옮긴다. */
private data class EmblemScale(
    val center: Offset,
    val factor: Float,
)

private class EmblemShape(
    val path: Path,
    val fill: EmblemFill?,
    val stroke: Color?,
    val strokeWidth: Float,
    val alpha: Float,
    val soft: Boolean,
    val scale: EmblemScale?,
)

private fun DrawScope.drawEmblemShape(shape: EmblemShape) {
    val scale = shape.scale
    if (scale == null) {
        drawShapeBody(shape)
    } else {
        withTransform({ scale(scale.factor, scale.factor, pivot = scale.center) }) { drawShapeBody(shape) }
    }
}

private fun DrawScope.drawShapeBody(shape: EmblemShape) {
    val fill = shape.fill
    if (fill != null) {
        if (shape.soft && fill is EmblemFill.Solid) {
            val paint =
                Paint().apply {
                    color = fill.color
                    alpha = shape.alpha
                    asFrameworkPaint().maskFilter = BlurMaskFilter(SOFT_BLUR_RADIUS, BlurMaskFilter.Blur.NORMAL)
                }
            drawIntoCanvas { it.drawPath(shape.path, paint) }
        } else if (fill is EmblemFill.Solid) {
            drawPath(shape.path, fill.color, alpha = shape.alpha)
        } else {
            drawPath(shape.path, fill.brush(shape.path.getBounds()), alpha = shape.alpha)
        }
    }
    val stroke = shape.stroke
    if (stroke != null) {
        drawPath(shape.path, stroke, alpha = shape.alpha, style = Stroke(shape.strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

private val white = Color.White

private fun EmblemFill.brush(bounds: Rect): Brush =
    when (this) {
        is EmblemFill.Solid -> {
            Brush.linearGradient(listOf(color, color))
        }

        EmblemFill.Volume -> {
            Brush.verticalGradient(
                0f to white.copy(alpha = 0.45f),
                0.45f to white.copy(alpha = 0f),
                1f to Color(0x3314204A),
                startY = bounds.top,
                endY = bounds.bottom,
            )
        }

        EmblemFill.Deep -> {
            Brush.verticalGradient(
                0f to white.copy(alpha = 0.5f),
                0.5f to Color(0x332F7BC2),
                1f to white.copy(alpha = 0.45f),
                startY = bounds.top,
                endY = bounds.bottom,
            )
        }

        EmblemFill.CloudShade -> {
            Brush.verticalGradient(
                0.4f to Color(0x00C3D3F0),
                1f to Color(0xBFA9C0EA),
                startY = bounds.top,
                endY = bounds.bottom,
            )
        }

        EmblemFill.Sphere -> {
            Brush.radialGradient(
                0f to white.copy(alpha = 0.55f),
                0.45f to white.copy(alpha = 0f),
                1f to Color(0x730E1638),
                center = Offset(bounds.left + bounds.width * 0.36f, bounds.top + bounds.height * 0.32f),
                radius = bounds.width * 0.75f,
            )
        }
    }

/** 원본 renderVals()의 도형 생성 로직을 그대로 옮겼다. 경로 문자열 형식(소수 한 자리 반올림)도 같다. */
private fun buildEmblem(zone: Int): List<EmblemShape> {
    val b = EmblemBuilder()
    with(b) {
        when (zone) {
            0 -> {
                p(d("M", 0, 84, "H", 100, "V", 100, "H", 0, "Z"), 0xFFAEB5C2)
                building(36.0, 84.0, 22.0, 46.0, 0xFFC9D3E6, 7.0)
                building(62.0, 84.0, 20.0, 32.0, 0xFFF2E4D3, 3.0)
                building(82.0, 84.0, 14.0, 22.0, 0xFFD6E2F0, 11.0)
            }

            1 -> {
                line(d("M", -5, 82, "C", 30, 72, 70, 92, 105, 78), 0xFFA6C796, 16f)
                line(d("M", -5, 80, "C", 30, 70, 70, 90, 105, 76), 0xFF93CCEB, 11f)
                p(d("M", 43, 70, "H", 57, "V", 92, "H", 43, "Z"), 0xFFB88B62)
                line(d("M", 43, 69, "V", 92, "M", 57, 69, "V", 92), 0xFF6E4F35, 1.8f)
                tree(24.0, 66.0, 0.5, 0xFF79BF7B)
                tree(76.0, 66.0, 0.6, 0xFF86C984)
            }

            2 -> {
                pine(30.0, 82.0, 0.72, 0xFF6FB27F)
                pine(54.0, 86.0, 0.95, 0xFF5FA572)
                pine(76.0, 80.0, 0.62, 0xFF6FB27F)
            }

            3 -> {
                val sea = d("M", 0, 58, "C", 30, 52, 70, 64, 100, 56, "V", 100, "H", 0, "Z")
                p(sea, 0xFF8CCBEE)
                p(sea, EmblemFill.Deep)
                line(d("M", 14, 84, "q", 4, -3, 8, 0, "M", 72, 88, "q", 4, -3, 8, 0), 0xFFFFFFFF, 1.6f)
                p(ell(52.0, 80.0, 18.0, 3.0), 0x38144682)
                p(d("M", 52, 42, "V", 70, "H", 68, "Z"), 0xFFFFFFFF)
                p(d("M", 50, 48, "V", 70, "H", 38, "Z"), 0xFFC9BBFF)
                line(d("M", 51, 40, "V", 72), 0xFF6B4F39, 1.4f)
                p(d("M", 34, 71, "H", 70, "L", 64, 79, "H", 40, "Z"), 0xFFFFFFFF)
                p(d("M", 36, 75, "H", 68, "L", 64, 79, "H", 40, "Z"), 0xFFC3CDE2)
            }

            4 -> {
                p(circ(76.0, 26.0, 10.0), 0xFFFFE08A, alpha = 0.9f)
                dune(-10.0, 110.0, 92.0, 30.0, 66.0, 0xFFF0D394)
                cactus(36.0, 84.0, 0.78, 0xFF7DBB8C)
            }

            5 -> {
                mesa(46.0, 56.0, 56.0, 26.0, 9.0, 0xFFE3A27C)
                mesa(82.0, 78.0, 30.0, 14.0, 5.0, 0xFFD58F68)
            }

            6 -> {
                pine(24.0, 82.0, 0.55, 0xFF5E9C82, snow = true)
                shadow(56.0, 88.0, 14.0, 3.0)
                sphere(54.0, 76.0, 13.0, 0xFFFFFFFF)
                sphere(54.0, 56.0, 9.0, 0xFFFFFFFF)
                p(d("M", 56, 56, "l", 9, 2, "l", -9, 1.6, "Z"), 0xFFFF9A4D)
                p(circ(51.0, 53.0, 1.3) + " " + circ(57.0, 53.0, 1.3), 0xFF2B3550)
                line(d("M", 46, 66, "q", 8, 4, 16, 0), 0xFFFF6B6B, 3f)
            }

            7 -> {
                mountain(50.0, 92.0, 104.0, 66.0, 0xFFA5BADF, cap = true, skew = 0.0)
                line(d("M", 50, 26, "V", 10), 0xFF4B5570, 1.6f)
                p(d("M", 51, 10, "L", 64, 14, "L", 51, 18, "Z"), 0xFFFF6B4A)
            }

            8 -> {
                cloud(26.0, 84.0, 0.55)
                cloud(78.0, 90.0, 0.5)
                line(d("M", 40, 54, "L", 46, 70, "M", 60, 54, "L", 54, 70), 0xFF7A5C44, 1f)
                p(circ(50.0, 40.0, 18.0), 0xFFFF8A65)
                p(ell(50.0, 40.0, 6.0, 18.0), 0xFFFFD180, alpha = 0.9f)
                p(circ(50.0, 40.0, 18.0), EmblemFill.Sphere)
                p(d("M", 45, 70, "h", 10, "v", 7, "h", -10, "Z"), 0xFFA5764F)
            }

            else -> {
                for (j in 0 until 14) {
                    p(
                        circ(rnd(j * 3 + 1.0) * 100, rnd(j * 3 + 2.0) * 100, 0.6 + rnd(j * 3 + 3.0)),
                        0xFFFFFFFF,
                        alpha = (0.5 + rnd(j * 3 + 4.0) * 0.5).toFloat(),
                    )
                }
                line(ell(70.0, 30.0, 15.0, 4.0), 0xFFFFD58A, 2f, alpha = 0.6f)
                sphere(70.0, 30.0, 8.0, 0xFFB48CFF)
                line(d("M", 85, 30, "A", 15, 4, 0, 0, 1, 55, 30), 0xFFFFD58A, 2f)
                scaled(44.0, 62.0, 0.62) {
                    val x = 44.0
                    val y = 62.0
                    p(d("M", x - 6, y + 10, "Q", x, y + 38, x + 6, y + 10, "Z"), 0xFFFFB547)
                    p(d("M", x - 10, y + 2, "L", x - 18, y + 16, "L", x - 9, y + 12, "Z"), 0xFFFF6B4A)
                    p(d("M", x + 10, y + 2, "L", x + 18, y + 16, "L", x + 9, y + 12, "Z"), 0xFFD9482A)
                    p(
                        d(
                            "M",
                            x,
                            y - 34,
                            "C",
                            x + 12,
                            y - 22,
                            x + 12,
                            y,
                            x + 10,
                            y + 10,
                            "H",
                            x - 10,
                            "C",
                            x - 12,
                            y,
                            x - 12,
                            y - 22,
                            x,
                            y - 34,
                            "Z",
                        ),
                        0xFFF4F6FB,
                    )
                    p(d("M", x, y - 34, "C", x + 12, y - 22, x + 12, y, x + 10, y + 10, "H", x, "Z"), 0xFFC9D0E2)
                    p(circ(x, y - 12, 5.5), 0xFF5E6B8C)
                    p(circ(x, y - 12, 4.0), 0xFF7CC4F5)
                }
            }
        }
    }
    return b.shapes
}

/** 원본 JS 도우미(P·D·ell·tone·rnd와 소품 함수)를 같은 이름과 순서로 옮긴 빌더. */
private class EmblemBuilder {
    val shapes = mutableListOf<EmblemShape>()
    private var scale: EmblemScale? = null

    private fun add(
        d: String,
        fill: EmblemFill?,
        stroke: Color? = null,
        strokeWidth: Float = 0f,
        alpha: Float = 1f,
        soft: Boolean = false,
    ) {
        val path = PathParser().parsePathString(d).toPath()
        shapes += EmblemShape(path, fill, stroke, strokeWidth, alpha, soft, scale)
    }

    fun p(
        d: String,
        color: Long,
        alpha: Float = 1f,
    ) = add(d, EmblemFill.Solid(Color(color)), alpha = alpha)

    fun p(
        d: String,
        fill: EmblemFill,
    ) = add(d, fill)

    fun line(
        d: String,
        color: Long,
        width: Float,
        alpha: Float = 1f,
    ) = add(d, null, Color(color), width, alpha)

    fun scaled(
        cx: Double,
        cy: Double,
        factor: Double,
        block: () -> Unit,
    ) {
        scale = EmblemScale(Offset(cx.toFloat(), cy.toFloat()), factor.toFloat())
        block()
        scale = null
    }

    fun shadow(
        x: Double,
        y: Double,
        rx: Double,
        ry: Double,
    ) = add(ell(x, y, rx, ry), EmblemFill.Solid(Color(SHADOW_SOFT)), soft = true)

    private fun vol(d: String) = add(d, EmblemFill.Volume)

    fun sphere(
        x: Double,
        y: Double,
        r: Double,
        c: Long,
    ) {
        p(circ(x, y, r), c)
        p(circ(x, y, r), EmblemFill.Sphere)
    }

    fun tree(
        x: Double,
        y: Double,
        s: Double,
        c: Long,
    ) {
        shadow(x + 6 * s, y, 18 * s, 5 * s)
        p(d("M", x - 3 * s, y, "v", -16 * s, "h", 6 * s, "v", 16 * s, "Z"), 0xFF8A6A4E)
        p(d("M", x, y, "v", -16 * s, "h", 3 * s, "v", 16 * s, "Z"), 0xFF6B4F39)
        val cy = y - 28 * s
        p(circ(x, cy, 16 * s), c)
        vol(circ(x, cy, 16 * s))
        p(circ(x - 5 * s, cy - 5 * s, 6 * s), tone(c, 0.35), alpha = 0.85f)
    }

    fun pine(
        x: Double,
        y: Double,
        s: Double,
        c: Long,
        snow: Boolean = false,
    ) {
        shadow(x + 5 * s, y, 16 * s, 4 * s)
        p(d("M", x - 2 * s, y, "v", -8 * s, "h", 4 * s, "v", 8 * s, "Z"), 0xFF7A5C44)
        for (t in listOf(2, 1, 0)) {
            val ty = y - 50 * s + t * 13 * s
            val hw = (10 + t * 5) * s
            p(d("M", x, ty, "L", x - hw, ty + 20 * s, "L", x, ty + 17 * s, "Z"), tone(c, 0.12))
            p(d("M", x, ty, "L", x, ty + 17 * s, "L", x + hw, ty + 20 * s, "Z"), tone(c, -0.2))
            if (snow) {
                p(d("M", x, ty, "L", x - hw * 0.5, ty + 10 * s, "L", x, ty + 8.5 * s, "Z"), 0xFFFFFFFF)
                p(d("M", x, ty, "L", x, ty + 8.5 * s, "L", x + hw * 0.5, ty + 10 * s, "Z"), 0xFFDCE5F4)
            }
        }
    }

    fun mountain(
        x: Double,
        base: Double,
        mw: Double,
        mh: Double,
        c: Long,
        cap: Boolean,
        skew: Double = 0.06,
    ) {
        val px = x + mw * skew
        val py = base - mh
        val rx = x + mw * 0.14
        p(d("M", x - mw / 2, base, "L", px, py, "L", rx, base, "Z"), tone(c, 0.2))
        p(d("M", px, py, "L", x + mw / 2, base, "L", rx, base, "Z"), tone(c, -0.12))
        if (cap) {
            val f = 0.3
            val lx = px + (x - mw / 2 - px) * f
            val ly = py + mh * f
            val mx = px + (rx - px) * f * 1.2
            val my = py + mh * f * 1.2
            val ex = px + (x + mw / 2 - px) * f
            p(d("M", px, py, "L", lx, ly, "L", (lx + mx) / 2, ly - mh * 0.06, "L", mx, my, "Z"), 0xFFFFFFFF)
            p(d("M", px, py, "L", mx, my, "L", (mx + ex) / 2, ly - mh * 0.04, "L", ex, ly, "Z"), 0xFFD6E1F2)
        }
    }

    fun dune(
        x0: Double,
        x1: Double,
        base: Double,
        dh: Double,
        cx: Double,
        c: Long,
    ) {
        p(
            d(
                "M",
                x0,
                base,
                "C",
                (x0 + cx) / 2,
                base - dh * 0.9,
                cx - 8,
                base - dh,
                cx,
                base - dh,
                "C",
                cx + 8,
                base - dh,
                (cx + x1) / 2,
                base - dh * 0.35,
                x1,
                base,
                "Z",
            ),
            tone(c, 0.12),
        )
        p(
            d(
                "M",
                cx,
                base - dh,
                "C",
                cx + 8,
                base - dh,
                (cx + x1) / 2,
                base - dh * 0.35,
                x1,
                base,
                "L",
                cx + (x1 - cx) * 0.1,
                base,
                "Q",
                cx + 4,
                base - dh * 0.5,
                cx,
                base - dh,
                "Z",
            ),
            tone(c, -0.1),
        )
    }

    fun mesa(
        x: Double,
        y: Double,
        mw: Double,
        mh: Double,
        dep: Double,
        c: Long,
    ) {
        shadow(x + 6, y + mh, mw * 0.6, 4.0)
        p(d("M", x - mw / 2, y, "L", x + mw / 2, y, "L", x + mw / 2 - 4, y + mh, "L", x - mw / 2 + 4, y + mh, "Z"), c)
        p(d("M", x + mw * 0.18, y, "L", x + mw / 2, y, "L", x + mw / 2 - 4, y + mh, "L", x + mw * 0.18, y + mh, "Z"), tone(c, -0.14))
        line(
            d("M", x - mw / 2 + 3, y + mh * 0.45, "H", x + mw / 2 - 3, "M", x - mw / 2 + 4, y + mh * 0.75, "H", x + mw / 2 - 4),
            tone(c, -0.2),
            1.2f,
            alpha = 0.6f,
        )
        p(d("M", x - mw / 2, y, "L", x - mw / 2 + 7, y - dep, "L", x + mw / 2 - 5, y - dep, "L", x + mw / 2, y, "Z"), tone(c, 0.25))
    }

    fun cactus(
        x: Double,
        y: Double,
        s: Double,
        c: Long,
    ) {
        shadow(x + 5 * s, y, 13 * s, 4 * s)
        p(
            d(
                "M",
                x - 5 * s,
                y - 14 * s,
                "H",
                x - 14 * s,
                "V",
                y - 28 * s,
                "A",
                3.5 * s,
                3.5 * s,
                0,
                0,
                1,
                x - 7 * s,
                y - 28 * s,
                "V",
                y - 20 * s,
                "H",
                x - 5 * s,
                "Z",
            ),
            tone(c, 0.08),
        )
        p(
            d(
                "M",
                x + 5 * s,
                y - 18 * s,
                "H",
                x + 13 * s,
                "V",
                y - 32 * s,
                "A",
                3.5 * s,
                3.5 * s,
                0,
                0,
                0,
                x + 6 * s,
                y - 32 * s,
                "V",
                y - 24 * s,
                "H",
                x + 5 * s,
                "Z",
            ),
            tone(c, -0.18),
        )
        p(d("M", x - 5 * s, y, "V", y - 36 * s, "A", 5 * s, 5 * s, 0, 0, 1, x + 5 * s, y - 36 * s, "V", y, "Z"), tone(c, 0.08))
        p(d("M", x, y, "V", y - 41 * s, "A", 5 * s, 5 * s, 0, 0, 1, x + 5 * s, y - 36 * s, "V", y, "Z"), tone(c, -0.18))
    }

    private fun cloudPath(
        x: Double,
        y: Double,
        s: Double,
    ) = circ(x - 18 * s, y, 12 * s) + " " + circ(x, y - 8 * s, 16 * s) + " " + circ(x + 18 * s, y - 2 * s, 12 * s) + " " +
        d("M", x - 18 * s, y, "v", 12 * s, "h", 36 * s, "v", -12 * s, "Z")

    fun cloud(
        x: Double,
        y: Double,
        s: Double,
    ) {
        p(cloudPath(x, y, s), 0xFFFFFFFF, alpha = 0.95f)
        p(cloudPath(x, y, s), EmblemFill.CloudShade)
    }

    fun building(
        x: Double,
        y: Double,
        bw: Double,
        bh: Double,
        c: Long,
        seed: Double,
    ) {
        val depth = minOf(8.0, bw * 0.3)
        val dy = depth * 0.6
        shadow(x + bw * 0.3, y, bw * 0.7, 3.0)
        p(d("M", x - bw / 2, y, "V", y - bh, "H", x + bw / 2, "V", y, "Z"), c)
        p(d("M", x + bw / 2, y, "V", y - bh, "L", x + bw / 2 + depth, y - bh - dy, "V", y - dy, "Z"), tone(c, -0.2))
        p(
            d("M", x - bw / 2, y - bh, "L", x - bw / 2 + depth, y - bh - dy, "H", x + bw / 2 + depth, "L", x + bw / 2, y - bh, "Z"),
            tone(c, 0.35),
        )
        val lit = StringBuilder()
        val dark = StringBuilder()
        val cols = floor((bw - 4) / 6).toInt()
        val rows = floor((bh - 8) / 8).toInt()
        for (r in 0 until rows) {
            for (cc in 0 until cols) {
                val square = d("M", x - bw / 2 + 3.5 + cc * 6, y - bh + 4 + r * 8, "h", 3, "v", 4, "h", -3, "Z") + " "
                if (rnd(seed + r * 7 + cc * 3) < 0.4) lit.append(square) else dark.append(square)
            }
        }
        if (dark.isNotEmpty()) p(dark.toString(), tone(c, -0.12))
        if (lit.isNotEmpty()) p(lit.toString(), 0xFFFFE9A8)
    }
}

/** JS `R`: 소수 한 자리로 반올림하고 정수면 소수점 없이 쓴다. */
private fun fmt(v: Double): String {
    val r = Math.round(v * 10) / 10.0
    return if (r == floor(r)) r.toLong().toString() else r.toString()
}

private fun d(vararg parts: Any): String = parts.joinToString(" ") { if (it is Number) fmt(it.toDouble()) else it.toString() }

private fun ell(
    cx: Double,
    cy: Double,
    rx: Double,
    ry: Double,
) = d("M", cx - rx, cy, "a", rx, ry, 0, 1, 0, 2 * rx, 0, "a", rx, ry, 0, 1, 0, -2 * rx, 0)

private fun circ(
    cx: Double,
    cy: Double,
    r: Double,
) = ell(cx, cy, r, r)

/** JS `tone`: k > 0이면 흰색 쪽으로, k < 0이면 검은색 쪽으로 채널을 옮긴다. */
private fun tone(
    hex: Long,
    k: Double,
): Long {
    fun channel(shift: Int): Long {
        val v = (hex shr shift) and 0xFF
        return Math.round(if (k > 0) v + (255 - v) * k else v * (1 + k)).coerceIn(0L, 255L)
    }
    return (0xFFL shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

/** JS `rnd`: 시드로 0 이상 1 미만 값을 만든다. */
private fun rnd(q: Double): Double {
    val v = sin(q * 127.1 + 3.7) * 43758.5453
    return v - floor(v)
}

@Preview(name = "지형 10종 · lip")
@Composable
private fun ZoneEmblemAllPreview() {
    PreviewScreen {
        Row(verticalAlignment = Alignment.CenterVertically) {
            for (zone in 0 until 5) ZoneEmblem(zone, Modifier.padding(LearnRunTheme.spacing.xs), size = 64.dp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            for (zone in 5 until 10) ZoneEmblem(zone, Modifier.padding(LearnRunTheme.spacing.xs), size = 64.dp)
        }
    }
}

@Preview(name = "크게 · lip 없음 · 흐림")
@Composable
private fun ZoneEmblemVariantsPreview() {
    PreviewScreen {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ZoneEmblem(zone = 7, size = 96.dp)
            ZoneEmblem(zone = 1, Modifier.padding(LearnRunTheme.spacing.lg), size = 40.dp, lip = false)
            ZoneEmblem(zone = 9, Modifier.padding(LearnRunTheme.spacing.lg), size = 40.dp, lip = false, dim = true)
        }
    }
}
