package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 한 줄 입력칸(014 친구 코드 입력에서 처음 쓴다). 위에 [label], 칸 안에 [placeholder], 아래에 [errorText]를 둔다.
 * 오류가 있으면 접근성 서비스에도 오류로 읽힌다. 바탕은 `colors.field`, 모서리는 `shapes.inset`이다.
 */
@Composable
fun LearnRunTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    errorText: String? = null,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(text = label, style = LearnRunTheme.typography.label, color = if (enabled) colors.textStrong else colors.textDisabled)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = LearnRunTheme.typography.title.copy(color = if (enabled) colors.textPrimary else colors.textDisabled),
            cursorBrush = SolidColor(colors.primaryText),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .then(if (errorText != null) Modifier.semantics { error(errorText) } else Modifier),
            decorationBox = { inner ->
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = LearnRunTheme.sizes.touchTarget)
                            .background(colors.field, LearnRunTheme.shapes.inset)
                            .padding(horizontal = spacing.md, vertical = spacing.sm),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty() && placeholder != null) {
                        Text(text = placeholder, style = LearnRunTheme.typography.title, color = colors.textDisabled)
                    }
                    inner()
                }
            },
        )
        if (errorText != null) {
            Text(text = errorText, style = LearnRunTheme.typography.caption, color = colors.cautionText)
        }
    }
}

@Preview(name = "비어 있음", widthDp = 390, showBackground = true, backgroundColor = 0xFFFFFFFF)
@Composable
private fun LearnRunTextFieldEmptyPreview() {
    LearnRunTheme(darkTheme = false) {
        LearnRunTextField(value = "", onValueChange = {}, label = "친구 코드", placeholder = "8자리 코드")
    }
}

@Preview(name = "입력함", widthDp = 390, showBackground = true, backgroundColor = 0xFFFFFFFF)
@Composable
private fun LearnRunTextFieldFilledPreview() {
    LearnRunTheme(darkTheme = false) {
        LearnRunTextField(value = "ABCD2345", onValueChange = {}, label = "친구 코드")
    }
}

@Preview(name = "오류", widthDp = 390, showBackground = true, backgroundColor = 0xFFFFFFFF)
@Composable
private fun LearnRunTextFieldErrorPreview() {
    LearnRunTheme(darkTheme = false) {
        LearnRunTextField(value = "ABCD0000", onValueChange = {}, label = "친구 코드", errorText = "코드를 다시 확인해 주세요")
    }
}

@Preview(name = "비활성", widthDp = 390, showBackground = true, backgroundColor = 0xFFFFFFFF)
@Composable
private fun LearnRunTextFieldDisabledPreview() {
    LearnRunTheme(darkTheme = false) {
        LearnRunTextField(value = "ABCD2345", onValueChange = {}, label = "친구 코드", enabled = false)
    }
}
