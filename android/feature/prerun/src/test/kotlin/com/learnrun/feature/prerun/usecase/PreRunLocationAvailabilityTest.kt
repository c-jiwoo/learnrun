package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.prerun.FakeLocationUpdates
import com.learnrun.core.fixtures.prerun.FakeTodayRunPlanReader
import com.learnrun.core.fixtures.prerun.PreRunPlans
import com.learnrun.feature.prerun.PreRunRoute
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

/** 006 위치 port의 서비스 상태만 관찰한다. 상태 확인 때문에 고정밀 위치 요청을 시작하지 않는다. */
class PreRunLocationAvailabilityTest {
    private val ids = SeededIdGenerator(5040)
    private val clock = FixedClock(Instant.parse("2026-10-22T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, ids.newId())
    private val locations = FakeLocationUpdates(LocationAvailability.OFF)
    private val observer =
        ObservePreRunState(FakeTodayRunPlanReader(PreRunPlans.ready(bundle)), profiles = flowOf(bundle.profile), locations = locations)

    @Test fun `서비스 OFF는 스테이지와 측정 준비 상태 모두에 반영된다`() =
        runTest {
            for (entry in listOf(PreRunRoute.stage(), PreRunRoute.assessment(MeasurementType.FIRST))) {
                val state = observer(entry, flowOf(null)).first()
                assertEquals(GpsStatus.LOCATION_OFF, state.gps)
            }
            assertEquals(0, locations.fixSubscribers.value)
        }

    @Test fun `서비스가 켜져도 fix 없이 READY가 되지 않는다`() =
        runTest {
            locations.setAvailability(LocationAvailability.AVAILABLE)
            assertEquals(GpsStatus.SEARCHING, observer(PreRunRoute.stage(), flowOf(null)).first().gps)
            assertTrue(locations.fixSubscribers.value == 0)
        }
}
