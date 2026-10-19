package com.learnrun.app.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.learnrun.app.AppFeatureFlags
import com.learnrun.app.R
import com.learnrun.app.settings.SettingsItem
import com.learnrun.app.settings.SettingsScreen
import com.learnrun.app.settings.visibleSettingsItems
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.feature.foundation.battery.BatteryGuideRoute
import com.learnrun.feature.foundation.permission.PermissionFlowRoute
import com.learnrun.feature.foundation.permission.PermissionSettingsRoute

// 화면 이동은 모두 여기 route로 한다. feature 모듈은 서로를 모르고 콜백만 받는다.
object LearnRunRoutes {
    const val STAGE = "stage"
    const val RECORDS = "records"
    const val SETTINGS = "settings"
    const val FRIENDS = "friends"

    // 온보딩(002) 다음 권한 설명 → 배터리 안내(US3) → 005 측정 모드 시작 화면 순서다(FR-006).
    const val PERMISSION = "permission"
    const val BATTERY_GUIDE = "battery-guide"
    const val RUN_START = "run-start"

    fun settingsItem(item: SettingsItem) = "$SETTINGS/${item.routeSegment}"
}

// FR-026 하단 탭. MVP1은 앞의 세 개, 친구(014)는 MVP2 플래그로 연다.
enum class TopLevelDestination(
    val route: String,
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
    val mvp2: Boolean = false,
) {
    STAGE(LearnRunRoutes.STAGE, R.string.tab_stage, R.drawable.ic_tab_stage),
    RECORDS(LearnRunRoutes.RECORDS, R.string.tab_records, R.drawable.ic_tab_records),
    SETTINGS(LearnRunRoutes.SETTINGS, R.string.tab_settings, R.drawable.ic_tab_settings),
    FRIENDS(LearnRunRoutes.FRIENDS, R.string.tab_friends, R.drawable.ic_tab_friends, mvp2 = true),
}

fun visibleTopLevelDestinations(flags: AppFeatureFlags): List<TopLevelDestination> =
    TopLevelDestination.entries.filter { !it.mvp2 || flags.friendsEnabled }

object NavigationTestTags {
    const val BOTTOM_TAB = "bottom_tab_label"
    const val STAGE_LOCKED = "stage_locked"
    const val STAGE_HOME = "stage_home"
    const val RECORDS_HOME = "records_home"
    const val FRIENDS_HOME = "friends_home"
    const val PLACEHOLDER = "destination_placeholder"

    fun tab(destination: TopLevelDestination) = "bottom_tab_${destination.name}"
}

