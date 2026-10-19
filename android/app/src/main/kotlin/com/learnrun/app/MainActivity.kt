package com.learnrun.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.app.foundation.AccountDestination
import com.learnrun.app.foundation.FoundationDependencies
import com.learnrun.app.foundation.SessionGateViewModel
import com.learnrun.app.foundation.SignupDestination
import com.learnrun.app.navigation.LearnRunNavHost
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.port.PermissionStateProvider
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var foundation: FoundationDependencies

    @Inject
    lateinit var permissionStateProvider: PermissionStateProvider

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LearnRunTheme {
                val gate: SessionGateViewModel = hiltViewModel()
                val signedIn by gate.signedIn.collectAsStateWithLifecycle()
                // 저장된 세션을 확인하기 전에는 아무것도 그리지 않는다. 로그인 화면이 잠깐 보였다가 사라지지 않게 한다.
                signedIn?.let { isSignedIn ->
                    // 측정 기록 조회(003·004)가 붙기 전이라 잠긴 스테이지 홈으로 시작한다.
                    LearnRunNavHost(
                        hasValidMeasurement = false,
                        signedIn = isSignedIn,
                        signupScreen = { onFinished -> SignupDestination(foundation, onFinished) },
                        accountScreen = { item -> AccountDestination(foundation, item) },
                        permissionStateProvider = permissionStateProvider,
                    )
                }
            }
        }
    }
}
