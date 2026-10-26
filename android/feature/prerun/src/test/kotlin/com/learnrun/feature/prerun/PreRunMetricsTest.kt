package com.learnrun.feature.prerun

import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** 선택 완료 뒤 GPS를 기다리는 시간과 화면 밖 시간을 지표에서 빼는지 확인한다. */
class PreRunMetricsTest {
    private var now = 0L
    private val events = mutableListOf<PreRunMetric>()
    private val metrics = PreRunMetrics({ now }, events::add)

    @Test
    fun `선택 완료는 한번만 남기고 이후 GPS 대기는 더하지 않는다`() {
        metrics.observe(RunMode.PHONE, PhonePosition.HAND, false)
        now = 3_000
        metrics.observe(RunMode.PHONE, PhonePosition.HAND, true)
        now = 63_000
        metrics.observe(RunMode.PHONE, PhonePosition.HAND, true)
        assertEquals(listOf(PreRunMetric.SelectionReady(3_000)), events)
    }

    @Test
    fun `화면 밖 시간은 선택 시간에 포함하지 않는다`() {
        metrics.observe(RunMode.PHONE, PhonePosition.HAND, false)
        now = 1_000
        metrics.pause()
        now = 61_000
        metrics.resume()
        now = 63_000
        metrics.observe(RunMode.PHONE, PhonePosition.HAND, true)
        assertEquals(listOf(PreRunMetric.SelectionReady(3_000)), events)
    }

    @Test
    fun `기본값 유지 여부는 처음 기본값과 비교하고 성공은 한번만 기록한다`() {
        metrics.observe(RunMode.PHONE, PhonePosition.ARMBAND, true)
        metrics.observe(RunMode.PHONE, PhonePosition.HAND, true)
        metrics.started(RunMode.PHONE, PhonePosition.HAND)
        metrics.started(RunMode.PHONE, PhonePosition.HAND)
        assertEquals(PreRunMetric.Started(true, false), events.last())
        assertEquals(2, events.size)
    }

    @Test
    fun `휴대폰 위치를 사용하지 않는 방식은 위치 변경으로 세지 않는다`() {
        metrics.observe(RunMode.PHONE, PhonePosition.HAND, true)
        metrics.started(RunMode.PHONE_WATCH, null)
        assertEquals(PreRunMetric.Started(false, true), events.last())
    }
}
