package com.learnrun.benchmark

import android.content.Intent
import android.util.Log
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

/** SC-001: release 최적화 대상에서 실제 500건 조회→첫 30개 그리기를 잰다. */
@RunWith(AndroidJUnit4::class)
class RecordsBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()

    @Test
    fun list500FirstPageWithinOneSecond() {
        val timings = mutableListOf<Long>()
        rule.measureRepeated(
            packageName = "com.learnrun",
            metrics = listOf(FrameTimingMetric()),
            iterations = 5,
            setupBlock = {
                startActivityAndWait(
                    Intent()
                        .setClassName("com.learnrun", "com.learnrun.app.benchmark.RecordsBenchmarkActivity")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                )
                check(device.wait(Until.hasObject(By.res("records_benchmark_open")), 10_000)) { "500건 준비 실패" }
            },
        ) {
            device.findObject(By.res("records_benchmark_open")).click()
            val marker = device.wait(Until.findObject(By.res("records_benchmark_ms")), 10_000)
            checkNotNull(marker) { "첫 30개 표시 시간 초과" }
            timings += marker.text.toLong()
            check(device.hasObject(By.res("records_home"))) { "실제 기록 목록이 표시되지 않음" }
            check(device.hasObject(By.res(Pattern.compile("record_.*")))) { "기록 행이 표시되지 않음" }
        }
        Log.i("RecordsListPerformance", "LIST_500 release first page ms: $timings")
        assertTrue("첫 페이지가 1초를 넘은 반복: $timings", timings.size == 5 && timings.all { it <= 1_000 })
    }

    @Test
    fun summary500CardsWithinOneSecond() {
        val timings = mutableListOf<Long>()
        rule.measureRepeated(
            packageName = "com.learnrun",
            metrics = listOf(FrameTimingMetric()),
            iterations = 5,
            setupBlock = {
                startActivityAndWait(
                    Intent()
                        .setClassName("com.learnrun", "com.learnrun.app.benchmark.RecordsBenchmarkActivity")
                        .putExtra("summary", true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                )
                check(device.wait(Until.hasObject(By.res("records_benchmark_open")), 10_000)) { "500건 준비 실패" }
            },
        ) {
            device.findObject(By.res("records_benchmark_open")).click()
            val marker = device.wait(Until.findObject(By.res("records_summary_benchmark_ms")), 10_000)
            checkNotNull(marker) { "요약 카드 표시 시간 초과" }
            timings += marker.text.toLong()
            check(device.hasObject(By.res("records_seven_day_card"))) { "최근 7일 카드 없음" }
            // 이번 주 카드는 지웠다(011 DEC-011-13). 004 완료 수는 맨 위 보상 칸 "이번 주 완료"에 N/M으로 보인다.
            check(device.hasObject(By.text("이번 주 완료"))) { "이번 주 완료 칸 없음" }
            check(device.hasObject(By.text(Pattern.compile("[0-9]+/[0-9]+")))) { "004 진행 숫자 없음" }
            check(device.hasObject(By.text(Pattern.compile("[0-9]+\\.[0-9]{2} km")))) { "평균 거리 없음" }
            check(device.hasObject(By.text(Pattern.compile("[0-9]+:[0-9]{2}")))) { "평균 이동 시간 없음" }
        }
        Log.i("RecordsSummaryPerformance", "SUMMARY_500 release cards ms: $timings")
        assertTrue("요약 카드가 1초를 넘은 반복: $timings", timings.size == 5 && timings.all { it <= 1_000 })
    }
}
