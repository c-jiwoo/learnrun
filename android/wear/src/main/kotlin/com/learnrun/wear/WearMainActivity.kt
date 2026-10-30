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
import androidx.lifecycle.lifecycleScope
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.MaterialTheme
import com.learnrun.wear.connection.WearStatusPublisher
import com.learnrun.wear.connection.WearWatchRuntime
import com.learnrun.wear.run.WearRunController
import com.learnrun.wear.ui.WearRunAction
import com.learnrun.wear.ui.WearRunScreen
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

@AndroidEntryPoint
class WearMainActivity : ComponentActivity() {
    private val statusPublisher get() = (application as WearApplication).statusPublisher
    private val runController: WearRunController by lazy { WearWatchRuntime.get(this).runController }

    // phone 설정의 "워치에서 권한 허용"이 이 화면을 연다. 결과는 바로 phone에 올린다.
    // 묻는 중에 딥링크가 또 와도 대화상자를 겹쳐 띄우지 않는다. 화면을 다시 만들면 저장하지 않고 false로 시작해
    // 결과가 오지 않아도 계속 막히지 않는다.
    private var permissionPending = false
    private var permissionRetried = false
    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            permissionPending = false
            statusPublisher.publish()
            // 다시 들어오면서 요청이 취소돼(빈 결과) 대화상자를 못 봤고 마지막 요청이 권한 딥링크면 한 번만 다시 묻는다.
            if (result.isEmpty() && !permissionRetried && intent?.isPermissionDeepLink() == true) {
                permissionRetried = true
                requestExercisePermissionIfNeeded()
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
        if (savedInstanceState != null) {
            locationBlocked = savedInstanceState.getBoolean(KEY_LOCATION_BLOCKED)
            locationSilentDenials = savedInstanceState.getInt(KEY_LOCATION_SILENT_DENIALS)
        }
        if (savedInstanceState == null) requestExercisePermissionIfNeeded()
        setContent {
            MaterialTheme {
                AppScaffold {
                    val state by runController.state.collectAsState()
                    val phoneWatch by WearWatchRuntime
                        .get(this@WearMainActivity)
                        .phoneWatchDisplay.state
                        .collectAsState()
                    WearRunScreen(state = phoneWatch ?: state, onAction = ::onAction)
                }
            }
        }
    }

    // singleTask라 이미 떠 있으면 새 화면 대신 여기로 온다. 권한 딥링크면 빠진 권한을 다시 묻는다.
    // 화면 상태는 이어서 불리는 onResume이 다시 계산한다.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.isPermissionDeepLink()) {
            permissionRetried = false
            requestExercisePermissionIfNeeded()
        }
    }

    private fun requestExercisePermissionIfNeeded() {
        if (permissionPending || statusPublisher.hasExercisePermission()) return
        permissionPending = true
        permissionRequest.launch(WearStatusPublisher.EXERCISE_PERMISSIONS.toTypedArray())
    }

    private fun Intent.isPermissionDeepLink(): Boolean =
        action == Intent.ACTION_VIEW && data?.scheme == DEEP_LINK_SCHEME && data?.host == DEEP_LINK_HOST

    private fun onAction(action: WearRunAction) {
        lifecycleScope.launch {
            when (action) {
                WearRunAction.Start -> runController.start()
                WearRunAction.AllowLocation -> requestLocation()
                WearRunAction.Pause -> runController.pause()
                WearRunAction.Resume -> runController.resume()
                WearRunAction.Finish -> runController.finish()
                WearRunAction.Continue -> runController.recover(continueRun = true)
                WearRunAction.Discard -> runController.recover(continueRun = false)
            }
        }
    }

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
        outState.putBoolean(KEY_LOCATION_BLOCKED, locationBlocked)
        outState.putInt(KEY_LOCATION_SILENT_DENIALS, locationSilentDenials)
    }

    // OS 설정에서 권한을 바꾸고 돌아올 수 있어 화면 복귀마다 다시 올린다. 준비값·보관 기록도 다시 읽는다.
    override fun onResume() {
        super.onResume()
        // 화면이 보이는 동안에만 위치 종류 foreground service를 띄울 수 있다. 앞서 못 띄운 종류를 다시 띄운다.
        WearWatchRuntime.get(this).onScreenVisible(true)
        if (WearStatusPublisher.hasLocationPermission(this)) {
            locationBlocked = false
            locationSilentDenials = 0
        }
        statusPublisher.publish()
        lifecycleScope.launch {
            if (WearWatchRuntime
                    .get(this@WearMainActivity)
                    .phoneWatchDisplay.state.value == null
            ) {
                runController.refresh()
            }
        }
    }

    override fun onPause() {
        WearWatchRuntime.get(this).onScreenVisible(false)
        super.onPause()
    }

    private companion object {
        const val KEY_LOCATION_BLOCKED = "location_blocked"
        const val KEY_LOCATION_SILENT_DENIALS = "location_silent_denials"

        // AndroidManifest의 권한 딥링크(learnrun://watch/permission)와 같은 값.
        const val DEEP_LINK_SCHEME = "learnrun"
        const val DEEP_LINK_HOST = "watch"
    }
}
