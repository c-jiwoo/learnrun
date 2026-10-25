package com.learnrun.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.learnrun.wear.connection.WearStatusPublisher
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class WearMainActivity : ComponentActivity() {
    private val statusPublisher by lazy { WearStatusPublisher(this) }

    // phone 설정의 "워치에서 권한 허용"이 이 화면을 연다. 결과는 바로 phone에 올린다.
    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { statusPublisher.publish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && !statusPublisher.hasExercisePermission()) {
            permissionRequest.launch(WearStatusPublisher.EXERCISE_PERMISSIONS.toTypedArray())
        }
        setContent {
            // 워치 화면은 013에서 붙인다.
            MaterialTheme {
                AppScaffold {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(text = getString(R.string.app_name))
                    }
                }
            }
        }
    }

    // OS 설정에서 권한을 바꾸고 돌아올 수 있어 화면 복귀마다 다시 올린다.
    override fun onResume() {
        super.onResume()
        statusPublisher.publish()
    }
}
