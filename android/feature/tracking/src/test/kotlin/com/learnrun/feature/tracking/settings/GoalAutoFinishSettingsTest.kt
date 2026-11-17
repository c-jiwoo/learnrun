package com.learnrun.feature.tracking.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

// T241: "목표 달성 시 자동 종료"는 기본 켜짐이고 기기 DataStore에 남는다(006 FR-025, 2026-11-17).
@OptIn(ExperimentalCoroutinesApi::class)
class GoalAutoFinishSettingsTest {
    @TempDir
    lateinit var dir: File

    private val file get() = File(dir, "goal_auto_finish.preferences_pb")

    @Test
    fun `기본은 켜짐이고 끄면 같은 파일로 새로 열어도 꺼져 있다`() =
        runTest(UnconfinedTestDispatcher()) {
            // 같은 파일에 DataStore를 둘 동시에 열 수 없어 첫 인스턴스의 scope를 닫은 뒤 새로 연다(앱 재시작과 같다).
            val firstScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
            val first = GoalAutoFinishSettings(PreferenceDataStoreFactory.create(scope = firstScope) { file }, firstScope)
            assertEquals(true, first.awaitAutoFinish())
            assertEquals(true, first.enabled.value)

            first.setEnabled(false)
            assertEquals(false, first.enabled.first { !it })
            firstScope.cancel()

            val second = GoalAutoFinishSettings(PreferenceDataStoreFactory.create(scope = backgroundScope) { file }, backgroundScope)
            assertEquals(false, second.awaitAutoFinish())
        }
}
