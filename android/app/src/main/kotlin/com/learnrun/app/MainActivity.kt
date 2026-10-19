package com.learnrun.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.learnrun.app.navigation.LearnRunNavHost
import com.learnrun.core.designsystem.theme.LearnRunTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LearnRunTheme {
                // 측정 기록 조회(003·004)가 붙기 전이라 잠긴 스테이지 홈으로 시작한다.
                LearnRunNavHost(hasValidMeasurement = false)
            }
        }
    }
}
