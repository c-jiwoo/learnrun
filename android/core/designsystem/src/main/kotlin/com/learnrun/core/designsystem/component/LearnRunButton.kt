package com.learnrun.core.designsystem.component

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme

// 달리기 전후 화면에서 장갑을 끼고도 누를 수 있게 높이를 넉넉히 둔다.
private val MinButtonHeight = 52.dp

@Composable
fun LearnRunPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    // 글자 앞 아이콘. 글자가 같은 뜻을 말하므로 접근성 설명은 따로 두지 않는다.
    leadingIcon: Painter? = null,
) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = MinButtonHeight),
        enabled = enabled,
    ) {
        leadingIcon?.let {
            Icon(painter = it, contentDescription = null, modifier = Modifier.size(LearnRunTheme.sizes.icon))
            Spacer(modifier = Modifier.width(LearnRunTheme.spacing.sm))
        }
        Text(text = text)
    }
}

@Composable
fun LearnRunSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = MinButtonHeight),
        enabled = enabled,
    ) {
        Text(text = text)
    }
}

@Composable
fun LearnRunTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    TextButton(onClick = onClick, modifier = modifier, enabled = enabled) {
        Text(text = text)
    }
}

@Preview(name = "주요 버튼 · 아이콘", widthDp = 390, showBackground = true, backgroundColor = 0xFFF7F8FF)
@Composable
private fun LearnRunPrimaryButtonIconPreview() {
    LearnRunTheme(darkTheme = false) {
        LearnRunPrimaryButton(
            text = "갤럭시 워치 연결",
            onClick = {},
            leadingIcon = painterResource(R.drawable.ic_lucide_chevron_left),
        )
    }
}

@Preview(name = "주요 버튼 · 비활성", widthDp = 390, showBackground = true, backgroundColor = 0xFFF7F8FF)
@Composable
private fun LearnRunPrimaryButtonDisabledPreview() {
    LearnRunTheme(darkTheme = false) {
        LearnRunPrimaryButton(text = "갤럭시 워치 연결", onClick = {}, enabled = false)
    }
}
