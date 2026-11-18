package com.learnrun.core.designsystem.component.diorama

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.component.PreviewScreen
import com.learnrun.core.designsystem.component.pulseRing
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 단계 노드 상태. 깃발은 지형의 마지막 단계를 통과했을 때 쓴다. */
enum class StageNodeState {
    DONE,
    FLAG,
    CURRENT,
    NEXT,
    LOCKED,
}

// 그림 부품 수치. 원본 Node.dc.html의 px를 dp로 옮겼고 [scale]을 곱해 쓴다.
private const val DIAMETER_SMALL = 64f
private const val DIAMETER_NEXT = 76f
private const val DIAMETER_CURRENT = 84f
private const val LIP_DEFAULT = 6f
private const val LIP_CURRENT = 7f
private const val NEXT_BORDER = 3f
private const val CURRENT_HIGHLIGHT = 3f
private const val RING_INSET = 9f
private const val RING_WIDTH = 3f
private const val CHECK_SIZE = 26f
private const val CHECK_STROKE = 3f
private const val LOCK_SIZE = 22f
private const val NUMBER_CURRENT = 34f
private const val NUMBER_NEXT = 28f
private const val FLAG_RIGHT = 14f
private const val FLAG_TOP = 22f
private const val FLAG_WIDTH = 30f
private const val ICON_VIEWPORT = 24f

private val ringColor = Color(0x593D5AFE)
private val doneFace = listOf(Color(0xFFFFFFFF), Color(0xFFEEF1FF))
private val doneLip = Color(0xFFC3CCF2)
private val nextFace = listOf(Color(0xFFFFFFFF), Color(0xFFF3EEFF))
private val lockedFace = listOf(Color(0xFFF4F6FA), Color(0xFFE3E7EF))
private val lockedLip = Color(0xFFB9C0CF)
private val lockedContent = Color(0xFF7A8399)
private val currentHighlight = Color(0x4DFFFFFF)
private val flagPole = Color(0xFF4B5570)
private val flagLight = Color(0xFFFF6B4A)
private val flagDark = Color(0xFFD9482A)

private data class NodeShadow(
    val color: Color,
    val blur: Float,
    val offsetY: Float,
)

private val shadowDefault = NodeShadow(Color(0x47182240), blur = 16f, offsetY = 16f)
private val shadowCurrent = NodeShadow(Color(0x733D5AFE), blur = 22f, offsetY = 20f)
private val shadowNext = NodeShadow(Color(0x4D5B2FD6), blur = 18f, offsetY = 18f)
private val shadowLocked = NodeShadow(Color(0x38182240), blur = 16f, offsetY = 16f)
private const val SHADOW_SPREAD = -4f

/**
 * 스테이지 지도의 단계 노드. 아래 두께(lip)와 바닥 그림자로 떠 있는 버튼처럼 보인다.
 * 현재 단계는 바깥 링과 그 밖으로 퍼지는 맥동 링, 깃발 단계는 오른쪽 위 깃발을 더 그린다. 링과 깃발은 레이아웃 크기 밖으로 그려진다.
 * [onClick]이 null이면 누를 수 없는 그림으로만 둔다.
 */
