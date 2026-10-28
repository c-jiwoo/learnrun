package com.learnrun.core.designsystem.component.diorama

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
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
