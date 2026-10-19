package com.learnrun.app.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.learnrun.core.designsystem.theme.LearnRunTheme

// debug 매니페스트에만 등록한 별도 런처 항목. main의 LearnRunNavHost는 건드리지 않는다.
class SampleInjectorActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LearnRunTheme {
                Surface {
                    SampleInjectorScreen(modifier = Modifier.safeDrawingPadding())
                }
            }
        }
    }
}
