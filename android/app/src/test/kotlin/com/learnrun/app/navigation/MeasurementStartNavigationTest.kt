package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.feature.assessment.AssessmentRoutes
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

/** 003 다시 재기·재측정 진입: 버튼을 연달아 눌러도 측정 준비 화면은 하나만 쌓이고, 결과·재측정 진입 화면은 뒤로 가기에 남지 않는다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class MeasurementStartNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController

    private fun show() {
        compose.setContent {
            nav = rememberNavController()
            NavHost(nav, startDestination = LearnRunRoutes.STAGE) {
                composable(LearnRunRoutes.STAGE) {}
                composable(AssessmentRoutes.RESULT) {}
                composable(AssessmentRoutes.REASSESS) {}
                composable(LearnRunRoutes.FIRST_ASSESSMENT_START) {}
                composable(LearnRunRoutes.REASSESSMENT_START) {}
            }
        }
    }

    private fun stack() = nav.currentBackStack.value.mapNotNull { it.destination.route }

    @Test
    fun `결과 화면에서 다시 재기를 연달아 눌러도 준비 화면 하나만 남고 뒤로 가면 홈이다`() {
        show()
        compose.runOnUiThread { nav.navigate(AssessmentRoutes.result(Id(UUID.fromString("01900000-0000-4000-8000-000000000610")))) }
        compose.runOnIdle {
            // 첫 이동 뒤 결과 화면이 아직 그려져 있는 사이에 들어온 누름까지 같은 프레임에서 여러 번 부른다.
            repeat(10) { nav.navigateToMeasurementStart(MeasurementType.FIRST) }
        }
        compose.runOnIdle {
            assertEquals(LearnRunRoutes.FIRST_ASSESSMENT_START, nav.currentDestination?.route)
            assertEquals(1, stack().count { it == LearnRunRoutes.FIRST_ASSESSMENT_START })
            assertEquals(0, stack().count { it == AssessmentRoutes.RESULT })
            nav.popBackStack()
            assertEquals(LearnRunRoutes.STAGE, nav.currentDestination?.route)
        }
    }

    @Test
    fun `재측정 진입 화면은 준비 화면으로 바뀌고 뒤로 가기에 남지 않는다`() {
        show()
        compose.runOnUiThread { nav.navigate(AssessmentRoutes.REASSESS) }
        compose.runOnIdle {
            nav.navigateToMeasurementStart(MeasurementType.REASSESSMENT)
            nav.navigateToMeasurementStart(MeasurementType.REASSESSMENT)
        }
        compose.runOnIdle {
            assertEquals(listOf(LearnRunRoutes.STAGE, LearnRunRoutes.REASSESSMENT_START), stack())
        }
    }
}
