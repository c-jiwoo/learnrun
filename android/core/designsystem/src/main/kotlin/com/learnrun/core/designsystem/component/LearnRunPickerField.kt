package com.learnrun.core.designsystem.component

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 직접 치지 않고 눌러서 휠·선택기를 여는 칸(019 FR-004). 생김새는 쉬고 있는 [LearnRunTextField]와 같고, 누르면 [onClick]으로
 * 쓰는 쪽이 [LearnRunNumberWheelSheet]·[LearnRunTimeInputSheet] 같은 시트를 연다. 키보드가 뜨지 않아 범위 밖 값을 만들 수 없다.
 * [value]가 비면 [placeholder]를 흐리게 쓴다. [suffix]는 칸 안 오른쪽(단위)에 둔다.
 * [modifier]는 칸 이름·칸·오류를 묶은 바깥에 붙는다. 그래서 `Row` 안에서 `weight`로 나란히 둘 수 있고, test tag를 붙인 노드가
 * 누르기 동작과 칸 이름·값을 함께 가진다. 눌림 표시는 칸에만 그린다.
 */
@Composable
fun LearnRunPickerField(
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    suffix: String? = null,
    isError: Boolean = false,
    errorText: String? = null,
    enabled: Boolean = true,
    minHeight: Dp = LearnRunTheme.sizes.field,
) {
    val colors = LearnRunTheme.colors
    val sizes = LearnRunTheme.sizes
    val shape = LearnRunTheme.shapes.field
    val showError = isError || errorText != null
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier =
            modifier
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                ).then(if (errorText != null) Modifier.semantics { error(errorText) } else Modifier),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
    ) {
        if (label != null) {
            Text(text = label, style = LearnRunTheme.typography.labelSmall, color = colors.textSecondary)
        }
        val frame =
            if (showError) {
                Modifier.background(colors.surface).border(sizes.selectionBorder, colors.danger.end, shape)
            } else {
                Modifier.background(colors.field).border(sizes.fieldBorder, colors.keyLip, shape)
            }
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = minHeight)
                    .clip(shape)
                    .then(frame)
                    .indication(interaction, LocalIndication.current)
                    .padding(horizontal = LearnRunTheme.spacing.cardPadding),
            horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                val empty = value.isEmpty()
                Text(
                    text = if (empty) placeholder.orEmpty() else value,
                    style = LearnRunTheme.typography.title,
                    color =
                        when {
                            !enabled || empty -> colors.textDisabled
                            else -> colors.textPrimary
                        },
                )
            }
            if (suffix != null) {
                Text(text = suffix, style = LearnRunTheme.typography.label, color = colors.textSecondary)
            }
        }
        if (errorText != null) {
            Text(text = errorText, style = LearnRunTheme.typography.caption, color = colors.cautionText)
        }
    }
}

@Preview(name = "고른 값 · 비어 있음 · 오류 · 비활성")
@Composable
private fun LearnRunPickerFieldPreview() {
    PreviewScreen {
        LearnRunPickerField(value = "172.5", onClick = {}, label = "키", suffix = "cm")
        LearnRunPickerField(value = "", onClick = {}, label = "몸무게", placeholder = "선택 안 함", suffix = "kg")
        LearnRunPickerField(value = "", onClick = {}, label = "체중", placeholder = "골라 주세요", errorText = "체중을 골라 주세요")
        LearnRunPickerField(value = "65.0", onClick = {}, label = "몸무게", suffix = "kg", enabled = false)
    }
}

@Preview(name = "가로로 나란히 · 값 있음·비어 있음")
@Composable
private fun LearnRunPickerFieldRowPreview() {
    PreviewScreen {
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
            LearnRunPickerField(value = "65.0", onClick = {}, label = "체중(kg)", modifier = Modifier.weight(1f))
            LearnRunPickerField(value = "", onClick = {}, label = "키(cm)", placeholder = "선택 안 함", modifier = Modifier.weight(1f))
        }
    }
}
