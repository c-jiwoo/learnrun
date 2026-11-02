package com.learnrun.wear.connection

import com.learnrun.wear.sensor.WearExerciseService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 384의 사용 수 규칙에 실제 시작 응답·실패·취소 경계를 더해 확인한다. 비트 값은 테스트용이다. */
class ForegroundLeasesTest {
    @Test
    fun `해제 적용 실패는 종료를 막지 않고 다음 변경에서 남은 사용자를 복원한다`() =
        runTest {
            val starts = mutableListOf<Int>()
            var fails = false
            var stops = 0
            val leases =
                ForegroundLeases({
                    starts += it
                    if (fails) error("service update rejected")
                    it
                }, { stops++ })
            leases.acquire(1)
            leases.acquire(2)
            fails = true
            leases.release(2)
            fails = false
            leases.acquire(1)
            assertEquals(listOf(1, 3, 1, 1), starts)
            leases.release(1)
            assertEquals(0, stops)
            leases.release(1)
            assertEquals(1, stops)
        }

    @Test
    fun `여러 사용자가 잡은 서비스는 마지막 사용자가 놓을 때만 멈춘다`() =
        runTest {
            val starts = mutableListOf<Int>()
            var stops = 0
            val leases =
                ForegroundLeases({
                    starts += it
                    it
                }, { stops++ })
            leases.acquire(1)
            leases.acquire(1)
            leases.acquire(2)
            leases.release(1)
            assertEquals(listOf(1, 3), starts)
            leases.release(2)
            assertEquals(listOf(1, 3, 1), starts)
            assertEquals(0, stops)
            leases.release(1)
            assertEquals(1, stops)
        }

    @Test
    fun `서비스가 승격 응답을 하기 전에는 획득 성공을 반환하지 않는다`() =
        runTest {
            val ready = CompletableDeferred<Unit>()
            val leases =
                ForegroundLeases({
                    ready.await()
                    it
                }, {})
            val acquiring = async { leases.acquire(1) }
            runCurrent()
            assertFalse(acquiring.isCompleted)
            ready.complete(Unit)
            acquiring.await()
            leases.release(1)
        }

    @Test
    fun `승격 실패는 사용 수를 되돌리고 재시도를 허용한다`() =
        runTest {
            var fails = true
            var stops = 0
            val leases =
                ForegroundLeases({
                    if (fails) error("denied")
                    it
                }, { stops++ })
            assertTrue(runCatching { leases.acquire(1) }.isFailure)
            assertEquals(1, stops)
            fails = false
            leases.acquire(1)
            leases.release(1)
            assertEquals(2, stops)
        }

    @Test
    fun `추가 종류 승격 실패는 기존 사용자를 복원한다`() =
        runTest {
            val starts = mutableListOf<Int>()
            var stops = 0
            val leases =
                ForegroundLeases({
                    starts += it
                    if (it == 3) error("location denied")
                    it
                }, { stops++ })
            leases.acquire(1)
            assertTrue(runCatching { leases.acquire(2) }.isFailure)
            assertEquals(listOf(1, 3, 1), starts)
            assertEquals(0, stops)
            leases.release(1)
            assertEquals(1, stops)
        }

    @Test
    fun `승격 대기 취소도 사용 수와 늦은 서비스 요청을 정리한다`() =
        runTest {
            val ready = CompletableDeferred<Unit>()
            var stops = 0
            val leases =
                ForegroundLeases({
                    ready.await()
                    it
                }, { stops++ })
            val acquiring = async { leases.acquire(1) }
            runCurrent()
            acquiring.cancel()
            acquiring.join()
            assertTrue(acquiring.isCancelled)
            assertEquals(1, stops)
            ready.complete(Unit)
            leases.acquire(1)
            leases.release(1)
            assertEquals(2, stops)
        }

