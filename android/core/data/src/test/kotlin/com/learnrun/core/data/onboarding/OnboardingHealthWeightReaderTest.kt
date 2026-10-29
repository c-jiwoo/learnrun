package com.learnrun.core.data.onboarding

import com.learnrun.core.data.health.HealthConnectPermissionSource
import com.learnrun.core.data.health.HealthConnectPermissionStore
import com.learnrun.core.data.health.HealthWeightChangesReader
import com.learnrun.core.data.health.WeightChanges
import com.learnrun.core.domain.onboarding.port.WeightReading
import com.learnrun.core.domain.records.HealthConnectWeight
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OnboardingHealthWeightReaderTest {
    private val clock = FixedClock(Instant.parse("2026-10-27T18:00:00Z"), ZoneId.of("Asia/Seoul"))
    private var available = true
    private var granted = true
    private var reads = 0
    private var failure: Exception? = null
    private var items = emptyList<HealthConnectWeight>()

    private fun reader(): OnboardingHealthWeightReader =
        OnboardingHealthWeightReader(
            object : HealthWeightChangesReader {
                override suspend fun readSince(token: String?): WeightChanges {
                    reads++
                    assertNull("온보딩 조회는 동기화 토큰을 소비하지 않는다", token)
                    failure?.let { throw it }
                    return WeightChanges(items, "unused-token")
                }
            },
            HealthConnectPermissionStore(
                object : HealthConnectPermissionSource {
                    override fun isAvailable() = available

                    override suspend fun grantedPermissions(): Set<String> =
                        if (granted) setOf(HealthConnectPermissionStore.READ_WEIGHT) else emptySet()
                },
            ),
            clock,
        )

    @Test fun `사용할 수 없거나 권한이 없으면 조회하지 않는다`() =
        runTest {
            available = false
            assertNull(reader().latest())
            available = true
            granted = false
            assertNull(reader().latest())
            assertEquals(0, reads)
        }

    @Test fun `가장 최근 체중과 원본 시간대의 날짜를 반환한다`() =
        runTest {
            items =
                listOf(
                    HealthConnectWeight("new", clock.now(), ZoneOffset.ofHours(-7), 70.2),
                    HealthConnectWeight("old", clock.now().minusSeconds(86_400), null, 71.0),
                )
            assertEquals(WeightReading(70.2, LocalDate.of(2026, 10, 27)), reader().latest())
            assertEquals(1, reads)
        }

    @Test fun `원본 시간대가 없으면 기기 시간대로 날짜를 정한다`() =
        runTest {
            items = listOf(HealthConnectWeight("new", clock.now(), null, 70.2))
            assertEquals(WeightReading(70.2, LocalDate.of(2026, 10, 28)), reader().latest())
        }

    @Test fun `기록이 없거나 권한이 조회 중 취소되면 기본값을 주지 않는다`() =
        runTest {
            assertNull(reader().latest())
            failure = SecurityException("revoked")
            assertNull(reader().latest())
        }

    @Test fun `코루틴 취소는 호출자에게 전달한다`() {
        failure = CancellationException("cancelled")
        assertThrows(CancellationException::class.java) { runTest { reader().latest() } }
    }
}
