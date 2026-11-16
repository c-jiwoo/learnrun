package com.learnrun.core.designsystem.component.diorama

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunStepProgress
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 첫 실행 화면 틀. 하늘을 깔고 맨 위에 [scene] 디오라마, 그 위에 [topBar](뒤로·진행 막대), 아래로 [content]와 [bottomBar](키캡 CTA)를 둔다.
 * 기본은 [scene]·[topBar]·[content]만 스크롤되고 [bottomBar]는 스크롤 밖 화면 아래에 고정된다. [bottomBar]가 없으면 내용이 화면 끝까지 스크롤된다.
 * [bottomBarInScroll]이 true면 [bottomBar]를 내용 맨 끝에 두고 같이 스크롤한다. 내용이 화면보다 짧으면 [bottomBar]는 화면 맨 아래에 붙는다.
 * [bottomBarBottomPadding]은 시스템 내비게이션 영역을 제외한 아래 여백이다. 배터리 안내처럼 보조 링크가 있으면 줄여 쓴다.
 * [centered]를 주면 [content](제목) 아래 남는 세로 공간의 가운데에 둔다. 제목만 남은 짧은 화면에서 카드 아래가 크게 비지 않게 한다.
 * 남는 공간이 없으면 [content] 바로 아래 lg 간격에 붙어 같이 스크롤한다.
 */
@Composable
fun FirstRunScaffold(
    scene: FirstRunScene,
    modifier: Modifier = Modifier,
    bottomBar: (@Composable ColumnScope.() -> Unit)? = null,
    bottomBarInScroll: Boolean = false,
    topBar: (@Composable RowScope.() -> Unit)? = null,
    signText: String? = null,
    bottomBarBottomPadding: Dp = LearnRunTheme.spacing.xl + LearnRunTheme.spacing.xs,
    centered: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    val bottom: @Composable () -> Unit = {
        if (bottomBar != null) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = spacing.xl, top = spacing.sm, end = spacing.xl, bottom = bottomBarBottomPadding),
                verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = bottomBar,
            )
        }
    }
    BoxWithConstraints(modifier.fillMaxSize().background(LearnRunTheme.colors.surface)) {
        val viewport = if (constraints.hasBoundedHeight) maxHeight else 0.dp
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    // 버튼을 내용 끝에 둘 때는 내용이 짧아도 화면 높이를 채워 버튼을 화면 맨 아래로 민다.
                    .then(if (bottomBarInScroll) Modifier.heightIn(min = viewport) else Modifier)
                    .firstRunSky(scene),
            ) {
                Box {
                    FirstRunSceneArt(scene, signText = signText)
                    if (topBar != null) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    // 시안은 위 48dp(상태 표시줄 자리) 아래에 키를 둔다. 인셋이 그보다 작아도 그만큼은 비운다.
                                    .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets(top = spacing.xxl + spacing.md)))
                                    .padding(horizontal = spacing.xl, vertical = spacing.md),
                            horizontalArrangement = Arrangement.spacedBy(spacing.md),
                            verticalAlignment = Alignment.CenterVertically,
                            content = topBar,
                        )
                    }
                }
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.screenHorizontal).padding(top = spacing.xxs),
                    verticalArrangement = Arrangement.spacedBy(spacing.lg),
                    content = content,
                )
                if (centered != null) {
                    Spacer(Modifier.height(spacing.lg))
                    Spacer(Modifier.weight(1f))
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.screenHorizontal),
                        verticalArrangement = Arrangement.spacedBy(spacing.lg),
                        content = centered,
                    )
                    Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.height(spacing.xxl))
                when {
                    bottomBar == null -> {
                        Spacer(Modifier.navigationBarsPadding())
                    }

                    bottomBarInScroll -> {
                        // 가운데 칸이 있으면 남는 공간은 그 위아래가 나눠 갖는다.
                        if (centered == null) Spacer(Modifier.weight(1f))
                        bottom()
                    }
                }
            }
            if (!bottomBarInScroll) bottom()
        }
    }
}

/**
 * 첫 실행 화면 제목과 한두 줄 설명. 카드보다 조금 안쪽에서 시작한다.
 * 두 줄 제목처럼 크게 보일 때는 [titleStyle]에 `headlineLarge`, 짧은 설명은 [messageStyle]에 `bodySmall`을 넘긴다.
 */
