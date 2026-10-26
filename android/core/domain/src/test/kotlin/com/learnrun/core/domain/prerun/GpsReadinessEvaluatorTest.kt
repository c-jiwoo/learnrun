package com.learnrun.core.domain.prerun

import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.fixtures.prerun.FakeLocationUpdates
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** 가상 단조 시각으로 GPS 품질·유예·재탐색 경계값을 검증한다. 실제 위치는 요청하지 않는다. */
class GpsReadinessEvaluatorTest {
    private val evaluator = GpsReadinessEvaluator()

    private fun nanos(ms: Long) = ms * 1_000_000L

    private fun fix(
        ms: Long,
        accuracy: Double = 18.0,
    ) = FakeLocationUpdates.fix(accuracy, nanos(ms))

    private fun GpsReadinessEvaluator.check(
        now: Long,
        fix: LocationFix?,
        permission: LocationPermission = LocationPermission.WHILE_IN_USE,
        availability: LocationAvailability = LocationAvailability.AVAILABLE,
        mode: RunMode = RunMode.PHONE,
    ) = evaluate(now, fix, permission, availability, mode)

    @Test fun `정확도 25m에서 최신 18m fix를 받으면 READY다`() {
        assertEquals(GpsStatus.SEARCHING, evaluator.check(nanos(1_000), fix(0, 25.0)))
        assertEquals(GpsStatus.READY, evaluator.check(nanos(2_000), fix(1_000)))
    }

    @Test fun `20m와 나이 5초는 포함하고 오래된 캐시는 거부한다`() {
        assertEquals(GpsStatus.SEARCHING, evaluator.check(nanos(30_000), fix(0)))
        assertEquals(GpsStatus.READY, evaluator.check(nanos(30_000), fix(25_000, 20.0)))
    }

    @Test fun `미래 시각과 음수 시각 및 비정상 정확도는 READY가 될 수 없다`() {
        for (invalid in listOf(fix(2_000), fix(-1), fix(1_000, Double.NaN), fix(1_000, Double.POSITIVE_INFINITY), fix(1_000, -1.0))) {
            assertEquals(GpsStatus.SEARCHING, GpsReadinessEvaluator().check(nanos(1_000), invalid))
        }
        assertEquals(GpsStatus.SEARCHING, evaluator.check(nanos(6_000), fix(0)))
    }

    @Test fun `READY 뒤 정확도 이탈은 10초까지 유지하고 초과하면 SEARCHING이다`() {
        assertEquals(GpsStatus.READY, evaluator.check(nanos(0), fix(0)))
        assertEquals(GpsStatus.READY, evaluator.check(nanos(1_000), fix(1_000, 30.0)))
        assertEquals(GpsStatus.READY, evaluator.check(nanos(9_000), fix(9_000, 30.0)))
        assertEquals(GpsStatus.READY, evaluator.check(nanos(11_000), fix(11_000, 30.0)))
        assertEquals(GpsStatus.SEARCHING, evaluator.check(nanos(13_000), fix(13_000, 30.0)))
    }

    @Test fun `유예 중 정상 fix가 돌아오면 다음 이탈의 유예를 새로 센다`() {
        evaluator.check(nanos(0), fix(0))
        evaluator.check(nanos(1_000), fix(1_000, 30.0))
        evaluator.check(nanos(9_000), fix(9_000))
        assertEquals(GpsStatus.READY, evaluator.check(nanos(20_000), fix(20_000, 30.0)))
        assertEquals(GpsStatus.READY, evaluator.check(nanos(29_000), fix(29_000, 30.0)))
    }

    @Test fun `새 fix가 끊겨도 캐시가 오래되면 유예 뒤 SEARCHING으로 돌아간다`() {
        val cached = fix(0)
        evaluator.check(nanos(0), cached)
        assertEquals(GpsStatus.READY, evaluator.check(nanos(6_000), cached))
        assertEquals(GpsStatus.SEARCHING, evaluator.check(nanos(17_000), cached))
    }

    @Test fun `연속 탐색 60초에 SLOW이고 READY 상실 뒤에는 탐색 시간을 새로 센다`() {
        assertEquals(GpsStatus.SEARCHING, evaluator.check(nanos(0), null))
        assertEquals(GpsStatus.SEARCHING, evaluator.check(nanos(59_999), null))
        assertEquals(GpsStatus.SLOW, evaluator.check(nanos(60_000), null))
        assertEquals(GpsStatus.READY, evaluator.check(nanos(70_000), fix(70_000)))
        evaluator.check(nanos(80_000), fix(80_000, 30.0))
        assertEquals(GpsStatus.SEARCHING, evaluator.check(nanos(91_000), fix(91_000, 30.0)))
        assertEquals(GpsStatus.SLOW, evaluator.check(nanos(151_000), null))
    }

    @Test fun `권한과 서비스 해제는 유예 없이 막고 복구 후 60초를 다시 센다`() {
        evaluator.check(nanos(0), fix(0))
        assertEquals(GpsStatus.PERMISSION_REQUIRED, evaluator.check(nanos(1_000), fix(1_000), LocationPermission.NONE))
        assertEquals(GpsStatus.SEARCHING, evaluator.check(nanos(100_000), null))
        assertEquals(GpsStatus.SEARCHING, evaluator.check(nanos(159_999), null))
        assertEquals(GpsStatus.LOCATION_OFF, evaluator.check(nanos(160_000), fix(160_000), availability = LocationAvailability.OFF))
        assertEquals(GpsStatus.SEARCHING, evaluator.check(nanos(200_000), null))
        assertEquals(GpsStatus.SLOW, evaluator.check(nanos(260_000), null))
    }

    @Test fun `WATCH는 권한과 무관하게 NOT_USED이며 PHONE 복귀 시 이전 READY를 쓰지 않는다`() {
        evaluator.check(nanos(0), fix(0))
        assertEquals(
            GpsStatus.NOT_USED,
            evaluator.check(nanos(1_000), null, LocationPermission.NONE, LocationAvailability.OFF, RunMode.WATCH),
        )
        assertEquals(GpsStatus.SEARCHING, evaluator.check(nanos(2_000), null))
    }

    @Test fun `화면 재진입 reset과 단조 시각 역행은 이전 유예를 버린다`() {
        evaluator.check(nanos(100_000), fix(100_000))
        evaluator.reset()
        assertEquals(GpsStatus.SEARCHING, evaluator.check(nanos(101_000), null))
        evaluator.check(nanos(102_000), fix(102_000))
        assertEquals(GpsStatus.SEARCHING, evaluator.check(nanos(1_000), fix(102_000)))
    }
}
