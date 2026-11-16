package com.learnrun.feature.foundation.permission

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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

// 요청에서 결과까지 이보다 짧으면 OS 창이 뜨지 않은 것으로 본다.
private const val DIALOG_MIN_MS = 500L

@Composable
fun rememberPermissionActionLauncher(onResult: PermissionActionResult): PermissionActionLauncher {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val currentOnResult by rememberUpdatedState(onResult)
    // 요청 중 화면이 다시 만들어져도 어떤 요청이었는지 알도록 저장한다.
    var pending by rememberSaveable { mutableStateOf<PermissionAction?>(null) }

    // 요청 전에 rationale이 있었는지와 요청을 보낸 시각. "다시 묻지 않음" 판정에 쓴다.
    var rationaleBefore by rememberSaveable { mutableStateOf(false) }
    var requestedAtMs by rememberSaveable { mutableLongStateOf(0L) }

    val permissions =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            val action = pending ?: return@rememberLauncherForActivityResult
            pending = null
            currentOnResult(
                action,
                canAskAgainAfter(
                    results = results,
                    shouldShowRationale = activity?.let { it::shouldShowRequestPermissionRationale },
                    rationaleBefore = rationaleBefore,
                    // OS가 더 묻지 않으면 창 없이 곧바로 거절이 온다. 사람이 창을 보고 닫는 데는 이보다 오래 걸린다.
                    dialogShown = SystemClock.elapsedRealtime() - requestedAtMs >= DIALOG_MIN_MS,
                ),
            )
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
                        rationaleBefore = activity?.let { a -> requested.any(a::shouldShowRequestPermissionRationale) } ?: false
                        requestedAtMs = SystemClock.elapsedRealtime()
                        permissions.launch(requested)
                    }
                }
            }
        }
    }
}

/**
 * 요청 결과로 OS가 다시 물을 수 있는지 정한다(FR-010). 위치는 정확·대략 중 하나만 허용해도 된다.
 * 결과가 비면 요청이 취소된 것이라 null로 두고 기존 값을 쓴다.
 * Activity가 없어 rationale을 못 보면([shouldShowRationale]이 null) 다시 물을 수 있다고 본다.
 * 거절 뒤 rationale이 없다고 바로 "다시 묻지 않음"은 아니다. 처음 요청 창을 바깥을 눌러 닫아도 rationale이 없다.
 * 그래서 OS 창이 뜨지 않고 바로 거절이 왔거나([dialogShown]이 false), 전에 거절해 rationale이 있던 권한을 다시 거절했을 때만 막혔다고 본다.
 */
internal fun canAskAgainAfter(
    results: Map<String, Boolean>,
    shouldShowRationale: ((String) -> Boolean)?,
    rationaleBefore: Boolean,
    dialogShown: Boolean,
): Boolean? =
    when {
        results.isEmpty() -> null
        results.values.any { it } -> true
        shouldShowRationale == null -> true
        results.keys.any(shouldShowRationale) -> true
        !dialogShown -> false
        else -> !rationaleBefore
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
