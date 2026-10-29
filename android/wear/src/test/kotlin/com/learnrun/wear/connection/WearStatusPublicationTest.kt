package com.learnrun.wear.connection

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class WearStatusPublicationTest {
    private var battery: Int? = 19
    private val sent = mutableListOf<Int?>()
    private val publication = WearStatusPublication({ battery }, { sent.add(it) })

    @Test
    fun `첫 sticky 방송은 보내고 같은 퍼센트의 후속 방송은 생략한다`() {
        publication.publishBatteryChange()
        repeat(5) { publication.publishBatteryChange() }
        assertEquals(listOf(19), sent)
        battery = 20
        publication.publishBatteryChange()
        publication.publishBatteryChange()
        battery = 19
        publication.publishBatteryChange()
        assertEquals(listOf(19, 20, 19), sent)
    }

    @Test
    fun `화면에서 먼저 발행했어도 첫 sticky 방송은 보낸다`() {
        publication.publish()
        publication.publishBatteryChange()
        publication.publishBatteryChange()
        assertEquals(listOf(19, 19), sent)
    }

    @Test
    fun `최초 조회 실패도 sticky 상태를 보내고 유효값을 얻으면 갱신한다`() {
        battery = Int.MIN_VALUE
        publication.publishBatteryChange()
        battery = null
        publication.publishBatteryChange()
        assertEquals(listOf<Int?>(null), sent)
        battery = 0
        publication.publishBatteryChange()
        assertEquals(listOf(null, 0), sent)
    }

    @Test
    fun `낮은 잔량 뒤 조회 실패는 안내를 지우는 보고를 보내지 않는다`() {
        battery = 15
        publication.publishBatteryChange()
        for (invalid in listOf(null, -1, 101, Int.MIN_VALUE)) {
            battery = invalid
            publication.publishBatteryChange()
        }
        assertEquals(listOf(15), sent)
        battery = 14
        publication.publishBatteryChange()
        assertEquals(listOf(15, 14), sent)
    }

    @Test
    fun `권한 변경과 화면 복귀는 같은 잔량이어도 발행하고 조회 실패에는 마지막 유효값을 쓴다`() {
        battery = 15
        publication.publishBatteryChange()
        publication.publish()
        battery = Int.MIN_VALUE
        publication.publish()
        publication.publishBatteryChange()
        assertEquals(listOf(15, 15, 15), sent)
    }

    @Test
    fun `프로세스가 다시 시작되면 이전 잔량을 복원하지 않는다`() {
        publication.publishBatteryChange()
        battery = null
        val restarted = WearStatusPublication({ battery }, { sent.add(it) })
        restarted.publishBatteryChange()
        assertEquals(listOf(19, null), sent)
    }
}
