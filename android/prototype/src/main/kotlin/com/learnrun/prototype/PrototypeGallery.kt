package com.learnrun.prototype

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * spec별 프로토타입 화면 목록. 상태를 고르면 그 화면을 전체 화면으로 띄우고, 화면 안의 조작은 가짜 흐름으로 바뀐다.
 * debug 런처의 별도 Activity가 띄운다. 앱 내비게이션과 연결하지 않는다.
 * [extraGroups]는 이 모듈 밖(app debug)에서 만든 묶음이고, 이 모듈의 프로토타입 묶음 뒤에 붙인다.
 */
@Composable
fun PrototypeGallery(
    onClose: () -> Unit,
    extraGroups: List<PrototypeGroup> = emptyList(),
) {
    val groups = remember(extraGroups) { prototypeCatalog + extraGroups }
    // 화면을 돌려도 보던 상태를 유지한다. -1은 목록이다.
    var group by rememberSaveable { mutableIntStateOf(-1) }
    var screen by rememberSaveable { mutableIntStateOf(-1) }
    var state by rememberSaveable { mutableIntStateOf(-1) }
    val selected =
        groups
            .getOrNull(group)
            ?.screens
            ?.getOrNull(screen)
            ?.states
            ?.getOrNull(state)
    if (selected != null) {
        val back = { state = -1 }
        BackHandler(onBack = back)
        selected.content(back)
        return
    }
    GalleryList(
        groups = groups,
        onClose = onClose,
        onOpen = { g, s, st ->
            group = g
            screen = s
            state = st
        },
    )
}

@Composable
private fun GalleryList(
    groups: List<PrototypeGroup>,
    onClose: () -> Unit,
    onOpen: (group: Int, screen: Int, state: Int) -> Unit,
) {
    val colors = LearnRunTheme.colors
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(colors.screen)
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState()),
    ) {
        LearnRunTopBar(
            title = stringResource(R.string.prototype_gallery_title),
            eyebrow = stringResource(R.string.prototype_gallery_eyebrow),
            onBack = onClose,
            backContentDescription = stringResource(R.string.prototype_gallery_close),
            modifier = Modifier.padding(top = LearnRunTheme.spacing.lg),
        )
        Column(
            modifier = Modifier.padding(LearnRunTheme.spacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.section),
        ) {
            groups.forEachIndexed { g, prototypeGroup ->
                Text(
                    text = stringResource(prototypeGroup.title),
                    style = LearnRunTheme.typography.headline,
                    color = colors.textPrimary,
                    modifier = Modifier.padding(top = LearnRunTheme.spacing.sm).semantics { heading() },
                )
                prototypeGroup.screens.forEachIndexed { s, prototypeScreen ->
                    LearnRunCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(prototypeScreen.title), style = LearnRunTheme.typography.title, color = colors.textPrimary)
                        if (prototypeScreen.figmaNodes.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.prototype_gallery_figma, prototypeScreen.figmaNodes.joinToString(" · ")),
                                style = LearnRunTheme.typography.caption,
                                color = colors.textSecondary,
                                modifier = Modifier.padding(top = LearnRunTheme.spacing.xxs, bottom = LearnRunTheme.spacing.xs),
                            )
                        }
                        prototypeScreen.states.forEachIndexed { st, prototypeState ->
                            Text(
                                text = prototypeState.name,
                                style = LearnRunTheme.typography.label,
                                color = colors.primaryText,
                                textAlign = TextAlign.Start,
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = LearnRunTheme.sizes.touchTarget)
                                        .clickable(role = Role.Button) { onOpen(g, s, st) }
                                        .wrapContentHeight(Alignment.CenterVertically),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Preview(name = "목록", heightDp = 900)
@Composable
private fun PrototypeGalleryPreview() {
    LearnRunTheme { PrototypeGallery(onClose = {}) }
}