    @Test
    fun `승격된 종류만 확인으로 남기고 빠진 종류만 필요한 획득은 실패한 뒤 다음에 다시 요청한다`() =
        runTest {
            val starts = mutableListOf<Int>()
            var locationAllowed = false
            val leases =
                ForegroundLeases({
                    starts += it
                    if (locationAllowed) it else it and 2.inv()
                }, {})
            leases.acquire(1)
            assertTrue(runCatching { leases.acquire(2) }.isFailure)

            locationAllowed = true
            leases.acquire(2)

            assertEquals(listOf(1, 3, 1, 3), starts)
        }

    @Test
    fun `서비스는 승격된 종류로 READY를 알리고 모두 거절되면 대체 종류로 계약만 지킨 뒤 내린다`() {
        val health = WearExerciseService.TYPE_HEALTH
        val location = WearExerciseService.TYPE_LOCATION
        // 백그라운드라 위치 종류가 거절되면 심박 종류만 승격된다.
        val partial = WearExerciseService.promote(health or location, false, true, true) { it == health }
        assertEquals(WearExerciseService.Promotion(health, 0, true, true, false, false), partial)

        val fallback = WearExerciseService.promote(location, false, true, true) { it == health }
        assertEquals(WearExerciseService.Promotion(0, health, false, false, true, true), fallback)

        // 대체 종류도 거절되면 내리기만 한다(호출 쪽이 이 경우를 막는다).
        val none = WearExerciseService.promote(location, false, true, true) { false }
        assertEquals(WearExerciseService.Promotion(0, 0, false, false, false, true), none)

        val stop = WearExerciseService.promote(health, true, true, true) { true }
        assertEquals(WearExerciseService.Promotion(health, 0, true, false, true, true), stop)
    }

    @Test
    fun `중지는 서비스가 떠 있거나 시작 요청이 처리 중이고 승격할 종류가 있을 때만 시작 요청으로 보낸다`() {
        val health = WearExerciseService.TYPE_HEALTH
        assertTrue(WearExerciseService.stopWithStartRequest(health, true, true, running = true, pendingStarts = 0))
        assertTrue(WearExerciseService.stopWithStartRequest(health, true, true, running = false, pendingStarts = 1))
        assertFalse(WearExerciseService.stopWithStartRequest(health, true, true, running = false, pendingStarts = 0))
        assertFalse(WearExerciseService.stopWithStartRequest(health, false, false, running = true, pendingStarts = 0))
        assertFalse(WearExerciseService.stopWithStartRequest(0, false, false, running = true, pendingStarts = 1))
    }

    @Test
    fun `중지는 마지막으로 띄운 종류로 요청한다`() =
        runTest {
            val stops = mutableListOf<Int>()
            val leases = ForegroundLeases({ it }, { stops += it })
            leases.acquire(WearExerciseService.TYPE_LOCATION)
            leases.release(WearExerciseService.TYPE_LOCATION)

            assertEquals(listOf(WearExerciseService.TYPE_LOCATION), stops)
        }

    @Test
    fun `권한 없는 종류는 빼고 요청 종류가 모두 거절되면 권한 있는 다른 종류로 계약만 지킨다`() {
        val health = WearExerciseService.TYPE_HEALTH
        val location = WearExerciseService.TYPE_LOCATION
        assertEquals(health, WearExerciseService.grantedTypes(health or location, hasLocation = false, hasHealth = true))
        assertEquals(0, WearExerciseService.grantedTypes(health, hasLocation = true, hasHealth = false))
        assertEquals(listOf(health or location, health, location), WearExerciseService.candidateTypes(health or location))
        assertEquals(emptyList<Int>(), WearExerciseService.candidateTypes(0))
        assertEquals(listOf(health), WearExerciseService.lastResortTypes(location, hasLocation = true, hasHealth = true))
        assertEquals(emptyList<Int>(), WearExerciseService.lastResortTypes(location, hasLocation = true, hasHealth = false))
        assertEquals(listOf(health, location), WearExerciseService.lastResortTypes(0, hasLocation = true, hasHealth = true))
    }
}
