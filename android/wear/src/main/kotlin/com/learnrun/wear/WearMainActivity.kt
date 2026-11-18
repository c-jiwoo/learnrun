package com.learnrun.wear

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.MaterialTheme
import com.learnrun.wear.connection.WearStatusPublisher
import com.learnrun.wear.connection.WearWatchRuntime
import com.learnrun.wear.run.WearRunUiState
import com.learnrun.wear.ui.WearExercisePermissionScreen
import com.learnrun.wear.ui.WearExercisePermissionSettingsScreen
import com.learnrun.wear.ui.WearRunAction
import com.learnrun.wear.ui.WearRunScreen
import com.learnrun.wear.ui.offerExerciseSettings
import com.learnrun.wear.ui.requestExerciseOnLaunch
import com.learnrun.wear.ui.showExercisePermission
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class WearMainActivity : ComponentActivity() {
    private val statusPublisher get() = (application as WearApplication).statusPublisher
    private var exerciseGranted by mutableStateOf(false)
    private var exerciseSettingsOffered by mutableStateOf(false)
    private var exerciseRequestByUser = false

    // phone 설정의 "워치에서 권한 허용"이 이 화면을 연다. 결과는 바로 phone에 올린다.
    // 묻는 중에 딥링크가 또 와도 대화상자를 겹쳐 띄우지 않는다. 저장하지 않아 화면을 다시 만들면 false로 시작한다.
    private var permissionPending = false
    private var permissionRetried = false
    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            permissionPending = false
            exerciseGranted = statusPublisher.hasExercisePermission()
            exerciseSettingsOffered = offerExerciseSettings(exerciseRequestByUser, exerciseGranted, result)
            exerciseRequestByUser = false
            statusPublisher.publish()
            // 다시 들어오면서 요청이 취소돼(빈 결과) 대화상자를 못 봤고 마지막 요청이 권한 딥링크면 한 번만 다시 묻는다.
            if (result.isEmpty() && !permissionRetried && !exerciseGranted && intent?.isPermissionDeepLink() == true) {
                permissionRetried = true
                launchExercisePermission()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        exerciseGranted = statusPublisher.hasExercisePermission()
        if (savedInstanceState != null) {
            exerciseSettingsOffered = savedInstanceState.getBoolean(KEY_EXERCISE_SETTINGS_OFFERED)
            exerciseRequestByUser = savedInstanceState.getBoolean(KEY_EXERCISE_REQUEST_BY_USER)
        }
        // 그냥 열었을 때는 권한 안내 화면(이유 + 허용)을 먼저 보이고, 휴대폰이 권한 딥링크로 열었을 때만 바로 묻는다(S15P31E104-599, QA 5차 F56).
        if (requestExerciseOnLaunch(
                savedInstanceState == null,
                statusPublisher.hasExercisePermission(),
                intent?.isPermissionDeepLink() == true,
            )
        ) {
            launchExercisePermission()
        }
        setContent {
            MaterialTheme {
                AppScaffold {
                    val phoneWatch by WearWatchRuntime
                        .get(this@WearMainActivity)
                        .phoneWatchDisplay.state
                        .collectAsState()
                    val failure by WearWatchRuntime
                        .get(this@WearMainActivity)
                        .phoneWatchDisplay.failure
                        .collectAsState()
                    val displayed = failure?.let { WearRunUiState.StartFailed(it) } ?: phoneWatch ?: WearRunUiState.Idle
                    if (exerciseSettingsOffered && !exerciseGranted) {
                        WearExercisePermissionSettingsScreen(
                            onOpenSettings = {
                                exerciseSettingsOffered = false
                                startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
                                )
                            },
                            onDismiss = { exerciseSettingsOffered = false },
                        )
                    } else if (showExercisePermission(displayed, exerciseGranted)) {
                        WearExercisePermissionScreen(onAllow = ::requestExercisePermission)
                    } else {
                        WearRunScreen(state = displayed, onAction = ::onAction)
                    }
                }
            }
        }
    }

    private fun onAction(action: WearRunAction) {
        when (action) {
            WearRunAction.DismissStartFailure -> WearWatchRuntime.get(this).phoneWatchDisplay.clearFailure()
        }
    }

    private fun requestExercisePermission() {
        exerciseRequestByUser = true
        launchExercisePermission()
    }

    // singleTask라 이미 떠 있으면 새 화면 대신 여기로 온다. 권한 딥링크면 빠진 권한을 다시 묻는다.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.isPermissionDeepLink() && !statusPublisher.hasExercisePermission()) {
            permissionRetried = false
            launchExercisePermission()
        }
    }

    private fun launchExercisePermission() {
        if (permissionPending) return
        permissionPending = true
        permissionRequest.launch(WearStatusPublisher.EXERCISE_PERMISSIONS.toTypedArray())
    }

    private fun Intent.isPermissionDeepLink(): Boolean =
        action == Intent.ACTION_VIEW && data?.scheme == DEEP_LINK_SCHEME && data?.host == DEEP_LINK_HOST

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_EXERCISE_SETTINGS_OFFERED, exerciseSettingsOffered)
        outState.putBoolean(KEY_EXERCISE_REQUEST_BY_USER, exerciseRequestByUser)
    }

    // OS 설정에서 권한을 바꾸고 돌아올 수 있어 화면 복귀마다 다시 올린다.
    override fun onResume() {
        WearWatchRuntime.get(this).onScreenVisible(true)
        super.onResume()
        exerciseGranted = statusPublisher.hasExercisePermission()
        if (exerciseGranted) exerciseSettingsOffered = false
        statusPublisher.publish()
    }

    override fun onPause() {
        WearWatchRuntime.get(this).onScreenVisible(false)
        super.onPause()
    }

    private companion object {
        const val KEY_EXERCISE_SETTINGS_OFFERED = "exercise_settings_offered"
        const val KEY_EXERCISE_REQUEST_BY_USER = "exercise_request_by_user"

        // AndroidManifest의 권한 딥링크(learnrun://watch/permission)와 같은 값.
        const val DEEP_LINK_SCHEME = "learnrun"
        const val DEEP_LINK_HOST = "watch"
    }
}
