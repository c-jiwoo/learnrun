package com.learnrun.core.designsystem.component.diorama

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.component.floating
import com.learnrun.core.designsystem.component.keycap
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlin.math.roundToInt

// 알림 장면(FirstRunScene.REMINDER) 가로등 옆 말풍선 자리. 캔버스 원본 390px 폭 기준 좌표이고, 장면 높이는 248px이다.
// 시안 자리(258, 119)는 빌딩 오른쪽 위와 겹쳐 하늘 쪽(오른쪽 위)으로 조금 옮겼다(S15P31E104-645).
private const val VIEW_WIDTH = 390f
private const val REMINDER_SCENE_HEIGHT = 248f
private const val BELL_LEFT = 266f
private const val BELL_TOP = 104f

// 말풍선 왼쪽 아래 꼬리 쪽 모서리만 덜 둥글다(원본 border-bottom-left-radius 6px).
private val BUBBLE_TAIL_RADIUS = 6.dp
private const val PILL_PERCENT = 50

/** 알림 시각 말풍선의 test tag. */
const val FIRST_RUN_REMINDER_BELL_TAG = "first_run_reminder_bell"

/**
 * 알림 단계 머리 장면의 가로등 옆에 띄우는 "오전 7:00" 말풍선. [FirstRunScaffold] 내용의 맨 앞 항목(제목)을 [content]로 감싸면
 * 그 위쪽 장면 자리에 말풍선을 겹쳐 그린다. 말풍선은 레이아웃 크기를 차지하지 않는다. 장식이라 접근성 문구는 두지 않는다.
 * [text]가 null이면(알림이 꺼져 있을 때 등) 말풍선 없이 [content]만 그린다. 감싼 내용의 자리는 그대로라 상태가 바뀌어도 다시 그려지지 않는다.
 */
@Composable
fun FirstRunReminderBell(
    text: String?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        content()
        if (text == null) return@BoxWithConstraints
        // 내용 칸은 화면 좌우 여백만큼 좁다. 장면 좌표는 화면 폭 기준이라 여백을 더해 단위 길이를 구한다.
        val gutter = LearnRunTheme.spacing.screenHorizontal
        val unit = (maxWidth + gutter * 2) / VIEW_WIDTH
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                    layout(0, 0) {
                        val x = (unit * BELL_LEFT - gutter).roundToPx()
                        val y = (unit * (BELL_TOP - REMINDER_SCENE_HEIGHT)).toPx().roundToInt()
                        placeable.place(x, y)
                    }
                }.floating()
                // 장식이라 읽지 않는다. 테스트가 말풍선이 있는지만 찾을 수 있게 태그만 남긴다.
                .clearAndSetSemantics { testTag = FIRST_RUN_REMINDER_BELL_TAG },
        ) {
            BellBubble(text)
        }
    }
}

@Composable
private fun BellBubble(text: String) {
    val colors = LearnRunTheme.colors
    val radius = LearnRunTheme.shapes.pill
    val shape =
        RoundedCornerShape(CornerSize(PILL_PERCENT), CornerSize(PILL_PERCENT), CornerSize(PILL_PERCENT), CornerSize(BUBBLE_TAIL_RADIUS))
    Row(
        modifier =
            Modifier
                .keycap(shape, colors.keyLip, LearnRunTheme.elevation.key)
                .clip(shape)
                .background(colors.surface)
                .padding(
                    start = LearnRunTheme.spacing.xs,
                    end = LearnRunTheme.spacing.md,
                    top = LearnRunTheme.spacing.xs,
                    bottom = LearnRunTheme.spacing.xs,
                ),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(LearnRunTheme.sizes.icon).clip(radius).background(colors.surfaceTint),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_lucide_bell),
                contentDescription = null,
                tint = colors.primaryText,
                modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
            )
        }
        Text(text = text, style = LearnRunTheme.typography.labelSmall, color = colors.textStrong)
    }
}

@Preview(name = "알림 말풍선", widthDp = 390, heightDp = 420)
@Composable
private fun FirstRunReminderBellPreview() {
    LearnRunTheme {
        FirstRunScaffold(scene = FirstRunScene.REMINDER) {
            FirstRunReminderBell("오전 7:00") { FirstRunHeading("달릴 날 아침에\n알려 드릴까요?") }
        }
    }
}
