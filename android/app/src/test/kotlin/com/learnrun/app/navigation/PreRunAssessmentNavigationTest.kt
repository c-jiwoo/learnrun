package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.InMemoryStageRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.prerun.PreRunPlans
import com.learnrun.feature.assessment.guide.FirstAssessmentGuideTestTags
import com.learnrun.feature.prerun.PreRunTestTags
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

/** app 경계가 실제 profile·stage port를 005와 003 안내 카드까지 전달하는지 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class PreRunAssessmentNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController
    private val ids = SeededIdGenerator(5024)
    private val clock = FixedClock(Instant.parse("2026-10-22T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val owner = ids.newId()
    private val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, owner)
    private val profiles = InMemoryProfileRepository(owner, clock, ids)
    private val stages = InMemoryStageRepository(owner, clock, InMemoryRunRepository(owner, clock, ids))

    private fun show(
        route: String,
        withStage: Boolean,
    ) = runTest {
        profiles.patch(
            ProfilePatch(
                axis = Patch.Set(bundle.profile.axis),
                experience = Patch.Set(bundle.profile.experience),
                goal = Patch.Set(bundle.profile.goal),
                weeklyFrequency = Patch.Set(bundle.profile.weeklyFrequency),
            ),
        )
        stages.put(if (withStage) bundle.stageState else null, emptyList(), emptyList(), bundle.stageLadders, bundle.weeklyRunGuides)
        val reader = FakeTodayRunPlanReader(PreRunPlans.ready(bundle))
        composeRule.setContent {
            nav = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    navController = nav,
                    todayRunPlanReader = reader,
                    profiles = profiles,
                    stages = stages,
                    stageAccountId = owner,
                )
            }
        }
        composeRule.runOnUiThread { nav.navigate(route) }
    }

    @Test
    fun `FIRST 진입은 스테이지 없이도 기존 측정 안내 카드를 표시한다`() {
        show(LearnRunRoutes.FIRST_ASSESSMENT_START, withStage = false)
        assertGuideOnly()
    }

    @Test
    fun `REASSESSMENT 진입은 저장된 스테이지로 기존 측정 안내 카드를 표시한다`() {
        show(LearnRunRoutes.REASSESSMENT_START, withStage = true)
        assertGuideOnly()
    }

    private fun assertGuideOnly() {
        composeRule.onNodeWithTag(FirstAssessmentGuideTestTags.CARD).assertIsDisplayed()
        composeRule.onNodeWithTag(PreRunTestTags.ASSESSMENT_GUIDE).assertExists()
        val guide = composeRule.onNodeWithTag(PreRunTestTags.ASSESSMENT_GUIDE).getUnclippedBoundsInRoot()
        val map = composeRule.onNodeWithTag(PreRunTestTags.MAP).getUnclippedBoundsInRoot()
        // 지도는 다른 러닝 준비 화면처럼 맨 위이고 측정 안내는 그 아래다(S15P31E104-675).
        assertTrue("측정 안내가 지도보다 아래에 있어야 한다", map.top < guide.top)
        composeRule.onNodeWithTag(PreRunTestTags.TODAY_RUN).assertDoesNotExist()
        composeRule.onNodeWithTag(PreRunTestTags.CHECK_IN).assertDoesNotExist()
    }
}
