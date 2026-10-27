package com.learnrun.core.designsystem.component.diorama

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.component.PreviewScreen
import com.learnrun.core.designsystem.theme.LearnRunTheme

// 원본 Journey.dc.html 수치. 엠블럼 칸 높이 가운데에 진행 막대를 지나가게 한다.
private const val CELL_HEIGHT = 40f
private const val EMBLEM_CURRENT = 38f
private const val EMBLEM_OTHER = 26f
private const val TRACK_HEIGHT = 4f

/**
 * 10개 지형을 한 줄로 늘어놓은 여정 띠. [current] 지형은 크게 lip을 붙이고, 아직 가지 않은 지형은 흐리게 그린다.
 * 엠블럼 뒤로 처음 지형부터 [current]까지 진행 막대를 채운다.
 */
@Composable
fun JourneyStrip(
    current: Int,
    modifier: Modifier = Modifier,
) {
    val zones = LearnRunTheme.zones.all
    val index = current.coerceIn(0, zones.lastIndex)
    val colors = LearnRunTheme.colors
    val track = colors.line
    val progress = Brush.horizontalGradient(listOf(colors.primary.start, colors.primary.end))
    val label = stringResource(R.string.journey_strip, zones[index].name)
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clearAndSetSemantics { contentDescription = label }
                .padding(top = LearnRunTheme.spacing.md)
                .drawBehind {
                    val cell = size.width / zones.size
                    val height = TRACK_HEIGHT.dp.toPx()
                    val top = (CELL_HEIGHT - TRACK_HEIGHT).dp.toPx() / 2
                    val corner = CornerRadius(height / 2)
                    drawRoundRect(track, Offset(cell / 2, top), Size(size.width - cell, height), corner)
                    if (index > 0) drawRoundRect(progress, Offset(cell / 2, top), Size(cell * index, height), corner)
                },
    ) {
        zones.forEachIndexed { i, zone ->
            val isCurrent = i == index
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs),
            ) {
                Box(Modifier.height(CELL_HEIGHT.dp), contentAlignment = Alignment.Center) {
                    ZoneEmblem(
                        zone = i,
                        size = (if (isCurrent) EMBLEM_CURRENT else EMBLEM_OTHER).dp,
                        lip = isCurrent,
                        dim = i > index,
                    )
                }
                Text(
                    text = zone.name,
                    style = LearnRunTheme.typography.micro.copy(fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium),
                    color =
                        when {
                            isCurrent -> colors.primaryText
                            i < index -> colors.textStrong
                            else -> colors.textDisabled
                        },
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Visible,
                )
            }
        }
    }
}

@Preview(name = "강변", widthDp = 358)
@Composable
private fun JourneyStripPreview() {
    PreviewScreen { JourneyStrip(current = 1) }
}

@Preview(name = "처음 · 마지막", widthDp = 358)
@Composable
private fun JourneyStripEndsPreview() {
    PreviewScreen {
        JourneyStrip(current = 0)
        JourneyStrip(current = 9)
    }
}
