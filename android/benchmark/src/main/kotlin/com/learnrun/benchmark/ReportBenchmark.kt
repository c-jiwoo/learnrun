package com.learnrun.benchmark

import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.regex.Pattern
import kotlin.math.ceil

/**
 * 009 결과 화면 Macrobenchmark(SC-001·SC-006). 기기·에뮬레이터에서만 돈다: `./gradlew :benchmark:connectedBenchmarkAndroidTest`
 *
 * 대상은 app의 benchmark 빌드(release 설정 + debug 서명)이고, 진입점은 그 빌드에만 있는 `ReportBenchmarkActivity`다.
 * 그 화면이 006 종료 저장과 같은 port로 막 끝난 기록을 넣고 결과 화면을 연다. DEM 조회는 1.4초 지연 fake다.
 *
 * - [finishToResult](T077): 종료 직후(`FINISH`) → 판정 줄·경로·요약·고칠 점 3초 이내.
 * - [watchOnlyToResult](T078): "워치만" 기록, 013 수신 완료(013 전 기본 port가 완료로 본다) → 결과 알림(`NOTIFICATION`)으로 연 결과.
 *   알림을 누르면 열리는 화면을 같은 진입 인자로 바로 연다.
 * - [dragCursor](T077·T107): 2시간 기록 그래프 커서 드래그 프레임 드롭 0(SC-006). 결과 화면 "자세히 보기"로 지표 그래프(009 US4)를 열고
 *   페이스 차트를 길게 누른 뒤 끌어 커서를 움직인다. 지표 그래프는 가로로 바로 끌면 시간 창이 움직이고, 길게 누른 뒤 끌어야 커서가 움직인다.
 *   FrameTimingMetric의 frameOverrunMs가 0 이하(P50·P90·P99)인지 결과 JSON으로 확인한다.
 * - [panWindow](T107): 같은 그래프를 가로로 바로 끌어 10분 시간 창을 옮길 때의 프레임. 커서 기준(SC-006)과 따로 본다.
 *
 * 측정 기준점(SC-001 "끝낸 뒤 3초", "워치만"은 휴대폰 수신 완료부터): 결과 화면 진입 intent를 보낸 순간 → 판정 줄이 보인 순간.
 * 달리기를 끝내거나 워치 기록을 받는 시점에는 앱 프로세스가 이미 떠 있으므로 프로세스 생성은 넣지 않는다. 그래서 `StartupMode.WARM`으로
 * 프로세스는 살려 두고 Activity만 새로 연다. 이 기준이면 StartupTimingMetric의 timeToFullDisplayMs(intent → 판정 줄이 그려질 때
 * reportFullyDrawn)와 같은 구간을 잰다. 다만 Macrobenchmark는 지표 값을 테스트 안으로 돌려주지 않아, 3초 판정은 테스트가 같은 구간을
 * 직접 잰 값으로 하고 timeToFullDisplayMs는 결과 JSON에 교차 확인용으로 남긴다.
 * 직접 잴 때는 UiAutomator `wait`의 1초 폴링 대신 [POLL_MS] 간격으로 확인해 폴링 오차를 줄인다.
 * 반복마다 [WAIT_TIMEOUT_MS](10초)까지 기다리고 시간을 모두 모은 뒤, 중앙값·P90을 로그로 남기고 나서 3초 기준으로 판정한다.
 */
@RunWith(AndroidJUnit4::class)
class ReportBenchmark {
    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun finishToResult() = measureResult(scenario = "PHONE", entry = "FINISH")

    @Test
    fun watchOnlyToResult() = measureResult(scenario = "WATCH_ONLY", entry = "NOTIFICATION")

    @Test
    fun dragCursor() {
        var missed = 0
        measureChart {
            // 페이스 차트를 길게 누른 뒤 왼쪽 끝에서 오른쪽 끝까지 끌었다가 돌아온다. 커서 시각이 보이면 커서 조작이 맞다.
            val bounds = device.findObject(By.res(TAG_CHART)).visibleBounds
            val y = bounds.centerY().toFloat()
            longPressDrag(bounds.left + EDGE_PX.toFloat(), bounds.right - EDGE_PX.toFloat(), y)
            if (!device.hasObject(By.res(TAG_CURSOR_TIME))) missed++
            longPressDrag(bounds.right - EDGE_PX.toFloat(), bounds.left + EDGE_PX.toFloat(), y)
            device.waitForIdle()
        }
        assertTrue("커서가 잡히지 않은 반복이 ${missed}번 있어요. 시간 창 이동을 쟀을 수 있어요", missed == 0)
    }

