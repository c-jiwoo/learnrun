package com.learnrun.core.designsystem.component

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.component.diorama.SettingsKey
import com.learnrun.core.designsystem.component.diorama.SettingsKeyTone
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 눌림 물결을 [shape] 안에만 그리는 겹 칸. 부모 [Box] 크기를 그대로 덮고, 내용 위에 물결만 그린다.
 *
 * 누르는 쪽은 같은 [interactionSource]에 `indication = null`로 붙인다. 내용은 자르지 않으므로 안쪽에 lip·그림자가
 * 칸 밖으로 번지는 키캡(설정 행 앞 아이콘 키, 기록 줄 아이콘 키)이 있거나 글자가 모서리에 붙은 줄에 쓴다.
 * 내용이 모양 안에 다 들어가는 키·카드는 `clip(shape)` 뒤에 `clickable`을 두면 된다(S15P31E104-670).
 */
@Composable
fun BoxScope.ShapedPressIndication(
    interactionSource: InteractionSource,
    shape: Shape,
) {
    Box(
        Modifier
            .matchParentSize()
            .clip(shape)
            .indication(interactionSource, LocalIndication.current),
    )
}

@Preview(name = "누름 줄 · 앞 아이콘 키")
@Composable
private fun ShapedPressIndicationPreview() {
    PreviewScreen {
        LearnRunCard(Modifier.fillMaxWidth()) {
            val interaction = remember { MutableInteractionSource() }
            Box(
                Modifier
                    .fillMaxWidth()
                    .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = {}),
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = LearnRunTheme.sizes.settingsRow),
                    horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SettingsKey(R.drawable.ic_lucide_bell, SettingsKeyTone.ORANGE)
                    Text("알림", style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textPrimary)
                }
                ShapedPressIndication(interaction, LearnRunTheme.shapes.inset)
            }
        }
    }
}

@Preview(name = "눌린 모양 미리 보기")
@Composable
private fun ShapedPressIndicationShapePreview() {
    // 미리보기에서는 물결이 보이지 않아, 물결이 들어갈 모양을 옅은 면으로 대신 보인다.
    PreviewScreen {
        LearnRunCard(Modifier.fillMaxWidth()) {
            Column {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = LearnRunTheme.sizes.settingsRow)
                        .clip(LearnRunTheme.shapes.inset)
                        .background(LearnRunTheme.colors.surfaceSunken)
                        .padding(horizontal = LearnRunTheme.spacing.xxs),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text("눌린 설정 행", style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textPrimary)
                }
            }
        }
    }
}