@Composable
fun StageNode(
    stage: Int,
    state: StageNodeState,
    modifier: Modifier = Modifier,
    scale: Float = 1f,
    onClick: (() -> Unit)? = null,
) {
    val colors = LearnRunTheme.colors
    val diameter =
        when (state) {
            StageNodeState.CURRENT -> DIAMETER_CURRENT
            StageNodeState.NEXT -> DIAMETER_NEXT
            else -> DIAMETER_SMALL
        }
    val face: Brush =
        when (state) {
            StageNodeState.CURRENT -> colors.primary.brush()
            StageNodeState.NEXT -> Brush.verticalGradient(nextFace)
            StageNodeState.LOCKED -> Brush.verticalGradient(lockedFace)
            else -> Brush.verticalGradient(doneFace)
        }
    val lipColor =
        when (state) {
            StageNodeState.CURRENT -> colors.primaryLip
            StageNodeState.NEXT -> colors.accentText
            StageNodeState.LOCKED -> lockedLip
            else -> doneLip
        }
    val content =
        when (state) {
            StageNodeState.CURRENT -> colors.onAccent
            StageNodeState.NEXT -> colors.accentText
            StageNodeState.LOCKED -> lockedContent
            else -> colors.primaryText
        }
    val shadow =
        when (state) {
            StageNodeState.CURRENT -> shadowCurrent
            StageNodeState.NEXT -> shadowNext
            StageNodeState.LOCKED -> shadowLocked
            else -> shadowDefault
        }
    val lip = (if (state == StageNodeState.CURRENT) LIP_CURRENT else LIP_DEFAULT) * scale
    val label =
        when (state) {
            StageNodeState.DONE, StageNodeState.FLAG -> stringResource(R.string.stage_node_done, stage)
            StageNodeState.CURRENT -> stringResource(R.string.stage_node_current, stage)
            StageNodeState.NEXT -> stringResource(R.string.stage_node_next, stage)
            StageNodeState.LOCKED -> stringResource(R.string.stage_node_locked, stage)
        }
    val borderColor = colors.primary.end
    val shape = LearnRunTheme.shapes.circle

    Box(
        modifier =
            modifier
                .size((diameter * scale).dp)
                .semantics {
                    contentDescription = label
                    if (onClick != null) role = Role.Button
                }.then(
                    if (onClick !=
                        null
                    ) {
                        Modifier.clickable(interactionSource = null, indication = null, onClick = onClick)
                    } else {
                        Modifier
                    },
                ).then(
                    if (state == StageNodeState.CURRENT) {
                        Modifier.pulseRing(ringColor, inset = (RING_INSET * scale).dp, width = (RING_WIDTH * scale).dp)
                    } else {
                        Modifier
                    },
                ).drawWithContent {
                    if (state == StageNodeState.CURRENT) drawRing(scale)
                    drawContent()
                    if (state == StageNodeState.FLAG) drawFlag(scale)
                }.dropShadow(
                    shape = shape,
                    shadow =
                        Shadow(
                            radius = (shadow.blur * scale).dp,
                            color = shadow.color,
                            spread = (SHADOW_SPREAD * scale).dp,
                            offset = DpOffset(0.dp, (shadow.offsetY * scale).dp),
                        ),
                ).drawBehind {
                    val radius = size.minDimension / 2
                    drawCircle(lipColor, radius, center + Offset(0f, lip.dp.toPx()))
                    drawCircle(face, radius)
                    if (state == StageNodeState.CURRENT) drawTopHighlight((CURRENT_HIGHLIGHT * scale).dp.toPx())
                    if (state == StageNodeState.NEXT) {
                        val border = (NEXT_BORDER * scale).dp.toPx()
                        drawCircle(borderColor, radius - border / 2, style = Stroke(border))
                    }
                },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
            when (state) {
                StageNodeState.DONE, StageNodeState.FLAG -> {
                    CheckMark(content, (CHECK_SIZE * scale).dp)
                }

                StageNodeState.LOCKED -> {
                    Icon(
                        painter = painterResource(R.drawable.ic_lucide_lock),
                        contentDescription = null,
                        tint = content,
                        modifier = Modifier.size((LOCK_SIZE * scale).dp),
                    )
                }

                else -> {
                    val fontSize = if (state == StageNodeState.CURRENT) NUMBER_CURRENT else NUMBER_NEXT
                    Text(
                        text = stage.toString(),
                        color = content,
                        style =
                            LearnRunTheme.typography.numberLarge.copy(
                                fontSize = (fontSize * scale).sp,
                                lineHeight = (fontSize * scale).sp,
                            ),
                    )
                }
            }
        }
    }
}

/** 바닥 타일 한 변(섬 땅 단위). 그림 폭은 아이소 투영이라 한 변의 두 배다. 섬 단위 길이를 곱해 dp로 쓴다. */
const val STAGE_TILE_SIDE = 2.2

/** 타일 옆면 두께(그림 폭 비율). */
private const val TILE_LIP = 0.06f

// 번호·자물쇠가 윗면 마름모를 채우는 비율(1이면 모서리가 변에 닿는다), 숫자를 앞쪽으로 옮기는 거리(그림 폭 비율),
// 글자를 잴 때 쓰는 크기(sp)와 그 크기에서 숫자 잉크 높이 비율
private const val TILE_FILL = 0.9f
private const val TILE_NUMBER_FRONT = 0.02f
private const val TILE_MEASURE_SP = 100f
private const val TILE_DIGIT_HEIGHT = 0.72f
private const val TILE_NUMBER_SQUASH = 0.6f
private val tileEdge = Color(0x66FFFFFF)
private val tileSideShade = Color(0x29141E3C)

/** 타일 그림 높이: 윗면(폭의 절반)과 옆면 두께. */
fun stageTileHeight(width: Dp): Dp = width / 2 + width * TILE_LIP

/**
 * 섬 받침대 위에 깔린 아이소 바닥 타일 모양의 스테이지 노드. 마스코트가 이 위에 선다.
 * 윗면에 스테이지 번호를 바닥에 칠한 것처럼 눕혀 쓰고, 색은 [StageNode]와 같은 상태별 색을 쓴다.
 * [width]는 그림 폭이고 높이는 [stageTileHeight]다.
 */
