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
import com.learnrun.feature.report.navigation.ReportEntry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

/** T063: 006 종료 콜백 → 009 결과 → 003 체감 강도 흐름에서 같은 runId를 유지하는 실제 app 내비게이션 계약. */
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
                    runScreen = { finish -> Text("종료", Modifier.testTag("test_finish").clickable { finish(id.toString()) }) },
                    resultScreen = { runId, entry, _, openAssessment, _, _ ->
                        assertEquals(id.toString(), runId)
                        assertEquals(ReportEntry.FINISH, entry)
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
}
