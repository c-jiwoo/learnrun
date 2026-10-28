package com.learnrun.app.records

import android.app.Application
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import com.learnrun.app.LearnRunApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowApplication

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = RecordsDebugApplication::class)
class RecordsDebugEntryTest {
    @get:Rule
    val compose = createAndroidComposeRule<RecordsDebugActivity>()

    @Test
    fun `WEEK_4_OF_3 launcher opens existing records screen with stored weekly guide`() {
        val activity = compose.activity
        val originalProcess = Application.getProcessName()
        val factory = RecordsDebugComponentFactory()
        val loader = activity.classLoader
        try {
            ShadowApplication.setProcessName("${activity.packageName}:records_debug")
            assertEquals(
                activity.application.javaClass,
                factory.instantiateApplication(loader, LearnRunApplication::class.java.name).javaClass,
            )
            ShadowApplication.setProcessName(activity.packageName)
            assertEquals(
                LearnRunApplication::class.java,
                factory.instantiateApplication(loader, LearnRunApplication::class.java.name).javaClass,
            )
        } finally {
            ShadowApplication.setProcessName(originalProcess)
        }
        assertEquals(RecordsDebugApplication::class.java, activity.application.javaClass)
        assertEquals(RecordsDebugComponentFactory::class.java.name, activity.applicationInfo.appComponentFactory)
        val launchers =
            activity.packageManager.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(activity.packageName),
                0,
            )
        val launcher = launchers.single { it.activityInfo.name == RecordsDebugActivity::class.java.name }
        assertEquals("${activity.packageName}:records_debug", launcher.activityInfo.processName)
        assertTrue(launcher.activityInfo.exported)
        assertEquals("나의 기록 테스트", activity.title.toString())
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("이번 주 4/3회 완료").fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
        compose.onNodeWithTag("records_home").assertIsDisplayed()
        compose.onNodeWithText("나의 기록").assertIsDisplayed()
        compose.onAllNodesWithText("이번 주 4/3회 완료")[0].assertIsDisplayed()
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("1회 평균 거리").fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
        compose.onNodeWithTag("records_home").performScrollToNode(hasTestTag("records_week_card"))
        compose.onNodeWithTag("records_week_card").assertIsDisplayed()
        compose.onNode(hasText("이번 주 4/3회 완료") and hasAnyAncestor(hasTestTag("records_week_card"))).assertIsDisplayed()
    }
}
