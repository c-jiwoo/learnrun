package com.learnrun.app.debug

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.learnrun.app.AppFeatureFlags
import com.learnrun.app.navigation.TopLevelDestination
import com.learnrun.app.navigation.visibleTopLevelDestinations
import com.learnrun.core.designsystem.component.LearnRunNavIsland
import com.learnrun.core.designsystem.component.LearnRunNavItem
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.stage.home.StageHomeChrome
import com.learnrun.prototype.PrototypeState
import com.learnrun.core.designsystem.R as DesignR

/**
 * 실제 화면을 앱과 같은 틀(Material Scaffold)에 띄운다. [tab]을 주면 앱 하단 바와 같은 항목의 메뉴 아일랜드를 그 탭을 고른 채로 붙인다.
 * 앱 하단 바(LearnRunBottomBar)는 NavController가 있어야 해서 그대로 쓰지 못하고 같은 항목·여백으로 다시 그린다.
 */
@Composable
internal fun AppFrame(
    tab: TopLevelDestination? = null,
    content: @Composable (Modifier) -> Unit,
) {
    // 앱과 같이 홈에서 스테이지 시트·전체 여정이 떠 있으면 메뉴를 뺀다(LearnRunNavHost의 하단 바 숨김과 같은 조건).
    val covered = tab == TopLevelDestination.STAGE && StageHomeChrome.coversBottomBar
    Scaffold(bottomBar = { if (tab != null && !covered) DebugNavIsland(tab) }) { padding ->
        content(Modifier.padding(padding))
    }
}

/** 갤러리 상태 하나. 화면은 [AppFrame]에 넣어 그린다. */
internal fun screenState(
    name: String,
    tab: TopLevelDestination? = null,
    content: @Composable (Modifier) -> Unit,
) = PrototypeState(name) { AppFrame(tab, content) }

@Composable
private fun DebugNavIsland(selected: TopLevelDestination) {
    val tabs = visibleTopLevelDestinations(AppFeatureFlags())
    LearnRunNavIsland(
        items = tabs.map { LearnRunNavItem(label = stringResource(it.label), icon = it.navIcon()) },
        selectedIndex = tabs.indexOf(selected),
        // 갤러리에서는 탭을 옮기지 않는다.
        onSelect = {},
        modifier =
            Modifier
                .navigationBarsPadding()
                .padding(horizontal = LearnRunTheme.spacing.xl)
                .padding(top = LearnRunTheme.spacing.sm, bottom = LearnRunTheme.spacing.xxl),
    )
}

// LearnRunNavHost의 하단 바와 같은 lucide 아이콘.
@DrawableRes
private fun TopLevelDestination.navIcon(): Int =
    when (this) {
        TopLevelDestination.STAGE -> DesignR.drawable.ic_lucide_house
        TopLevelDestination.RECORDS -> DesignR.drawable.ic_lucide_chart_column
        TopLevelDestination.SETTINGS -> DesignR.drawable.ic_lucide_settings
        TopLevelDestination.FRIENDS -> DesignR.drawable.ic_lucide_users
    }

/**
 * 이 상태 화면에서만 쓰는 ViewModel. 상태 화면을 닫으면 store를 비워 onCleared와 viewModelScope 취소가 일어난다.
 * 상태 없는 composable이 없어 ViewModel을 받는 화면(계정 화면)에만 쓴다.
 */
@Composable
internal inline fun <reified T : ViewModel> rememberScreenViewModel(noinline create: () -> T): T {
    val owner = remember { ScreenViewModelOwner() }
    DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
    return viewModel(viewModelStoreOwner = owner) { create() }
}

internal class ScreenViewModelOwner : ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
}

/**
 * 화면 안 상태로만 열리는 시트(예: 동의 철회 확인)를 보여 주려고, 첫 프레임 뒤 [testTag]가 붙은 노드의 클릭 동작을 한 번 부른다.
 * 노드를 못 찾으면 아무것도 하지 않는다.
 */
@Composable
internal fun ClickOnceByTag(testTag: String) {
    val view = LocalView.current
    LaunchedEffect(testTag) {
        withFrameNanos { }
        val owner = (view as? ViewRootForTest)?.semanticsOwner ?: return@LaunchedEffect
        owner
            .getAllSemanticsNodes(mergingEnabled = false)
            .firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == testTag }
            ?.config
            ?.getOrNull(SemanticsActions.OnClick)
            ?.action
            ?.invoke()
    }
}
