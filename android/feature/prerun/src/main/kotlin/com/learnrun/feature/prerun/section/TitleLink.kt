package com.learnrun.feature.prerun.section

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import com.learnrun.core.designsystem.component.LearnRunTextLink

/**
 * 카드 제목 줄 오른쪽 글자 링크. 터치 영역은 [LearnRunTextLink]대로 48dp를 두되 줄 높이에는 넣지 않아서
 * 제목 줄이 시안처럼 글자 높이만 차지한다. 링크 가운데는 줄 가운데에 맞춘다.
 */
@Composable
internal fun TitleLink(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    LearnRunTextLink(
        text,
        onClick,
        Modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minHeight = 0))
                layout(placeable.width, 0) { placeable.place(0, -placeable.height / 2) }
            }.then(modifier),
        enabled = enabled,
    )
}
