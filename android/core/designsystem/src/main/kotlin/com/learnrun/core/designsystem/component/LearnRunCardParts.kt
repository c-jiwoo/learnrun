package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 카드 안의 옅은 칸. `field` 면 아래에 얇은 `cardLip`을 깔아 카드보다 한 단 낮게 보인다(기록 탭 최근 7일 숫자 칸). */
@Composable
fun LearnRunInsetTile(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(LearnRunTheme.spacing.lg),
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(LearnRunTheme.spacing.xxs),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = LearnRunTheme.shapes.inset
    Column(
        modifier =
            modifier
                .keycap(shape, LearnRunTheme.colors.cardLip, LearnRunTheme.elevation.iconKey)
                .clip(shape)
                .background(LearnRunTheme.colors.field)
                .padding(contentPadding),
        verticalArrangement = verticalArrangement,
        content = content,
    )
}

private val ZeroCorner = CornerSize(0)

/** [LearnRunCardSegment]가 카드의 어디를 맡는지. */
enum class LearnRunCardSegmentPosition {
    TOP,
    MIDDLE,
    BOTTOM,
}

/**
 * 긴 목록(LazyColumn 항목)을 한 장의 toy 카드처럼 이어 그리는 조각. 위 조각만 위 모서리를, 아래 조각만 아래 모서리와 lip을 가진다.
 * 조각마다 그림자를 그리면 이음매에 겹치므로 퍼지는 그림자 없이 lip만 둔다.
 */
@Composable
fun LearnRunCardSegment(
    position: LearnRunCardSegmentPosition,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = LearnRunTheme.spacing.cardPadding),
    content: @Composable ColumnScope.() -> Unit,
) {
    // shapes.card는 Shape로만 열려 있어 모서리 크기를 꺼낼 수 없다. 둥근 모서리 카드일 때만 조각 모서리로 나눈다.
    val radius = LearnRunTheme.shapes.card as? CornerBasedShape
    val shape =
        when {
            radius == null || position == LearnRunCardSegmentPosition.MIDDLE -> RectangleShape
            position == LearnRunCardSegmentPosition.TOP -> radius.copy(bottomStart = ZeroCorner, bottomEnd = ZeroCorner)
            else -> radius.copy(topStart = ZeroCorner, topEnd = ZeroCorner)
        }
    val lip =
        if (position == LearnRunCardSegmentPosition.BOTTOM) {
            Modifier.keycap(shape, LearnRunTheme.colors.cardLip, LearnRunTheme.elevation.card.copy(shadowColor = Color.Transparent))
        } else {
            Modifier
        }
    Column(
        modifier =
            modifier
                .then(lip)
                .clip(shape)
                .background(LearnRunTheme.colors.surface)
                .padding(contentPadding),
        content = content,
    )
}

@Preview(name = "옅은 칸")
@Composable
private fun LearnRunInsetTilePreview() {
    PreviewScreen {
        LearnRunCard(Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
                LearnRunInsetTile(Modifier.weight(1f)) {
                    Text("2.48 km", style = LearnRunTheme.typography.numberCard, color = LearnRunTheme.colors.textPrimary)
                    Text("1회 평균 거리", style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
                }
                LearnRunInsetTile(Modifier.weight(1f)) {
                    Text("19:33", style = LearnRunTheme.typography.numberCard, color = LearnRunTheme.colors.textPrimary)
                    Text("1회 평균 이동 시간", style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
                }
            }
        }
    }
}

@Preview(name = "이어 그린 카드 · 위·가운데·아래")
@Composable
private fun LearnRunCardSegmentPreview() {
    PreviewScreen {
        Column(Modifier.fillMaxWidth()) {
            LearnRunCardSegment(LearnRunCardSegmentPosition.TOP, Modifier.fillMaxWidth()) {
                Text("지난 달리기", style = LearnRunTheme.typography.title, modifier = Modifier.padding(vertical = LearnRunTheme.spacing.lg))
            }
            LearnRunCardSegment(LearnRunCardSegmentPosition.MIDDLE, Modifier.fillMaxWidth()) {
                Text(
                    "10월 20일 · 기록 유지",
                    style = LearnRunTheme.typography.body,
                    modifier = Modifier.padding(vertical = LearnRunTheme.spacing.md),
                )
            }
            LearnRunCardSegment(LearnRunCardSegmentPosition.BOTTOM, Modifier.fillMaxWidth()) {
                Text(
                    "10월 19일 · 기록 도전",
                    style = LearnRunTheme.typography.body,
                    modifier = Modifier.padding(vertical = LearnRunTheme.spacing.md),
                )
            }
        }
    }
}