@Composable
fun FirstRunHeading(
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    titleStyle: TextStyle = LearnRunTheme.typography.headline,
    messageStyle: TextStyle = LearnRunTheme.typography.body,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = LearnRunTheme.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
    ) {
        Text(
            text = title,
            style = titleStyle,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.semantics { heading() },
        )
        if (message != null) {
            Text(text = message, style = messageStyle, color = LearnRunTheme.colors.textSecondary)
        }
    }
}

@Preview(name = "질문 화면 틀", widthDp = 390, heightDp = 844)
@Composable
private fun FirstRunScaffoldPreview() {
    LearnRunTheme {
        FirstRunScaffold(
            scene = FirstRunScene.EXPERIENCE,
            topBar = {
                LearnRunRoundIconButton(R.drawable.ic_lucide_chevron_left, "이전 단계로", onClick = {})
                LearnRunStepProgress(total = 5, current = 0, label = "질문 1 / 5", modifier = Modifier.weight(1f))
            },
            bottomBar = { LearnRunKeycapButton("다음", onClick = {}) },
        ) {
            FirstRunHeading("달려 본 적 있어요?", message = "지금 모습에 가장 가까운 걸 골라 주세요.")
        }
    }
}

@Preview(name = "작은 화면 · 내용이 길어도 CTA 고정", widthDp = 360, heightDp = 640)
@Composable
private fun FirstRunScaffoldSmallScreenPreview() {
    LearnRunTheme {
        FirstRunScaffold(
            scene = FirstRunScene.EXPERIENCE,
            topBar = {
                LearnRunRoundIconButton(R.drawable.ic_lucide_chevron_left, "이전 단계로", onClick = {})
                LearnRunStepProgress(total = 5, current = 0, label = "질문 1 / 5", modifier = Modifier.weight(1f))
            },
            bottomBar = { LearnRunKeycapButton("다음", onClick = {}) },
        ) {
            FirstRunHeading("달려 본 적 있어요?", message = "지금 모습에 가장 가까운 걸 골라 주세요.")
            repeat(4) { FirstRunHeading("선택지 ${it + 1}") }
        }
    }
}

@Preview(name = "가운데 칸 · 제목 아래 남는 공간 가운데", widthDp = 390, heightDp = 844)
@Composable
private fun FirstRunScaffoldCenteredPreview() {
    LearnRunTheme {
        FirstRunScaffold(
            scene = FirstRunScene.FREQUENCY,
            bottomBarInScroll = true,
            bottomBar = { LearnRunKeycapButton("다음", onClick = {}) },
            centered = { FirstRunHeading("가운데 카드") },
        ) {
            FirstRunHeading("일주일에 몇 회 달릴까요?")
        }
    }
}

@Preview(name = "작은 화면 · CTA를 내용 끝에", widthDp = 360, heightDp = 640)
@Composable
private fun FirstRunScaffoldInScrollPreview() {
    LearnRunTheme {
        FirstRunScaffold(
            scene = FirstRunScene.EXPERIENCE,
            bottomBarInScroll = true,
            bottomBar = { LearnRunKeycapButton("다음", onClick = {}) },
        ) {
            FirstRunHeading("달려 본 적 있어요?", message = "지금 모습에 가장 가까운 걸 골라 주세요.")
            repeat(4) { FirstRunHeading("선택지 ${it + 1}") }
        }
    }
}

@Preview(name = "디오라마 9종", widthDp = 390, heightDp = 2400)
@Composable
private fun FirstRunSceneArtPreview() {
    LearnRunTheme {
        Column {
            FirstRunScene.entries.forEach { scene ->
                Box(Modifier.firstRunSky(scene)) { FirstRunSceneArt(scene, signText = "지현") }
            }
        }
    }
}

@Preview(name = "배터리 · 나중에 링크", widthDp = 390, heightDp = 844)
@Composable
private fun FirstRunScaffoldLinkPreview() {
    LearnRunTheme {
        FirstRunScaffold(
            scene = FirstRunScene.BATTERY,
            bottomBar = {
                LearnRunKeycapButton("설정했어요", onClick = {})
                LearnRunTextLink("나중에", onClick = {}, color = LearnRunTheme.colors.textSecondary)
            },
        ) {
            FirstRunHeading("화면이 꺼져도 기록이 끊기지 않게 해 주세요")
        }
    }
}

@Preview(name = "미니 섬 10종")
@Composable
private fun MiniIslandTilePreview() {
    LearnRunTheme {
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs)) {
            for (zone in 0 until 10) {
                MiniIslandTile(zone, Modifier.size(LearnRunTheme.sizes.choiceTile))
            }
        }
    }
}
