package com.learnrun.feature.tracking.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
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

    private val file get() = File(dir, "voice_guidance.preferences_pb")

    @Test
    fun `기본은 켜짐이고 끄면 같은 파일로 새로 열어도 꺼져 있다`() =
        runTest(UnconfinedTestDispatcher()) {
            // 같은 파일에 DataStore를 둘 동시에 열 수 없어 첫 인스턴스의 scope를 닫은 뒤 새로 연다(앱 재시작과 같다).
            val firstScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
            val first = VoiceGuidanceSettings(PreferenceDataStoreFactory.create(scope = firstScope) { file }, firstScope)
            assertEquals(true, first.awaitEnabled())
            assertEquals(true, first.enabled.value)

            first.setEnabled(false)
            assertEquals(false, first.enabled.first { !it })
            firstScope.cancel()

            val second = VoiceGuidanceSettings(PreferenceDataStoreFactory.create(scope = backgroundScope) { file }, backgroundScope)
            assertEquals(false, second.awaitEnabled())
            assertEquals(false, second.enabled.first { !it })
        }

    @Test
    fun `읽기 전에는 켜짐으로 답하지 않는다`() =
        runTest {
            val writerScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
            VoiceGuidanceSettings(PreferenceDataStoreFactory.create(scope = writerScope) { file }, writerScope).setEnabled(false)
            writerScope.cancel()

            // 프로세스 복구 직후처럼 DataStore를 아직 읽지 않은 상태다.
            val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
            val settings = VoiceGuidanceSettings(PreferenceDataStoreFactory.create(scope = scope) { file }, scope)
            assertEquals(null, settings.current)

            assertEquals(false, settings.awaitEnabled())
            assertEquals(false, settings.current)
            scope.cancel()
        }
}
