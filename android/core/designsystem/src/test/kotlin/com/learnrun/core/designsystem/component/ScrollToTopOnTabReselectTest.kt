package com.learnrun.core.designsystem.component

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// S15P31E104-568: 지금 탭을 다시 누른 신호가 오면 목록·스크롤 화면이 맨 위로 간다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class ScrollToTopOnTabReselectTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `lazy list goes back to the first item on reselect`() {
        val reselect = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        lateinit var state: LazyListState
        compose.setContent {
            state = rememberLazyListState()
            CompositionLocalProvider(LocalTabReselect provides reselect) {
                ScrollToTopOnTabReselect(state)
                LazyColumn(state = state, modifier = Modifier.height(200.dp)) {
                    items(100) { Text("row $it", Modifier.height(40.dp)) }
                }
            }
        }
        compose.runOnIdle { runBlocking { state.scrollToItem(50) } }
        compose.runOnIdle { assertTrue(state.firstVisibleItemIndex > 0) }
        compose.runOnIdle { reselect.tryEmit(Unit) }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(0, state.firstVisibleItemIndex) }
    }

    @Test fun `scroll column goes back to the top on reselect`() {
        val reselect = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        lateinit var state: ScrollState
        compose.setContent {
            state = rememberScrollState()
            CompositionLocalProvider(LocalTabReselect provides reselect) {
                ScrollToTopOnTabReselect(state)
                Column(Modifier.height(200.dp).verticalScroll(state)) {
                    repeat(100) { Text("row $it", Modifier.height(40.dp)) }
                }
            }
        }
        compose.runOnIdle { runBlocking { state.scrollTo(2_000) } }
        compose.runOnIdle { assertTrue(state.value > 0) }
        compose.runOnIdle { reselect.tryEmit(Unit) }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(0, state.value) }
    }
}
