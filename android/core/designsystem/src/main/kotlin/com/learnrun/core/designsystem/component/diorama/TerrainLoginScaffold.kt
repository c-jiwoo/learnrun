package com.learnrun.core.designsystem.component.diorama

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.theme.LearnRunTheme

// 원본 화면 844 중 지형이 600을 차지하고, 그 아래 100에서 바탕색으로 흐려진다.
private const val SCENE_RATIO = 600f / 844f
private const val FADE_RATIO = 100f / 600f

/**
 * 로그인 첫 화면 틀. 위쪽에 [TerrainPullback]을 깔고 아래 끝을 바탕색으로 흐리게 이은 뒤, 왼쪽 위에 앱 로고, 화면 아래에 [content]를 가운데 정렬로 쌓는다.
 * [sceneDescription]이 null이면 배경을 장식으로 보고 접근성 트리에서 뺀다.
 */
@Composable
fun TerrainLoginScaffold(
    modifier: Modifier = Modifier,
    sceneDescription: String? = null,
    logoDescription: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val sizes = LearnRunTheme.sizes
    val shapes = LearnRunTheme.shapes
    BoxWithConstraints(modifier.fillMaxSize().background(colors.surface)) {
        val sceneHeight = maxHeight * SCENE_RATIO
        val fadeHeight = sceneHeight * FADE_RATIO
        TerrainPullback(Modifier.fillMaxWidth().height(sceneHeight), sceneDescription)
        Box(
            Modifier
                .offset(y = sceneHeight - fadeHeight)
                .fillMaxWidth()
                .height(fadeHeight)
                .background(Brush.verticalGradient(listOf(Color.Transparent, colors.surface))),
        )
        // 로고는 키캡처럼 아래에 lip을 깐다.
        Box(Modifier.statusBarsPadding().padding(start = spacing.xxl, top = spacing.xxl)) {
            Box(
                Modifier
                    .offset(y = spacing.xxs)
                    .size(sizes.controlButton)
                    .clip(shapes.iconTile)
                    .background(colors.primaryLip),
            )
            Image(
                painter = painterResource(R.drawable.learnrun_logo),
                contentDescription = logoDescription,
                modifier = Modifier.size(sizes.controlButton).clip(shapes.iconTile),
            )
        }
        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = spacing.xxl)
                    .padding(bottom = spacing.xxl),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
            content = content,
        )
    }
}

@Preview(name = "로그인 틀", widthDp = 390, heightDp = 844)
@Composable
private fun TerrainLoginScaffoldPreview() {
    LearnRunTheme {
        TerrainLoginScaffold {
            Text(
                text =
                    buildAnnotatedString {
                        append("Learn ")
                        withStyle(SpanStyle(color = LearnRunTheme.colors.primary.start)) { append("Run") }
                    },
                style = LearnRunTheme.typography.brand,
                color = LearnRunTheme.colors.textPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = LearnRunTheme.spacing.sm),
            )
            LearnRunKeycapButton("Google로 계속하기", onClick = {}, style = LearnRunKeycapStyle.SECONDARY)
            Text(
                text = "만 14세 이상만 가입할 수 있어요",
                style = LearnRunTheme.typography.caption,
                color = LearnRunTheme.colors.textSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
