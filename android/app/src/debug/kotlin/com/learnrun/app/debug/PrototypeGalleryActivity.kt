package com.learnrun.app.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.tracking.settings.VoiceGuidanceSettings
import com.learnrun.prototype.PrototypeGallery
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

// debug 매니페스트에만 등록한 별도 런처 항목. spec 구현 전 화면과 실제 feature 화면을 상태별로 띄워 본다. main의 LearnRunNavHost는 건드리지 않는다.
// 음성 안내 설정은 앱과 같은 파일을 쓰므로 DataStore를 둘 만들지 않게 Hilt 싱글턴을 받는다.
@AndroidEntryPoint
class PrototypeGalleryActivity : ComponentActivity() {
    @Inject lateinit var voiceGuidance: VoiceGuidanceSettings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val realScreens = realScreenGroups(voiceGuidance)
        setContent {
            LearnRunTheme {
                PrototypeGallery(onClose = ::finish, extraGroups = realScreens)
            }
        }
    }
}
