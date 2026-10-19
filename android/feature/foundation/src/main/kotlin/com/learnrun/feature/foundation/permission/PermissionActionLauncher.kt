package com.learnrun.feature.foundation.permission

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.learnrun.core.domain.model.PermissionAction

/** domain의 [PermissionAction]을 OS 요청·설정 화면으로 실행하는 UI adapter. 테스트는 가짜 구현을 넣는다. */
fun interface PermissionActionLauncher {
    fun launch(action: PermissionAction)
}

/** 결과는 (실행한 action, 다시 물을 수 있는지)로 돌려준다. 설정 화면 복귀는 null이다. */
typealias PermissionActionResult = (PermissionAction, Boolean?) -> Unit

@Composable
fun rememberPermissionActionLauncher(onResult: PermissionActionResult): PermissionActionLauncher {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val currentOnResult by rememberUpdatedState(onResult)
    // 요청 중 화면이 다시 만들어져도 어떤 요청이었는지 알도록 저장한다.
    var pending by rememberSaveable { mutableStateOf<PermissionAction?>(null) }

    val permissions =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            val action = pending ?: return@rememberLauncherForActivityResult
            pending = null
            // 위치는 정확·대략 중 하나만 허용해도 된다.
            val granted = results.values.any { it }
            // 거절 뒤 rationale이 false면 OS가 더 묻지 않는다("다시 묻지 않음").
            val canAskAgain = granted || activity?.let { a -> results.keys.any(a::shouldShowRequestPermissionRationale) } ?: true
            currentOnResult(action, canAskAgain)
        }
    val settings =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            currentOnResult(PermissionAction.OpenAppSettings, null)
        }

    return remember(permissions, settings, context) {
        PermissionActionLauncher { action ->
            when (action) {
                PermissionAction.OpenAppSettings -> {
                    settings.launch(appSettingsIntent(context))
                }

                // 배터리 안내는 화면 이동이라 route가 맡는다.
                PermissionAction.ShowBatteryGuide -> {
                    Unit
                }

                else -> {
                    val requested = permissionsFor(action)
                    if (requested.isEmpty()) {
                        currentOnResult(action, null)
                    } else {
                        pending = action
                        permissions.launch(requested)
                    }
                }
            }
        }
    }
}

// API 30 이상에서 백그라운드 위치를 요청하면 OS가 설정 화면을 연다.
internal fun permissionsFor(action: PermissionAction): Array<String> =
    when (action) {
        PermissionAction.RequestForegroundLocation -> {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        }

        PermissionAction.ExplainBackgroundLocation -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION) else emptyArray()
        }

        PermissionAction.RequestActivity -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) arrayOf(Manifest.permission.ACTIVITY_RECOGNITION) else emptyArray()
        }

        PermissionAction.RequestNotification -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()
        }

        PermissionAction.OpenAppSettings, PermissionAction.ShowBatteryGuide -> {
            emptyArray()
        }
    }

private fun appSettingsIntent(context: Context): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
