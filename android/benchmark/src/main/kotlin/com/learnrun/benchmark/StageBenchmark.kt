package com.learnrun.benchmark

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.ceil

/**
 * T089. serverBenchmark(release 파생)에서 실제 Room → ViewModel → StageHome 그리기를 10회 잰다.
 * Activity의 단조 시계·frame commit 측정값을 읽으므로 UiAutomator 대기·fixture 준비는 값에 들어가지 않는다.
 * report는 writer 호출 직전부터 잰 트랜잭션 포함 상한이다. 초기 화면은 새 구독이며 캐시된 계획이 없다.
 * 모든 반복을 원래 순서로 출력한다. 시간 초과는 10초로 남기고 실패한다. 에뮬레이터 값은 에뮬레이터 결과다.
 */
@RunWith(AndroidJUnit4::class)
class StageBenchmark {
    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun firstFrame() = measure(FIRST, FIRST_LIMIT_MS, reflection = false)

    @Test
    fun reportReflection() = measure(REFLECTION, REFLECTION_LIMIT_MS, reflection = true)

    private fun measure(
        key: String,
        limit: Long,
        reflection: Boolean,
    ) {
        val timings = mutableListOf<Long>()
        val problems = mutableListOf<String>()
        rule.measureRepeated(
            packageName = PACKAGE,
            metrics = listOf(FrameTimingMetric()),
            iterations = ITERATIONS,
            setupBlock = {
                killProcess()
                startActivityAndWait(Intent().setClassName(PACKAGE, ACTIVITY))
                check(device.wait(Until.hasObject(By.res(OPEN)), TIMEOUT_MS)) {
                    "Stage fixture preparation failed: ${device.findObject(By.res(ERROR))?.text ?: "open control absent"}"
                }
                if (reflection) {
                    device.findObject(By.res(OPEN)).click()
                    check(await(FIRST) != null) { "Initial READY stage/weekly/next values were not drawn before report: ${error()}" }
                    check(device.wait(Until.hasObject(By.res(WRITE)), TIMEOUT_MS)) { "Actual report writer control absent" }
                }
            },
        ) {
            device.findObject(By.res(if (reflection) WRITE else OPEN)).click()
            val measured = await(key)
            timings += measured ?: TIMEOUT_MS
            if (measured == null) problems += "iteration ${timings.size}: $key absent; ${error()}"
            if (measured != null) {
                listOf("stage_current_stage", "stage_axis", "stage_weekly_progress", "stage_next_kind", "stage_next_goal").forEach { tag ->
                    if (device.findObject(By.res(tag))?.text.isNullOrBlank()) {
                        problems +=
                            "iteration ${timings.size}: actual StageHome field $tag absent"
                    }
                }
            }
        }
        check(timings.size == ITERATIONS) { "Expected $ITERATIONS measurements, got $timings" }
        val sorted = timings.sorted()
        val median = percentile(sorted, 50)
        val p90 = percentile(sorted, 90)
        val deviceKind =
            if (android.os.Build.FINGERPRINT
                    .contains("generic") ||
                android.os.Build.MODEL
                    .contains("sdk")
            ) {
                "emulator"
            } else {
                "device"
            }
        val summary = "$key: values=$timings median=$median P90=$p90 ms ($deviceKind); problems=$problems"
        Log.i(TAG, summary)
        InstrumentationRegistry.getInstrumentation().sendStatus(
            0,
            Bundle().apply {
                // am instrument 텍스트 출력에서도 JVM 배열 주소 대신 모든 값을 읽을 수 있게 한다.
                putString(key, timings.joinToString(prefix = "[", postfix = "]"))
                putLong("${key}_median", median)
                putLong("${key}_p90", p90)
                putString("${key}_summary", summary)
            },
        )
        assertTrue(summary, problems.isEmpty())
        assertTrue("$summary; every measured frame must meet ${limit}ms", timings.all { it <= limit })
    }

    private fun MacrobenchmarkScope.await(key: String): Long? {
        val started = SystemClock.elapsedRealtime()
        while (SystemClock.elapsedRealtime() - started < TIMEOUT_MS) {
            if (device.hasObject(By.res(ERROR))) return null
            device
                .findObject(By.res(key))
                ?.text
                ?.toLongOrNull()
                ?.let { return it }
            SystemClock.sleep(POLL_MS)
        }
        return null
    }

    private fun MacrobenchmarkScope.error(): String =
        device.findObject(By.res(ERROR))?.text
            ?: "Timed out waiting for real READY/persisted promotion frame: " +
            "${device.findObject(By.res("stage_benchmark_state"))?.contentDescription}; inspect StageBenchmark logcat"

    private fun percentile(
        sorted: List<Long>,
        percent: Int,
    ): Long = sorted[ceil(percent / 100.0 * sorted.size).toInt() - 1]

    private companion object {
        const val PACKAGE = "com.learnrun"
        const val ACTIVITY = "com.learnrun.app.benchmark.StageBenchmarkActivity"
        const val TAG = "StageBenchmark"
        const val OPEN = "stage_benchmark_open"
        const val WRITE = "stage_benchmark_write"
        const val ERROR = "stage_benchmark_error"
        const val FIRST = "stage_first_frame_ms"
        const val REFLECTION = "stage_report_reflection_ms"
        const val ITERATIONS = 10
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 25L
        const val FIRST_LIMIT_MS = 300L
        const val REFLECTION_LIMIT_MS = 1_000L
    }
}
