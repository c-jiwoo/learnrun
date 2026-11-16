package com.learnrun.feature.records

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.feature.records.detail.MeasurementResultCard
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.UUID

// 기록 상세(결과 화면 상세 모드)에서 측정 기록의 판정 자리에 두는 측정 결과 카드(2026-11-16).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class MeasurementResultCardTest {
    @get:Rule val compose = createComposeRule()

    private fun measurement(
        valid: Boolean,
        type: MeasurementType = MeasurementType.FIRST,
    ) = MeasurementResult(
        id = Id(UUID.randomUUID()),
        userId = Id(UUID.randomUUID()),
        runId = Id(UUID.randomUUID()),
        type = type,
        configuration = AssessmentConfiguration.COMFORTABLE,
        sustainedMs = 754_000,
        distanceMeters = 2_100.0,
        comfortablePaceSecPerKm = if (valid) 390.0 else null,
        endReason = MeasurementEndReason.USER,
        perceivedExertion = if (valid) 3 else null,
        valid = valid,
        invalidReason = if (valid) null else "SHORT_MOVING_TIME",
        measuredAt = Instant.parse("2026-11-09T22:00:00Z"),
        axis = Axis.DURATION,
        goal = null,
        estimatedTargetTimeMs = null,
    )

    @Test
    fun `유효 측정은 버틴 시간 거리 편한 페이스 체감 강도를 모두 보인다`() {
        compose.setContent { LearnRunTheme { MeasurementResultCard(measurement(valid = true)) } }

        listOf("측정 결과", "첫 측정", "12:34", "버틴 시간", "2.10 km", "거리", "6:30/km", "편한 페이스", "3 · 적당해요", "체감 강도")
            .forEach { compose.onNodeWithText(it).assertExists() }
        compose.onAllNodesWithText("무효", substring = true).assertCountEquals(0)
    }

    @Test
    fun `무효 측정은 사유와 버틴 시간 거리만 보인다`() {
        compose.setContent { LearnRunTheme { MeasurementResultCard(measurement(valid = false, type = MeasurementType.REASSESSMENT)) } }

        listOf("재측정", "무효 · 달린 시간 10분 미만", "12:34", "2.10 km").forEach { compose.onNodeWithText(it).assertExists() }
        listOf("편한 페이스", "체감 강도").forEach { compose.onAllNodesWithText(it).assertCountEquals(0) }
    }

    @Test
    fun `측정 결과가 없으면 한 줄만 보인다`() {
        compose.setContent { LearnRunTheme { MeasurementResultCard(null) } }

        compose.onNodeWithText("측정 기록을 찾을 수 없어요").assertExists()
    }

    @Test
    fun `측정 결과를 불러오는 동안에는 찾을 수 없다고 하지 않는다`() {
        compose.setContent { LearnRunTheme { MeasurementResultCard(null, loading = true) } }

        compose.onNodeWithText("측정 결과를 불러오고 있어요").assertExists()
        compose.onAllNodesWithText("측정 기록을 찾을 수 없어요").assertCountEquals(0)
    }
}
