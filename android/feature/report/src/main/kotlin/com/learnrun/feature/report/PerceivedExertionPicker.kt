package com.learnrun.feature.report

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.report.sections.SectionTitle

object PerceivedExertionTestTags {
    fun option(level: Int): String = "report_exertion_$level"
}

/**
 * 체감 강도 토끼 표정 5단계(T051, FR-014). 거뜬해요(1)·괜찮아요(2)·적당해요(3)·힘들어요(4)·한계예요(5) 중 하나를 고른다.
 * [selected]는 저장된 값이고, 고르면 [onSelect]로 값을 넘긴다. 저장과 다시 그리기는 부르는 쪽이 한다.
 * 결과 화면과 011 기록 상세가 같이 쓸 수 있게 상태를 갖지 않는다.
 */
@Composable
fun PerceivedExertionPicker(
    selected: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    LearnRunCard(modifier = modifier) {
        SectionTitle(stringResource(R.string.report_exertion_title))
        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs),
        ) {
            EXERTION_LABELS.forEachIndexed { index, label ->
                val level = index + 1
                ExertionOption(
                    level = level,
                    label = stringResource(label),
                    selected = selected == level,
                    onSelect = { onSelect(level) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ExertionOption(
    level: Int,
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val spacing = LearnRunTheme.spacing
    Column(
        modifier =
            modifier
                .clip(LearnRunTheme.shapes.inset)
                .background(if (selected) colors.surfaceTint else Color.Transparent)
                .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
                .heightIn(min = LearnRunTheme.sizes.touchTarget)
                .padding(vertical = spacing.sm)
                .testTag(PerceivedExertionTestTags.option(level)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.xxs),
    ) {
        RabbitFace(
            level = level,
            line = if (selected) colors.primaryText else colors.textSecondary,
            fill = colors.surface,
            modifier = Modifier.size(LearnRunTheme.sizes.roundButton),
        )
        // 색만으로 고른 값을 알리지 않게 굵기도 바꾼다.
        Text(
            text = label,
            style = if (selected) typography.label else typography.caption,
            color = if (selected) colors.primaryText else colors.textSecondary,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

/** 토끼 얼굴. 귀·얼굴·눈은 같고 입 모양만 단계에 따라 웃음(1)에서 찡그림(5)으로 바뀐다. 장식이라 접근성 설명은 글자 라벨이 맡는다. */
@Composable
private fun RabbitFace(
    level: Int,
    line: Color,
    fill: Color,
    modifier: Modifier,
) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = size.minDimension * RabbitShape.STROKE, cap = StrokeCap.Round)
        val earSize = Size(size.width * RabbitShape.EAR_WIDTH, size.height * RabbitShape.EAR_HEIGHT)
        listOf(RabbitShape.LEFT_EAR_X, RabbitShape.RIGHT_EAR_X).forEach { x ->
            val topLeft = Offset(size.width * x, 0f)
            drawOval(fill, topLeft, earSize)
            drawOval(line, topLeft, earSize, style = stroke)
        }
        val center = Offset(size.width / 2, size.height * RabbitShape.HEAD_Y)
        val radius = size.minDimension * RabbitShape.HEAD_RADIUS
        drawCircle(fill, radius, center)
        drawCircle(line, radius, center, style = stroke)
        val eyeY = size.height * RabbitShape.EYE_Y
        val eyeRadius = size.minDimension * RabbitShape.EYE_RADIUS
        drawCircle(line, eyeRadius, Offset(size.width * RabbitShape.LEFT_EYE_X, eyeY))
        drawCircle(line, eyeRadius, Offset(size.width * RabbitShape.RIGHT_EYE_X, eyeY))
        drawMouth(level, line, stroke)
    }
}

private fun DrawScope.drawMouth(
    level: Int,
    line: Color,
    stroke: Stroke,
) {
    // 3(적당해요)은 일자, 1·2는 위로 웃고 4·5는 아래로 처진다.
    val curve = (RabbitShape.NEUTRAL_LEVEL - level) * RabbitShape.MOUTH_CURVE_STEP * size.height
    val y = size.height * RabbitShape.MOUTH_Y - curve / 2
    val path =
        Path().apply {
            moveTo(size.width * RabbitShape.MOUTH_LEFT_X, y)
            quadraticTo(size.width / 2, y + curve, size.width * RabbitShape.MOUTH_RIGHT_X, y)
        }
    drawPath(path, line, style = stroke)
}

/** 토끼 얼굴 그림의 비율. 크기는 화면이 `sizes.roundButton`으로 정하고, 여기 값은 그 안의 위치 비율이다. */
private object RabbitShape {
    const val STROKE = 0.06f
    const val EAR_WIDTH = 0.18f
    const val EAR_HEIGHT = 0.46f
    const val LEFT_EAR_X = 0.25f
    const val RIGHT_EAR_X = 0.57f
    const val HEAD_Y = 0.64f
    const val HEAD_RADIUS = 0.33f
    const val EYE_Y = 0.6f
    const val EYE_RADIUS = 0.04f
    const val LEFT_EYE_X = 0.38f
    const val RIGHT_EYE_X = 0.62f
    const val MOUTH_Y = 0.78f
    const val MOUTH_LEFT_X = 0.41f
    const val MOUTH_RIGHT_X = 0.59f
    const val MOUTH_CURVE_STEP = 0.05f
    const val NEUTRAL_LEVEL = 3
}

private val EXERTION_LABELS =
    listOf(
        R.string.report_exertion_1,
        R.string.report_exertion_2,
        R.string.report_exertion_3,
        R.string.report_exertion_4,
        R.string.report_exertion_5,
    )
