package com.learnrun.app.navigation

import androidx.compose.runtime.Composable

/**
 * 014 친구 화면(T039). Hilt 그래프가 필요해 MainActivity가 hiltViewModel로 만들어 넘긴다. 없으면(Hilt 없는 화면 뼈대 테스트) 친구 탭은 자리 표시
 * 화면이다.
 */
class FriendsScreens(
    val home: @Composable (onAddFriend: () -> Unit, onOpenSettings: () -> Unit) -> Unit,
    val add: @Composable (onBack: () -> Unit) -> Unit,
    val settings: @Composable (onBack: () -> Unit, onOpenBlocks: () -> Unit) -> Unit,
    val blocks: @Composable (onBack: () -> Unit) -> Unit,
)
