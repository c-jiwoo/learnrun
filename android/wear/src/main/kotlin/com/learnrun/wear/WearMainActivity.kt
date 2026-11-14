package com.learnrun.wear

import android.Manifest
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.MaterialTheme
import com.learnrun.wear.connection.WearStatusPublisher
import com.learnrun.wear.connection.WearWatchRuntime
import com.learnrun.wear.run.WearRunController
import com.learnrun.wear.run.WearRunUiState
import com.learnrun.wear.ui.WearExercisePermissionScreen
import com.learnrun.wear.ui.WearExercisePermissionSettingsScreen
import com.learnrun.wear.ui.WearRunAction
import com.learnrun.wear.ui.WearRunScreen
import com.learnrun.wear.ui.offerExerciseSettings
import com.learnrun.wear.ui.requestExerciseOnLaunch
import com.learnrun.wear.ui.requiresExercisePermission
import com.learnrun.wear.ui.showExercisePermission
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

@AndroidEntryPoint
class WearMainActivity : ComponentActivity() {
    private val statusPublisher get() = (application as WearApplication).statusPublisher
    private val runController: WearRunController by lazy { WearWatchRuntime.get(this).runController }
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

    // 워치만 준비 화면의 "위치 권한 허용"이 묻는다. 거절해 다시 묻지 못하게 되면 다음 누름부터 앱 설정을 연다.
    // 허용하면 화면 복귀(onResume)의 refresh가 GPS 준비를 띄운다.
    // rationale은 처음 거절하면 true, 두 번째 거절하면 false가 되고, 대화상자를 닫기만 하면 그대로다(API 30+).
    // 요청 전후 rationale이 모두 false면 처음 닫은 건지 이미 막힌 건지 몰라서 두 번 이어질 때 막힌 것으로 본다.
    private var locationBlocked = false
    private var locationRationaleBefore = false
    private var locationSilentDenials = 0
    private val locationRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            // 빈 결과는 요청이 중간에 끊긴 경우라 판정하지 않는다.
            if (result.isEmpty() || WearStatusPublisher.hasLocationPermission(this)) return@registerForActivityResult
            val rationale = shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)
            if (locationRationaleBefore || rationale) {
                locationSilentDenials = 0
                locationBlocked = locationRationaleBefore && !rationale
            } else {
                locationSilentDenials++
                locationBlocked = locationSilentDenials >= 2
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        exerciseGranted = statusPublisher.hasExercisePermission()
        if (savedInstanceState != null) {
            exerciseSettingsOffered = savedInstanceState.getBoolean(KEY_EXERCISE_SETTINGS_OFFERED)
            exerciseRequestByUser = savedInstanceState.getBoolean(KEY_EXERCISE_REQUEST_BY_USER)
            locationBlocked = savedInstanceState.getBoolean(KEY_LOCATION_BLOCKED)
            locationSilentDenials = savedInstanceState.getInt(KEY_LOCATION_SILENT_DENIALS)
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
                    val state by runController.state.collectAsState()
                    val phoneWatch by WearWatchRuntime
                        .get(this@WearMainActivity)
                        .phoneWatchDisplay.state
                        .collectAsState()
                    val failure by WearWatchRuntime
                        .get(this@WearMainActivity)
                        .phoneWatchDisplay.failure
                        .collectAsState()
                    val displayed = failure?.let { WearRunUiState.StartFailed(it) } ?: phoneWatch ?: state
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
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                val runtime = WearWatchRuntime.get(this@WearMainActivity)
                runtime.preparationChanges.collect {
                    if (runtime.phoneWatchDisplay.state.value == null) runController.refresh()
                }
            }
        }
    }

    private fun onAction(action: WearRunAction) {
        // 화면 복귀 뒤 권한이 바뀌어도 기록을 보는 것만으로 측정을 재개하지 않는다.
        exerciseGranted = statusPublisher.hasExercisePermission()
        if (action.requiresExercisePermission() && !exerciseGranted) {
            requestExercisePermission()
            return
        }
        lifecycleScope.launch {
            when (action) {
                WearRunAction.Start -> runController.start()
                WearRunAction.AllowLocation -> requestLocation()
                WearRunAction.OpenLocationSettings -> startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                WearRunAction.RetryGps -> runController.retryPreparation()
                WearRunAction.Pause -> runController.pause()
                WearRunAction.Resume -> runController.resume()
                WearRunAction.Finish -> runController.finish()
                WearRunAction.Continue -> runController.recover(continueRun = true)
                WearRunAction.Discard -> runController.recover(continueRun = false)
                WearRunAction.DismissStartFailure -> WearWatchRuntime.get(this@WearMainActivity).phoneWatchDisplay.clearFailure()
            }
        }
    }

    private fun requestExercisePermission() {
        exerciseRequestByUser = true
        launchExercisePermission()
    }

    // singleTask라 이미 떠 있으면 새 화면 대신 여기로 온다. 권한 딥링크면 빠진 권한을 다시 묻는다.
    // 화면 상태는 이어서 불리는 onResume과 RESUMED 구독(preparationChanges)이 다시 계산한다.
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

    private fun requestLocation() {
        if (locationBlocked) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        } else {
            locationRationaleBefore = shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)
            locationRequest.launch(WearStatusPublisher.LOCATION_PERMISSIONS.toTypedArray())
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_EXERCISE_SETTINGS_OFFERED, exerciseSettingsOffered)
        outState.putBoolean(KEY_EXERCISE_REQUEST_BY_USER, exerciseRequestByUser)
        outState.putBoolean(KEY_LOCATION_BLOCKED, locationBlocked)
        outState.putInt(KEY_LOCATION_SILENT_DENIALS, locationSilentDenials)
    }

    // OS 설정에서 권한을 바꾸고 돌아올 수 있어 화면 복귀마다 다시 올린다. 준비값·보관 기록도 다시 읽는다.
    override fun onResume() {
        // RESUMED 구독(preparationChanges)의 refresh보다 먼저 알린다. 화면이 보일 때만 GPS 준비를 시작한다.
        WearWatchRuntime.get(this).onScreenVisible(true)
        super.onResume()
        exerciseGranted = statusPublisher.hasExercisePermission()
        if (exerciseGranted) exerciseSettingsOffered = false
        if (WearStatusPublisher.hasLocationPermission(this)) {
            locationBlocked = false
            locationSilentDenials = 0
        }
        statusPublisher.publish()
    }

    override fun onPause() {
        WearWatchRuntime.get(this).onScreenVisible(false)
        super.onPause()
    }

    private companion object {
        const val KEY_EXERCISE_SETTINGS_OFFERED = "exercise_settings_offered"
        const val KEY_EXERCISE_REQUEST_BY_USER = "exercise_request_by_user"
        const val KEY_LOCATION_BLOCKED = "location_blocked"
        const val KEY_LOCATION_SILENT_DENIALS = "location_silent_denials"

        // AndroidManifest의 권한 딥링크(learnrun://watch/permission)와 같은 값.
        const val DEEP_LINK_SCHEME = "learnrun"
        const val DEEP_LINK_HOST = "watch"
    }
}
