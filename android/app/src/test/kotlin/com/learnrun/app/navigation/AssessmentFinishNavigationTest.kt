package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.feature.assessment.AssessmentRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

/**
 * T063: 006 종료 콜백 → 009 결과 → 003 체감 강도 흐름에서 같은 runId를 유지하는 실제 app 내비게이션 계약.
 * 019 FR-013: 측정 run은 006이 측정 종료 콜백으로 알리면 009 결과를 거치지 않고 003 결과로 바로 간다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class AssessmentFinishNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun `측정 종료는 결과 화면을 거쳐 같은 runId의 003 결과로 이동한다`() {
        val id = Id(UUID.fromString("00300000-0000-4000-8000-000000000063"))
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    navController = nav,
                    runScreen = { finish, _, _ -> Text("종료", Modifier.testTag("test_finish").clickable { finish(id.toString()) }) },
                    resultScreen = { runId, _, openAssessment, _, _ ->
                        assertEquals(id.toString(), runId)
                        Text("측정 결과", Modifier.testTag("test_assessment_result").clickable { openAssessment(runId) })
                    },
                )
            }
        }
        compose.runOnUiThread { nav.navigate(LearnRunRoutes.RUN) }
        compose.onNodeWithTag("test_finish").performClick()
        compose.onNodeWithTag("test_assessment_result").performClick()
        compose.runOnIdle {
            assertEquals(AssessmentRoutes.RESULT, nav.currentDestination?.route)
            assertEquals(id.toString(), nav.currentBackStackEntry?.arguments?.getString(AssessmentRoutes.RUN_ID))
        }
        // 인정되지 않은 측정도 이 화면에서 보여 주므로 하단 탭으로 빠지지 않게 숨긴다.
        compose.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.STAGE)).assertDoesNotExist()
    }

    @Test fun `측정 종료 콜백은 009 결과를 거치지 않고 하단 탭 없이 003 결과로 간다`() {
        val id = Id(UUID.fromString("00300000-0000-4000-8000-000000000064"))
        lateinit var nav: NavHostController
        val visited = mutableListOf<String?>()
        compose.setContent {
            nav = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    navController = nav,
                    runScreen = { _, _, finishAssessment ->
                        Text("측정 종료", Modifier.testTag("test_finish_assessment").clickable { finishAssessment(id.toString()) })
                    },
                    resultScreen = { _, _, _, _, _ -> Text("009 결과", Modifier.testTag("test_report")) },
                )
            }
        }
        compose.runOnUiThread {
            nav.navigate(LearnRunRoutes.RUN)
            nav.addOnDestinationChangedListener { _, destination, _ -> visited += destination.route }
        }
        compose.onNodeWithTag("test_finish_assessment").performClick()
        compose.waitForIdle()

        compose.runOnIdle {
            assertEquals(AssessmentRoutes.RESULT, nav.currentDestination?.route)
            assertEquals(id.toString(), nav.currentBackStackEntry?.arguments?.getString(AssessmentRoutes.RUN_ID))
            assertFalse(LearnRunRoutes.RUN_RESULT in visited)
            // 달리기 화면은 뒤로 가기에 남기지 않는다.
            assertNotEquals(LearnRunRoutes.RUN, nav.previousBackStackEntry?.destination?.route)
        }
        compose.onNodeWithTag("test_report").assertDoesNotExist()
        compose.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.STAGE)).assertDoesNotExist()
    }
}
