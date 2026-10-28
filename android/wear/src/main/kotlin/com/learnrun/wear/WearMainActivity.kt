package com.learnrun.wear

import android.os.Bundle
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
    private val statusPublisher by lazy { WearStatusPublisher(this) }
    private val runController: WearRunController by lazy { WearWatchRuntime.get(this).runController }

    // phone 설정의 "워치에서 권한 허용"이 이 화면을 연다. 결과는 바로 phone에 올린다.
    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { statusPublisher.publish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && !statusPublisher.hasExercisePermission()) {
            permissionRequest.launch(WearStatusPublisher.EXERCISE_PERMISSIONS.toTypedArray())
        }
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

    private fun onAction(action: WearRunAction) {
        lifecycleScope.launch {
            when (action) {
                WearRunAction.Start -> runController.start()
                WearRunAction.Pause -> runController.pause()
                WearRunAction.Resume -> runController.resume()
                WearRunAction.Finish -> runController.finish()
                WearRunAction.Continue -> runController.recover(continueRun = true)
                WearRunAction.Discard -> runController.recover(continueRun = false)
            }
        }
    }

    // OS 설정에서 권한을 바꾸고 돌아올 수 있어 화면 복귀마다 다시 올린다. 준비값·보관 기록도 다시 읽는다.
    override fun onResume() {
        super.onResume()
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
}