@Composable
fun StageTile(
    stage: Int,
    state: StageNodeState,
    width: Dp,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val colors = LearnRunTheme.colors
    val face: Brush =
        when (state) {
            StageNodeState.CURRENT -> colors.primary.brush()
            StageNodeState.NEXT -> Brush.verticalGradient(nextFace)
            StageNodeState.LOCKED -> Brush.verticalGradient(lockedFace)
            else -> Brush.verticalGradient(doneFace)
        }
    val lipColor =
        when (state) {
            StageNodeState.CURRENT -> colors.primaryLip
            StageNodeState.NEXT -> colors.accentText
            StageNodeState.LOCKED -> lockedLip
            else -> doneLip
        }
    val content =
        when (state) {
            StageNodeState.CURRENT -> colors.onAccent
            StageNodeState.NEXT -> colors.accentText
            StageNodeState.LOCKED -> lockedContent
            else -> colors.primaryText
        }
    val label =
        when (state) {
            StageNodeState.DONE, StageNodeState.FLAG -> stringResource(R.string.stage_node_done, stage)
            StageNodeState.CURRENT -> stringResource(R.string.stage_node_current, stage)
            StageNodeState.NEXT -> stringResource(R.string.stage_node_next, stage)
            StageNodeState.LOCKED -> stringResource(R.string.stage_node_locked, stage)
        }
    Box(
        modifier =
            modifier
                .size(width, stageTileHeight(width))
                .semantics {
                    contentDescription = label
                    if (onClick != null) role = Role.Button
                }.then(
                    if (onClick != null) Modifier.clickable(interactionSource = null, indication = null, onClick = onClick) else Modifier,
                ).drawBehind {
                    val w = size.width
                    val top = w / 2
                    val lip = w * TILE_LIP
                    val l = Offset(0f, top / 2)
                    val t = Offset(w / 2, 0f)
                    val r = Offset(w, top / 2)
                    val b = Offset(w / 2, top)
                    val down = Offset(0f, lip)
                    drawPath(polygon(listOf(l, b, b + down, l + down)), lipColor)
                    drawPath(polygon(listOf(b, r, r + down, b + down)), lipColor)
                    drawPath(polygon(listOf(b, r, r + down, b + down)), tileSideShade)
                    drawPath(polygon(listOf(l, t, r, b)), face)
                    val edge =
                        Path().apply {
                            moveTo(l.x, l.y)
                            lineTo(t.x, t.y)
                            lineTo(r.x, r.y)
                        }
                    drawPath(edge, tileEdge, style = Stroke(lip / 2, cap = StrokeCap.Round, join = StrokeJoin.Round))
                },
    ) {
        // 번호·자물쇠는 실제 글자 모양 크기를 재서 윗면 마름모 안에 꽉 차게 눕혀 그린다.
        val measurer = rememberTextMeasurer()
        val numberStyle = LearnRunTheme.typography.numberLarge.copy(fontSize = TILE_MEASURE_SP.sp, lineHeight = TILE_MEASURE_SP.sp)
        val number = remember(stage, numberStyle) { measurer.measure(stage.toString(), numberStyle) }
        val lock = painterResource(R.drawable.ic_lucide_lock)
        Box(
            Modifier
                .size(width, width / 2)
                .clearAndSetSemantics {}
                .drawBehind {
                    val w = size.width
                    val cx = w / 2
                    val cy = size.height / 2 + w * TILE_NUMBER_FRONT
                    if (state == StageNodeState.LOCKED) {
                        val side = lock.intrinsicSize.width
                        val s = fitScale(side, side, w)
                        withTransform({
                            translate(cx, cy)
                            scale(s, s * TILE_NUMBER_SQUASH, pivot = Offset.Zero)
                            translate(-side / 2, -side / 2)
                        }) { with(lock) { draw(Size(side, side), colorFilter = ColorFilter.tint(content)) } }
                    } else {
                        // 글자 상자에는 위아래 여백이 있어 숫자 잉크만 잰다. 숫자 높이는 기준선 위 글자 크기의 [TILE_DIGIT_HEIGHT]배다.
                        val ink = TILE_MEASURE_SP.sp.toPx() * TILE_DIGIT_HEIGHT
                        val inkTop = number.firstBaseline - ink
                        val inkWidth = number.size.width.toFloat()
                        val s = fitScale(inkWidth, ink, w)
                        withTransform({
                            translate(cx, cy)
                            scale(s, s * TILE_NUMBER_SQUASH, pivot = Offset.Zero)
                            translate(-inkWidth / 2, -(inkTop + ink / 2))
                        }) { drawText(number, color = content) }
                    }
                },
        )
    }
}

