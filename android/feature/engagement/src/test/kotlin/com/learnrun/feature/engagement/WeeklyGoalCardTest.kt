package com.learnrun.feature.engagement

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.learnrun.core.designsystem.component.LocalScreenCovered
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.engagement.StreakSummary
import com.learnrun.feature.engagement.home.GOAL_CARD_SEEN_MILLIS
import com.learnrun.feature.engagement.home.WeeklyGoalCard
import com.learnrun.feature.engagement.home.WeeklyGoalCardTestTags
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

// T036: 이번 주 목표를 채운 주에만 한 번 띄운다. 연속 기록은 이미 늘어난 값이고, 알림이 켜져 있으면 쉰다는 안내를 붙인다(FR-025, research R17).
// S15P31E104-430: 홈이 resumed이고 덮는 화면이 없을 때 1초 이어서 보였거나 닫았을 때만 봤다고 기록하고, 기록 뒤에도 이번 방문 동안은 카드를 둔다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class WeeklyGoalCardTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val week = LocalDate.parse("2026-10-19")

    @Before
    fun holdClock() {
        // 1초 기준을 직접 넘기며 본다.
        composeRule.mainClock.autoAdvance = false
    }

    @Test
    fun `목표 달성 주에는 문구와 완료 수를 보이고 1초 보인 뒤 한 번 표시를 남긴다`() {
        val shown = mutableListOf<LocalDate>()
        show(summary(pending = true), reminderEnabled = true, onShown = { shown += it })

        composeRule.onNodeWithText("이번 주 목표를 채웠어요").assertIsDisplayed()
        composeRule.onNodeWithText("연속 5주가 됐어요").assertIsDisplayed()
        composeRule.onNodeWithText("이번 주 러닝 알림은 쉬어요").assertIsDisplayed()
        composeRule.onNodeWithText("3/3").assertIsDisplayed()
        advance(GOAL_CARD_SEEN_MILLIS / 2)
        assertEquals(emptyList<LocalDate>(), shown)

        advance(GOAL_CARD_SEEN_MILLIS)
        advance(GOAL_CARD_SEEN_MILLIS * 5)
        assertEquals(listOf(week), shown)
    }

    @Test
    fun `다른 화면이 덮고 있으면 표시를 남기지 않고 걷힌 뒤 1초 보이면 남긴다`() {
        val shown = mutableListOf<LocalDate>()
        val covered = mutableStateOf(true)
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                CompositionLocalProvider(LocalScreenCovered provides covered.value) {
                    WeeklyGoalCard(summary(pending = true), reminderEnabled = true, onShown = { shown += it }, onDismiss = {})
                }
            }
        }

        advance(GOAL_CARD_SEEN_MILLIS * 10)
        assertEquals(emptyList<LocalDate>(), shown)

        covered.value = false
        advance(GOAL_CARD_SEEN_MILLIS * 2)
        assertEquals(listOf(week), shown)
    }

    @Test
    fun `화면이 resumed가 아니면 표시를 남기지 않는다`() {
        val shown = mutableListOf<LocalDate>()
        val owner = StartedOwner()
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                    WeeklyGoalCard(summary(pending = true), reminderEnabled = true, onShown = { shown += it }, onDismiss = {})
                }
            }
        }

        advance(GOAL_CARD_SEEN_MILLIS * 10)
        assertEquals(emptyList<LocalDate>(), shown)

        composeRule.runOnUiThread { owner.registry.currentState = Lifecycle.State.RESUMED }
        advance(GOAL_CARD_SEEN_MILLIS * 2)
        assertEquals(listOf(week), shown)
    }

    @Test
    fun `표시를 남겨 goalCardPending이 꺼져도 이번 방문에는 카드를 두고 다음 방문에는 띄우지 않는다`() {
        val current = mutableStateOf(summary(pending = true))
        val visit = mutableIntStateOf(0)
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                key(visit.intValue) {
                    WeeklyGoalCard(current.value, reminderEnabled = true, onShown = { markShownLikeRepository(current) }, onDismiss = {})
                }
            }
        }

        advance(GOAL_CARD_SEEN_MILLIS * 2)
        assertEquals(false, current.value.goalCardPending)
        composeRule.onNodeWithTag(WeeklyGoalCardTestTags.CARD).assertIsDisplayed()

        visit.intValue++
        advance(GOAL_CARD_SEEN_MILLIS)
        composeRule.onNodeWithTag(WeeklyGoalCardTestTags.CARD).assertDoesNotExist()
    }

    @Test
    fun `1초 전에 닫아도 표시를 남기고 카드를 숨긴다`() {
        val shown = mutableListOf<LocalDate>()
        val dismissed = mutableListOf<Unit>()
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                WeeklyGoalCard(
                    summary(pending = true),
                    reminderEnabled = true,
                    onShown = { shown += it },
                    onDismiss = { dismissed += Unit },
                )
            }
        }

        composeRule.onNodeWithTag(WeeklyGoalCardTestTags.DISMISS).performClick()
        advance(GOAL_CARD_SEEN_MILLIS * 2)

        composeRule.onNodeWithTag(WeeklyGoalCardTestTags.CARD).assertDoesNotExist()
        assertEquals(listOf(week), shown)
        assertEquals(1, dismissed.size)
    }

    @Test
    fun `알림이 꺼져 있으면 쉰다는 안내를 붙이지 않는다`() {
        show(summary(pending = true), reminderEnabled = false)

        composeRule.onNodeWithText("이번 주 러닝 알림은 쉬어요").assertDoesNotExist()
    }

    @Test
    fun `띄울 차례가 아니면 아무것도 그리지 않는다`() {
        val shown = mutableListOf<LocalDate>()
        show(summary(pending = false), reminderEnabled = true, onShown = { shown += it })

        advance(GOAL_CARD_SEEN_MILLIS * 2)
        composeRule.onNodeWithTag(WeeklyGoalCardTestTags.CARD).assertDoesNotExist()
        assertEquals(emptyList<LocalDate>(), shown)
    }

    @Test
    fun `닫기를 누르면 카드를 숨긴다`() {
        val visible = mutableStateOf(true)
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                if (visible.value) {
                    WeeklyGoalCard(summary(pending = true), reminderEnabled = true, onShown = {}, onDismiss = { visible.value = false })
                }
            }
        }

        composeRule.onNodeWithTag(WeeklyGoalCardTestTags.DISMISS).performClick()
        advance(GOAL_CARD_SEEN_MILLIS / 10)

        composeRule.onNodeWithTag(WeeklyGoalCardTestTags.CARD).assertDoesNotExist()
    }

    private fun show(
        summary: StreakSummary,
        reminderEnabled: Boolean,
        onShown: (LocalDate) -> Unit = {},
    ) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                WeeklyGoalCard(summary, reminderEnabled = reminderEnabled, onShown = onShown, onDismiss = {})
            }
        }
    }

    // 시계를 멈춰 두었으므로 테스트에서 바꾼 상태를 알린 뒤 시간을 넘긴다.
    private fun advance(millis: Long) {
        Snapshot.sendApplyNotifications()
        composeRule.mainClock.advanceTimeBy(millis)
    }

    // DefaultStreakRepository.markGoalCardShown 뒤 observe가 내는 값처럼 goalCardPending을 끈다.
    private fun markShownLikeRepository(current: MutableState<StreakSummary>) {
        current.value = current.value.copy(goalCardPending = false)
    }

    private class StartedOwner : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.STARTED }
        override val lifecycle: Lifecycle get() = registry
    }

    private fun summary(pending: Boolean) =
        StreakSummary(
            currentStreak = 5,
            bestStreak = 5,
            thisWeekCompleted = 3,
            thisWeekFrequency = 3,
            thisWeekStart = week,
            thisWeekSuccess = true,
            goalCardPending = pending,
        )
}
