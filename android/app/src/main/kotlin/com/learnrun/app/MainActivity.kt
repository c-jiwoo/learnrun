package com.learnrun.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.app.foundation.AccountDestination
import com.learnrun.app.foundation.FoundationDependencies
import com.learnrun.app.foundation.SessionGateViewModel
import com.learnrun.app.foundation.SignupDestination
import com.learnrun.app.navigation.LearnRunNavHost
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.AssessmentRepository
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.feature.foundation.consent.ConsentSettingsRoute
import com.learnrun.feature.foundation.consent.ReconsentGate
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var foundation: FoundationDependencies

    @Inject
    lateinit var permissionStateProvider: PermissionStateProvider

    @Inject
    lateinit var consents: ConsentRepository

    @Inject
    lateinit var assessment: AssessmentRepository

    @Inject
    lateinit var stages: StageRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LearnRunTheme {
                val gate: SessionGateViewModel = hiltViewModel()
                val signedIn by gate.signedIn.collectAsStateWithLifecycle()
                val userId by gate.userId.collectAsStateWithLifecycle()
                // 첫 사다리를 고르기 전(StageState 없음)에는 스테이지 홈을 잠근다(003 FR-016).
                val stage by stages.observe().collectAsStateWithLifecycle(initialValue = null)
                val hasStage = stage != null
                // 로그인 전후로 재동의 게이트 안팎을 옮겨도 NavHost 상태(가입 직후 온보딩 이동 등)가 그대로 남게 movableContent로 둔다.
                val navHost =
                    remember {
                        movableContentOf { isSignedIn: Boolean, unlocked: Boolean ->
                            LearnRunNavHost(
                                hasValidMeasurement = unlocked,
                                signedIn = isSignedIn,
                                signupScreen = { onFinished -> SignupDestination(foundation, onFinished) },
                                accountScreen = { item -> AccountDestination(foundation, item) },
                                permissionStateProvider = permissionStateProvider,
                                consentSettings = { ConsentSettingsRoute(consents = consents, sync = foundation.sync) },
                                assessment = assessment,
                                stages = stages,
                            )
                        }
                    }
                // 저장된 세션을 확인하기 전에는 아무것도 그리지 않는다. 로그인 화면이 잠깐 보였다가 사라지지 않게 한다.
                signedIn?.let { isSignedIn ->
                    val account = userId
                    if (isSignedIn && account != null) {
                        // 동의 기록은 계정 DB에 있어 로그인한 뒤에만 묻는다. 문구가 바뀌었으면 재동의부터 묻고, 거절해도 넘어간다(FR-015).
                        ReconsentGate(userId = account, consents = consents, sync = foundation.sync) { navHost(true, hasStage) }
                    } else {
                        navHost(isSignedIn, hasStage)
                    }
                }
            }
        }
    }
}