// hasValidMeasurement: 첫 유효 측정 여부(003 FR-016). 지금은 호출하는 쪽이 넘기고, 004 StageRepository가 생기면 거기서 받는다.
// permissionStateProvider: Hilt 그래프의 port. 없으면(화면 뼈대 테스트) 권한 화면 대신 자리 표시 화면을 그린다.
@Composable
fun LearnRunNavHost(
    hasValidMeasurement: Boolean,
    modifier: Modifier = Modifier,
    permissionStateProvider: PermissionStateProvider? = null,
    featureFlags: AppFeatureFlags = AppFeatureFlags(),
    navController: NavHostController = rememberNavController(),
) {
    val tabs = visibleTopLevelDestinations(featureFlags)
    Scaffold(
        modifier = modifier,
        bottomBar = { LearnRunBottomBar(tabs = tabs, navController = navController) },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = LearnRunRoutes.STAGE,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(LearnRunRoutes.STAGE) {
                if (hasValidMeasurement) {
                    DestinationPlaceholder(title = stringResource(R.string.stage_home_title), tag = NavigationTestTags.STAGE_HOME)
                } else {
                    LockedStageHome()
                }
            }
            composable(LearnRunRoutes.RECORDS) {
                DestinationPlaceholder(title = stringResource(R.string.records_home_title), tag = NavigationTestTags.RECORDS_HOME)
            }
            composable(LearnRunRoutes.SETTINGS) {
                SettingsScreen(
                    featureFlags = featureFlags,
                    onItemClick = { item -> navController.navigate(LearnRunRoutes.settingsItem(item)) },
                )
            }
            if (featureFlags.friendsEnabled) {
                composable(LearnRunRoutes.FRIENDS) {
                    DestinationPlaceholder(title = stringResource(R.string.friends_home_title), tag = NavigationTestTags.FRIENDS_HOME)
                }
            }
            composable(LearnRunRoutes.PERMISSION) {
                if (permissionStateProvider != null) {
                    PermissionFlowRoute(
                        provider = permissionStateProvider,
                        onFinished = {
                            navController.navigate(LearnRunRoutes.BATTERY_GUIDE) {
                                popUpTo(LearnRunRoutes.PERMISSION) { inclusive = true }
                            }
                        },
                    )
                } else {
                    DestinationPlaceholder(title = stringResource(R.string.settings_item_permission))
                }
            }
            composable(LearnRunRoutes.BATTERY_GUIDE) {
                if (permissionStateProvider != null) {
                    BatteryGuideRoute(
                        provider = permissionStateProvider,
                        onFinished = {
                            navController.navigate(LearnRunRoutes.RUN_START) {
                                popUpTo(LearnRunRoutes.BATTERY_GUIDE) { inclusive = true }
                            }
                        },
                    )
                } else {
                    DestinationPlaceholder(title = stringResource(R.string.settings_item_battery))
                }
            }
            // 005가 측정 모드 시작 화면(첫 측정 안내 카드)을 만든다.
            composable(LearnRunRoutes.RUN_START) {
                DestinationPlaceholder(title = stringResource(R.string.run_start_title))
            }
            visibleSettingsItems(featureFlags).forEach { item ->
                composable(LearnRunRoutes.settingsItem(item)) {
                    when {
                        permissionStateProvider == null -> {
                            DestinationPlaceholder(title = stringResource(item.title))
                        }

                        // 권한 상태 안의 "기록이 끊겨요"도 설정 목록의 같은 항목 route로 보낸다.
                        item == SettingsItem.PERMISSION -> {
                            PermissionSettingsRoute(
                                provider = permissionStateProvider,
                                onOpenBatteryGuide = { navController.navigate(LearnRunRoutes.settingsItem(SettingsItem.BATTERY)) },
                            )
                        }

                        // 설정에서 다시 연 배터리 안내는 끝나면 이전 화면으로 돌아간다(FR-011).
                        item == SettingsItem.BATTERY -> {
                            BatteryGuideRoute(provider = permissionStateProvider, onFinished = { navController.popBackStack() })
                        }

                        else -> {
                            DestinationPlaceholder(title = stringResource(item.title))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LearnRunBottomBar(
    tabs: List<TopLevelDestination>,
    navController: NavHostController,
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    NavigationBar {
        tabs.forEach { tab ->
            // 설정 하위 화면(settings/xxx)에 있어도 설정 탭을 선택 상태로 둔다.
            val selected =
                currentDestination?.hierarchy?.any { destination ->
                    val route = destination.route ?: return@any false
                    route == tab.route || route.startsWith("${tab.route}/")
                } == true
            NavigationBarItem(
                selected = selected,
                onClick = {
                    navController.navigate(tab.route) {
                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                icon = { Icon(painter = painterResource(tab.icon), contentDescription = null) },
                label = { Text(text = stringResource(tab.label), modifier = Modifier.testTag(NavigationTestTags.BOTTOM_TAB)) },
                modifier = Modifier.testTag(NavigationTestTags.tab(tab)),
            )
        }
    }
}

@Composable
private fun LockedStageHome(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(24.dp).testTag(NavigationTestTags.STAGE_LOCKED),
        verticalArrangement = Arrangement.spacedBy(12.dp, alignment = Alignment.CenterVertically),
    ) {
        Text(text = stringResource(R.string.stage_locked_title), style = MaterialTheme.typography.headlineSmall)
        Text(
            text = stringResource(R.string.stage_locked_message),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// 담당 feature가 화면을 만들기 전까지 쓰는 자리 표시 화면.
@Composable
private fun DestinationPlaceholder(
    title: String,
    modifier: Modifier = Modifier,
    tag: String = NavigationTestTags.PLACEHOLDER,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(24.dp).testTag(tag),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text = title, style = MaterialTheme.typography.headlineMedium)
        Text(
            text = stringResource(R.string.destination_placeholder_message),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
