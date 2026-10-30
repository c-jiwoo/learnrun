package com.learnrun.wear.connection

import com.learnrun.wear.sensor.WearExerciseService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** foreground service 사용 수 세기와 권한별 종류 거르기. 서비스 자체 시작은 실기기에서 본다. */
class ForegroundLeasesTest {
    private val health = WearExerciseService.TYPE_HEALTH
    private val location = WearExerciseService.TYPE_LOCATION
    private val started = mutableListOf<Int>()
    private val stopped = mutableListOf<Int>()
    private var granted: (Int) -> Int = { it }
    private val leases = ForegroundLeases(start = { types -> granted(types).also { started += it } }, stop = { stopped += it })

    @Test
    fun `같은 이유를 겹쳐 잡으면 모두 놓을 때까지 내리지 않는다`() {
        leases.acquire(location)
        leases.acquire(location)
        leases.release(location)
        assertTrue(stopped.isEmpty())

        leases.release(location)
        assertEquals(listOf(location), stopped)
        // 잡은 적 없는 놓기는 무시한다.
        leases.release(location)
        assertEquals(listOf(location), stopped)
    }

    @Test
    fun `이유가 더해지면 종류를 합쳐 다시 띄우고 하나가 빠지면 남은 종류로 바꾼다`() {
        leases.acquire(health)
        leases.acquire(location)
        leases.release(health)

        assertEquals(listOf(health, health or location, location), started)
        assertTrue(stopped.isEmpty())
    }

    @Test
    fun `시작이 막혔으면 다시 시도할 수 있다`() {
        var blocked = true
        val retrying = ForegroundLeases(start = { if (blocked) error("background start not allowed") else it }, stop = {})

        assertFalse(retrying.acquire(health))
        // 실패를 되돌려 두어 다음 사용 변화에서도 다시 시도한다.
        assertFalse(retrying.acquire(health))
        blocked = false
        assertTrue(retrying.ensureStarted())
        assertFalse(ForegroundLeases(start = { it }, stop = {}).ensureStarted())
    }

    @Test
    fun `일부 종류만 띄웠으면 화면이 보일 때 빠진 종류를 다시 요청한다`() {
        granted = { it and location.inv() }
        leases.acquire(location or health)
        granted = { it }

        leases.ensureStarted()

        assertEquals(listOf(health, health or location), started)
    }

    @Test
    fun `권한이 없는 종류는 빼고 남는 종류가 없으면 띄우지 않는다`() {
        assertEquals(health, WearExerciseService.grantedTypes(health or location, hasLocation = false, hasHealth = true))
        assertEquals(0, WearExerciseService.grantedTypes(location, hasLocation = false, hasHealth = true))
        assertEquals(health or location, WearExerciseService.grantedTypes(health or location, hasLocation = true, hasHealth = true))
        assertEquals(listOf(health or location, health, location), WearExerciseService.candidateTypes(health or location))
        assertEquals(listOf(health), WearExerciseService.candidateTypes(health))
        // 위치 종류가 거절되면 계약을 지키려고 권한 있는 심박 종류로 한 번 띄운다.
        assertEquals(listOf(health), WearExerciseService.lastResortTypes(location, hasLocation = true, hasHealth = true))
        assertEquals(emptyList<Int>(), WearExerciseService.lastResortTypes(location, hasLocation = true, hasHealth = false))
        assertEquals(emptyList<Int>(), WearExerciseService.lastResortTypes(health or location, hasLocation = true, hasHealth = true))
    }
}