/**
 * 폭 [inkWidth]·높이 [inkHeight]인 그림을 세로로 [TILE_NUMBER_SQUASH]만큼 눌렀을 때 폭 [tileWidth] 타일의 윗면 마름모에 들어가는 배율.
 * 사각형 모서리가 마름모 변에 닿는 조건(가로 반폭/마름모 반폭 + 세로 반높이/마름모 반높이 = 1)에 [TILE_FILL]을 곱한다.
 */
private fun fitScale(
    inkWidth: Float,
    inkHeight: Float,
    tileWidth: Float,
): Float = TILE_FILL / (inkWidth / tileWidth + 2 * inkHeight * TILE_NUMBER_SQUASH / tileWidth)

private fun polygon(points: List<Offset>) =
    Path().apply {
        points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
        close()
    }

@Composable
private fun CheckMark(
    color: Color,
    size: Dp,
) {
    Box(
        Modifier.size(size).drawBehind {
            val unit = this.size.width / ICON_VIEWPORT
            val path =
                Path().apply {
                    moveTo(20f * unit, 6f * unit)
                    lineTo(9f * unit, 17f * unit)
                    lineTo(4f * unit, 12f * unit)
                }
            drawPath(path, color, style = Stroke(CHECK_STROKE * unit, cap = StrokeCap.Round, join = StrokeJoin.Round))
        },
    )
}

/** 안쪽 위 가장자리에만 밝은 띠를 둔다. 원에서 아래로 내린 같은 원을 빼서 초승달 모양을 만든다. */
private fun DrawScope.drawTopHighlight(depth: Float) {
    val radius = size.minDimension / 2
    val outer = Path().apply { addOval(Rect(center, radius)) }
    val inner = Path().apply { addOval(Rect(center + Offset(0f, depth), radius)) }
    drawPath(Path.combine(PathOperation.Difference, outer, inner), currentHighlight)
}

private fun DrawScope.drawRing(scale: Float) {
    val width = (RING_WIDTH * scale).dp.toPx()
    val radius = size.minDimension / 2 + (RING_INSET * scale).dp.toPx() - width / 2
    drawCircle(ringColor, radius, style = Stroke(width))
}

/** 원본 30×34 깃발을 노드 오른쪽 위에 걸친다. */
private fun DrawScope.drawFlag(scale: Float) {
    val unit = scale.dp.toPx()
    val left = size.width - (FLAG_WIDTH - FLAG_RIGHT) * unit
    val top = -FLAG_TOP * unit
    translate(left, top) {
        drawLine(flagPole, Offset(4f * unit, 32f * unit), Offset(4f * unit, 4f * unit), 2.4f * unit, cap = StrokeCap.Round)
        drawPath(triangle(Offset(5f, 4f), Offset(27f, 10f), Offset(5f, 16f), unit), flagLight)
        drawPath(triangle(Offset(5f, 10f), Offset(27f, 10f), Offset(5f, 16f), unit), flagDark)
    }
}

private fun triangle(
    a: Offset,
    b: Offset,
    c: Offset,
    unit: Float,
) = Path().apply {
    moveTo(a.x * unit, a.y * unit)
    lineTo(b.x * unit, b.y * unit)
    lineTo(c.x * unit, c.y * unit)
    close()
}

@Preview(name = "상태 5종")
@Composable
private fun StageNodeStatesPreview() {
    PreviewScreen {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StageNodeState.entries.forEachIndexed { index, state ->
                Box(Modifier.size(110.dp), contentAlignment = Alignment.Center) {
                    StageNode(stage = index + 4, state = state, onClick = {})
                }
            }
        }
    }
}

@Preview(name = "바닥 타일")
@Composable
private fun StageTilePreview() {
    PreviewScreen {
        Row(verticalAlignment = Alignment.CenterVertically) {
            listOf(StageNodeState.CURRENT, StageNodeState.NEXT, StageNodeState.LOCKED).forEachIndexed { index, state ->
                Box(Modifier.size(130.dp), contentAlignment = Alignment.Center) {
                    StageTile(stage = index + 5, state = state, width = 120.dp, onClick = {})
                }
            }
        }
    }
}

@Preview(name = "축소 0.6")
@Composable
private fun StageNodeScaledPreview() {
    PreviewScreen {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StageNodeState.entries.forEachIndexed { index, state ->
                Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                    StageNode(stage = index + 1, state = state, scale = 0.6f)
                }
            }
        }
    }
}
