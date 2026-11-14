package com.learnrun.feature.tracking.ui.map

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.component.RunMapDot
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.feature.tracking.engine.EngineHarness
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/**
 * 017 T054: 경로 좌표는 로그·화면 설명·값 출력 어디에도 나오지 않는다(FR-013, SC-004).
 * 정상 기록, 신호 끊김, 지도 오류 뒤 대체 화면, 끝난 뒤를 모두 거친다. 실패 메시지에도 좌표 대신 위치(몇 번째 줄)만 남긴다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class LiveRoutePrivacyTest {
    @get:Rule
    val compose = createComposeRule()

    // 재생 경로의 기준 위도·경도(37.5260, 126.9250) 근처 값이 소수 넷째 자리까지 찍히면 좌표로 본다.
    private val coordinate = Regex("""\b(37\.5[0-9]{2}|126\.9[0-9]{2})[0-9]""")

    private fun assertNoCoordinate(
        where: String,
        texts: List<String>,
    ) {
        val leaked = texts.withIndex().filter { coordinate.containsMatchIn(it.value) }.map { it.index }
        assertTrue("$where: ${leaked.size}개 줄에 좌표가 있다(줄 번호 $leaked)", leaked.isEmpty())
    }

    @Test
    fun `기록·끊김·대체 화면·종료를 거쳐도 로그와 화면 설명과 값 출력에 좌표가 없다`() =
        runTest(UnconfinedTestDispatcher()) {
            ShadowLog.clear()
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(TrackReplaySource.load(ReplayStream.TUNNEL_60S), toSecond = 200)
            val route = h.holder.liveRoute.value!!
            val data = LiveRouteMapper.map(route)
            val args = LiveRouteMapArgs(data, RunMapDot.LOST, "12:06에서 멈춤", "지도. 지금까지 0.4km")

            compose.setContent {
                LearnRunTheme {
                    // 이번 run에 지도 오류가 난 상태라 대체 화면으로 그린다.
                    LiveRouteMap(args, kakao = null, mapFailed = true, onMapError = {}, modifier = Modifier.size(360.dp, 300.dp))
                }
            }
            val semantics =
                compose
                    .onAllNodes(SemanticsMatcher("모든 노드") { true }, useUnmergedTree = true)
                    .fetchSemanticsNodes()
                    .mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() }
            h.engine.finish(FinishReason.USER)

            val values =
                listOf(route, route.current, data, args) + route.points.take(3) + route.kilometers + data.pieces + data.kilometers
            assertNoCoordinate("값 출력", values.map { it.toString() })
            assertNoCoordinate("화면 설명", semantics + compose.onRoot().printToString())
            assertNoCoordinate("로그", ShadowLog.getLogs().map { "${it.tag}: ${it.msg} ${it.throwable}" })
        }
}
