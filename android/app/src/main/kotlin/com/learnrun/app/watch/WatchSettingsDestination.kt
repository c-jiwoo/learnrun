package com.learnrun.app.watch

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.learnrun.core.data.health.HealthConnectPermissionStore
import com.learnrun.core.data.watch.PhoneWatchConnection
import com.learnrun.core.data.watch.WatchRemoteLauncher
import com.learnrun.feature.foundation.watch.WatchSettingsAction
import com.learnrun.feature.foundation.watch.WatchSettingsController
import com.learnrun.feature.foundation.watch.WatchSettingsRoute
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 설정 "워치" 화면이 쓰는 의존성. feature가 core:data를 직접 보지 않게 app에서 묶는다. */
class WatchSettingsDependencies
    @Inject
    constructor(
        val controller: WatchSettingsController,
        val connection: PhoneWatchConnection,
        val healthConnect: HealthConnectPermissionStore,
        val remote: WatchRemoteLauncher,
    )

/**
 * 설정 > 워치(013 T012). 워치 앱 설치·권한은 워치 화면을 열고, Health Connect는 권한 요청·설정 화면을 연다.
 * 워치에 보내지 못하면 설치는 phone Play 스토어로 대신한다. 다른 화면에서 돌아오면 Route가 상태를 다시 읽는다.
 */
@Composable
fun WatchSettingsDestination(
    dependencies: WatchSettingsDependencies,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val healthConnectRequest =
        rememberLauncherForActivityResult(HealthConnectPermissionStore.requestContract()) {
            scope.launch { dependencies.controller.refresh() }
        }

    fun activeNodeId(): String? =
        dependencies.connection.currentState.watch
            ?.nodeId
    WatchSettingsRoute(
        controller = dependencies.controller,
        onBack = onBack,
        onPlatformAction = { action ->
            when (action) {
                WatchSettingsAction.InstallWatchApp -> {
                    scope.launch {
                        if (!dependencies.remote.openStore(activeNodeId())) {
                            context.startActivitySafely(WatchRemoteLauncher.storeIntent(context.packageName))
                        }
                    }
                }

                WatchSettingsAction.RequestWatchPermission -> {
                    scope.launch { dependencies.remote.openApp(activeNodeId()) }
                }

                WatchSettingsAction.RequestHealthConnect -> {
                    try {
                        healthConnectRequest.launch(HealthConnectPermissionStore.REQUESTED)
                    } catch (_: ActivityNotFoundException) {
                        context.startActivitySafely(HealthConnectPermissionStore.settingsIntent(available = false))
                    }
                }

                WatchSettingsAction.OpenHealthConnectSettings -> {
                    val available =
                        dependencies.healthConnect
                            .observe()
                            .value.available
                    context.startActivitySafely(HealthConnectPermissionStore.settingsIntent(available))
                }

                // 뒤로·연결·해제·다시 확인은 Route가 처리한다.
                WatchSettingsAction.Back, WatchSettingsAction.Connect, WatchSettingsAction.Disconnect, WatchSettingsAction.Reconnect -> {
                    Unit
                }
            }
        },
    )
}

// Play 스토어가 없는 기기처럼 받을 화면이 없으면 아무것도 하지 않는다.
private fun Context.startActivitySafely(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Unit
    }
}