    @Test
    fun panWindow() =
        measureChart {
            // 길게 누르지 않고 바로 가로로 끌면 10분 시간 창이 움직인다.
            val bounds = device.findObject(By.res(TAG_CHART)).visibleBounds
            val y = bounds.centerY()
            device.swipe(bounds.right - EDGE_PX, y, bounds.left + EDGE_PX, y, DRAG_STEPS)
            device.swipe(bounds.left + EDGE_PX, y, bounds.right - EDGE_PX, y, DRAG_STEPS)
            device.waitForIdle()
        }

    // 2시간 기록 결과 화면에서 "자세히 보기"(FR-012)로 지표 그래프를 연 뒤 [block]의 프레임을 잰다.
    @OptIn(ExperimentalMetricApi::class)
    private fun measureChart(block: MacrobenchmarkScope.() -> Unit) =
        rule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(FrameTimingMetric()),
            iterations = ITERATIONS,
            startupMode = StartupMode.WARM,
            setupBlock = {
                openResult(scenario = "PHONE_TWO_HOURS", entry = "RECORDS")
                // 결과 화면 맨 아래 블록이라 내려서 찾는다.
                val screen = device.findObject(By.res(TAG_SCREEN))
                screen.scrollUntil(Direction.DOWN, Until.findObject(By.res(TAG_DETAILS)))?.click()
                    ?: device.findObject(By.res(TAG_DETAILS)).click()
                check(device.wait(Until.hasObject(By.res(TAG_CHART)), WAIT_TIMEOUT_MS)) { "지표 그래프가 열리지 않았어요" }
            },
            measureBlock = block,
        )

    // UiDevice.swipe는 바로 움직여 길게 누르기가 되지 않는다. 누른 채 길게 누르기 시간보다 조금 더 기다린 뒤 [MOVE_INTERVAL_MS]마다 옮긴다.
    private fun longPressDrag(
        fromX: Float,
        toX: Float,
        y: Float,
    ) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val downTime = SystemClock.uptimeMillis()

        fun inject(
            action: Int,
            x: Float,
        ) {
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            automation.injectInputEvent(event, true)
            event.recycle()
        }
        inject(MotionEvent.ACTION_DOWN, fromX)
        SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + HOLD_MARGIN_MS)
        for (step in 1..DRAG_STEPS) {
            inject(MotionEvent.ACTION_MOVE, fromX + (toX - fromX) * step / DRAG_STEPS)
            SystemClock.sleep(MOVE_INTERVAL_MS)
        }
        inject(MotionEvent.ACTION_UP, toX)
    }

    private fun measureResult(
        scenario: String,
        entry: String,
    ) {
        val timings = mutableListOf<Long>()
        val problems = mutableListOf<String>()
        rule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(StartupTimingMetric()),
            iterations = ITERATIONS,
            startupMode = StartupMode.WARM,
            setupBlock = { pressHome() },
        ) {
            val iteration = timings.size + 1
            val started = SystemClock.uptimeMillis()
            openResult(scenario, entry)
            // 판정 줄(통과·미통과)이 보이면 report가 저장돼 경로·요약·고칠 점도 같은 상태로 그려진 것이다.
            val shown = awaitVerdict(started)
            if (shown == null) {
                // 10초 안에 안 보인 반복은 10초로 넣어 분포에 남기고, 나머지 블록 확인은 건너뛴다.
                timings += WAIT_TIMEOUT_MS
                problems += "${iteration}회차: 판정 줄이 ${WAIT_TIMEOUT_MS}ms 안에 보이지 않았어요"
                return@measureRepeated
            }
            timings += shown
            // 경로·요약·고칠 점은 판정 줄과 같은 상태에서 그려진다. 화면 높이에 따라 아래에 있을 수 있어 시간을 잰 뒤 내려서 확인한다.
            if (!scrollTo(TAG_ROUTE)) problems += "${iteration}회차: 경로 블록이 없어요"
            if (!scrollTo(TAG_SUMMARY)) problems += "${iteration}회차: 요약 블록이 없어요"
            if (!scrollTo(TAG_IMPROVEMENT)) problems += "${iteration}회차: 고칠 점 블록이 없어요"
        }
        val sorted = timings.sorted()
        val median = percentile(sorted, 50)
        val p90 = percentile(sorted, 90)
        Log.i(LOG_TAG, "$scenario/$entry 결과 표시 ms: 중앙값 $median, P90 $p90, 전체 $sorted")
        problems.forEach { Log.w(LOG_TAG, "$scenario/$entry $it") }
        assertTrue("빠진 블록·시간 초과가 있어요: $problems", problems.isEmpty())
        assertTrue("중앙값 ${median}ms가 3초를 넘었어요", median <= RESULT_LIMIT_MS)
        assertTrue("P90 ${p90}ms가 3초를 넘었어요", p90 <= RESULT_LIMIT_MS)
    }

    // [tag] 블록이 보일 때까지 결과 화면을 내린다. 내리는 동안 화면이 다시 그려져 목록 객체가 바뀌면 다시 찾는다.
    private fun MacrobenchmarkScope.scrollTo(tag: String): Boolean {
        repeat(SCROLL_ATTEMPTS) {
            if (device.hasObject(By.res(tag))) return true
            try {
                device.findObject(By.res(TAG_SCREEN))?.scrollUntil(Direction.DOWN, Until.findObject(By.res(tag)))
            } catch (_: StaleObjectException) {
                // 다음 반복에서 화면을 다시 찾는다.
            }
        }
        return device.hasObject(By.res(tag))
    }

    // [started]부터 판정 줄이 보일 때까지 걸린 ms. [WAIT_TIMEOUT_MS] 안에 안 보이면 null.
    private fun MacrobenchmarkScope.awaitVerdict(started: Long): Long? {
        // 판정 줄 태그는 묶음에 붙고 "통과"·"미통과" 글자는 그 안의 Text에 있다.
        val verdict = By.res(TAG_VERDICT).hasDescendant(By.text(VERDICT_TEXT))
        while (SystemClock.uptimeMillis() - started < WAIT_TIMEOUT_MS) {
            if (device.hasObject(verdict)) return SystemClock.uptimeMillis() - started
            SystemClock.sleep(POLL_MS)
        }
        return null
    }

    // runId는 반복마다 새로 만든다. 같은 runId를 다시 열면 이미 판정한 기록이라 종료 처리를 재지 못한다.
    private fun MacrobenchmarkScope.openResult(
        scenario: String,
        entry: String,
    ) {
        val intent =
            Intent()
                .setClassName(TARGET_PACKAGE, BENCHMARK_ACTIVITY)
                .putExtra(EXTRA_RUN_ID, UUID.randomUUID().toString())
                .putExtra(EXTRA_ENTRY, entry)
                .putExtra(EXTRA_SCENARIO, scenario)
        startActivityAndWait(intent)
    }

    // 가장 가까운 순위(nearest-rank) 백분위수.
    private fun percentile(
        sorted: List<Long>,
        percent: Int,
    ): Long = sorted[(ceil(percent / 100.0 * sorted.size).toInt() - 1).coerceIn(0, sorted.lastIndex)]

    private companion object {
        const val TARGET_PACKAGE = "com.learnrun"
        const val BENCHMARK_ACTIVITY = "com.learnrun.app.benchmark.ReportBenchmarkActivity"
        const val ITERATIONS = 10
        const val WAIT_TIMEOUT_MS = 10_000L
        const val POLL_MS = 50L
        const val SCROLL_ATTEMPTS = 3
        const val RESULT_LIMIT_MS = 3_000L
        const val LOG_TAG = "ReportBenchmark"
        const val EDGE_PX = 8
        const val DRAG_STEPS = 60
        const val HOLD_MARGIN_MS = 200L
        const val MOVE_INTERVAL_MS = 8L

        // feature:report ReportRoutes.RUN_ID·ENTRY, app ReportBenchmarkActivity.EXTRA_SCENARIO와 같은 값.
        const val EXTRA_RUN_ID = "runId"
        const val EXTRA_ENTRY = "entry"
        const val EXTRA_SCENARIO = "benchmarkScenario"

        // feature:report ResultTestTags와 같은 값. 결과 화면이 testTagsAsResourceId로 resource id에 싣는다.
        const val TAG_SCREEN = "report_result_screen"
        const val TAG_VERDICT = "report_verdict"
        const val TAG_ROUTE = "report_block_ROUTE"
        const val TAG_SUMMARY = "report_block_SUMMARY"
        const val TAG_IMPROVEMENT = "report_block_IMPROVEMENT"
        const val TAG_DETAILS = "report_details"

        // US4 지표 그래프의 페이스 차트. core:designsystem SyncedMetricChartsTestTags.chart(Metric.PACE.name)와 같은 값.
        const val TAG_CHART = "synced_chart_PACE"

        // 선택형 지표 그래프에서 커서를 잡으면 보이는 커서 시각. core:designsystem SyncedMetricChartsTestTags.CURSOR_TIME과 같은 값.
        const val TAG_CURSOR_TIME = "synced_chart_cursor_time"

        // 판정 줄의 "통과"·"미통과". "판정 중"은 통과하지 않는다.
        val VERDICT_TEXT: Pattern = Pattern.compile(".*통과.*")
    }
}
