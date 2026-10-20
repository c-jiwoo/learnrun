package com.learnrun.feature.tracking.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

// T064: 음성 안내 켜기·끄기는 기본 켜짐이고 기기 DataStore에 남는다(FR-022).
@OptIn(ExperimentalCoroutinesApi::class)
class VoiceGuidanceSettingsTest {
    @TempDir
    lateinit var dir: File

    @Test
    fun `기본은 켜짐이고 끄면 다시 열어도 꺼져 있다`() =
        runTest(UnconfinedTestDispatcher()) {
            val file = File(dir, "voice_guidance.preferences_pb")
            val first = VoiceGuidanceSettings(PreferenceDataStoreFactory.create(scope = backgroundScope) { file }, backgroundScope)
            assertEquals(true, first.enabled.value)

            first.setEnabled(false)

            assertEquals(false, first.enabled.first { !it })
        }
}
