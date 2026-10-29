package com.learnrun.feature.assessment

import androidx.compose.ui.geometry.Offset
import com.learnrun.core.designsystem.component.RunMapTrack
import kotlin.math.sin

// 테스트용 값. 012 spec이 XP를, 003·009 spec이 측정 기록 경로(튄 지점)를 실제 데이터로 만들면 지운다.
// 측정 결과·무효 화면(Figma 214·217)에서 데이터가 없는 칸을 채운다.
internal object AssessmentDemo {
    /** 첫 측정을 마치면 받는 XP(012). */
    const val FIRST_MEASUREMENT_XP = 10

    /**
     * GPS가 다섯 번 튄 측정 기록(디자인 캔버스 AllDObInvalid의 jitter()를 그대로 옮겼다).
     * RunMap 강변 동네의 물가 길(강 가운데에서 북쪽 152m)을 따라 38m마다 찍다가 정해진 자리에서 강 건너·주택가로 튄다.
     * 시드를 고정해 늘 같은 경로가 나온다.
     */
    val jumpyTrack: RunMapTrack by lazy {
        val random = Mulberry32(SEED)
        val points = mutableListOf<Offset>()
        val jumps = mutableListOf<Int>()
        for (k in 0..LAST_POINT) {
            val u = START_U + k * STEP_U
            points += Offset((u + (random.next() - 0.5) * WOBBLE_U).toFloat(), (waterside(u) + (random.next() - 0.5) * WOBBLE_V).toFloat())
            JUMPS[k]?.let { (du, dv) ->
                points += Offset((u + du).toFloat(), (waterside(u) + dv + (random.next() - 0.5) * WOBBLE_JUMP).toFloat())
                jumps += points.lastIndex
                val back = u + BACK_U
                points +=
                    Offset(
                        (back + (random.next() - 0.5) * WOBBLE_U).toFloat(),
                        (waterside(back) + (random.next() - 0.5) * WOBBLE_V).toFloat(),
                    )
            }
        }
        RunMapTrack(points, jumps)
    }

    // RunMap 강 가운데 선에서 북쪽 물가 길까지
    private fun waterside(u: Double) = 38 * sin(u / 640 + 0.6) + 14 * sin(u / 260 + 1.7) - 152

    private const val SEED = 2021
    private const val LAST_POINT = 22
    private const val START_U = -80.0
    private const val STEP_U = 38.0
    private const val BACK_U = 19.0
    private const val WOBBLE_U = 18.0
    private const val WOBBLE_V = 26.0
    private const val WOBBLE_JUMP = 30.0

    // 튄 자리: 몇 번째 점 뒤 → (앞뒤 이동, 옆 이동). +는 강 건너 남쪽, -는 북쪽 주택가
    private val JUMPS =
        mapOf(
            3 to (60.0 to 330.0),
            7 to (-40.0 to -250.0),
            11 to (90.0 to 420.0),
            15 to (-70.0 to -300.0),
            19 to (40.0 to 360.0),
        )

    /** 캔버스와 같은 mulberry32 난수. */
    private class Mulberry32(
        seed: Int,
    ) {
        private var a = seed

        fun next(): Double {
            a += 0x6D2B79F5
            var t = (a xor (a ushr 15)) * (1 or a)
            t = (t + (t xor (t ushr 7)) * (61 or t)) xor t
            return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL).toDouble() / 4294967296.0
        }
    }
}
