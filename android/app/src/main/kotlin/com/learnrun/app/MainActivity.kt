package com.learnrun.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.learnrun.app.navigation.LearnRunNavHost
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.feature.foundation.consent.ConsentSettingsRoute
import com.learnrun.feature.foundation.consent.ReconsentGate
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var consents: ConsentRepository

    @Inject
    lateinit var sync: SyncCoordinator

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LearnRunTheme {
                // 동의 문구가 바뀌었으면 재동의부터 묻는다(FR-015). 거절해도 아래 화면으로 넘어간다.
                ReconsentGate(consents = consents, sync = sync) {
                    // 측정 기록 조회(003·004)가 붙기 전이라 잠긴 스테이지 홈으로 시작한다.
                    LearnRunNavHost(
                        hasValidMeasurement = false,
                        consentSettings = { ConsentSettingsRoute(consents = consents, sync = sync) },
                    )
                }
            }
        }
    }
}
