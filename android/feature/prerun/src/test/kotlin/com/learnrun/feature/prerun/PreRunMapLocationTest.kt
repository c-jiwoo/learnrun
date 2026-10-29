package com.learnrun.feature.prerun

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.learnrun.core.designsystem.component.RunMapDot
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.prerun.PreRunGpsReading
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.WindForecast
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.feature.prerun.section.PreRunMapCard
import com.learnrun.feature.prerun.section.WeatherSectionTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 017 T067: 출발 전 지도는 GPS로 잡은 지금 위치만 넘기고, 위치를 모르는 상태에서는 임의 위치를 보이지 않는다(FR-021).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PreRunMapLocationTest {
    @get:Rule
    val compose = createComposeRule()

    private val fix = LocationFix(0L, 37.5283, 126.9327, null, 5.0, null)

    @Test
    fun `잡혔거나 찾는 중에 받은 위치는 지도에 넘기고 권한 없음·위치 꺼짐·워치만이면 넘기지 않는다`() {
        assertEquals(fix, mapLocationOf(PreRunGpsReading(GpsStatus.READY, fix)))
        assertEquals(fix, mapLocationOf(PreRunGpsReading(GpsStatus.SEARCHING, fix)))
        assertNull(mapLocationOf(PreRunGpsReading(GpsStatus.SEARCHING, null)))
        assertNull(mapLocationOf(PreRunGpsReading(GpsStatus.PERMISSION_REQUIRED, fix)))
        assertNull(mapLocationOf(PreRunGpsReading(GpsStatus.LOCATION_OFF, fix)))
        assertNull(mapLocationOf(PreRunGpsReading(GpsStatus.NOT_USED, fix)))
    }

    @Test
    fun `지도 슬롯이 있으면 GPS 상태 표시와 위치를 넘겨 실제 지도를 그린다`() {
        var received: Pair<RunMapDot, LocationFix?>? = null
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                PreRunMapCard(
                    weather = WindForecast.Unavailable,
                    gps = GpsStatus.READY,
                    location = fix,
                    map = { dot, _, _, location, modifier ->
                        received = dot to location
                        Box(modifier)
                    },
                )
            }
        }

        compose.onNodeWithTag(WeatherSectionTags.LOCATION_MAP).assertExists()
        assertEquals(RunMapDot.PIN to fix, received)
    }

    @Test
    fun `위치 표시를 그리지 않는 상태면 남은 위치가 있어도 지도에 넘기지 않는다`() {
        var received: Pair<RunMapDot, LocationFix?>? = null
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                PreRunMapCard(
                    weather = WindForecast.Unavailable,
                    gps = GpsStatus.NOT_USED,
                    location = fix,
                    map = { dot, _, _, location, modifier ->
                        received = dot to location
                        Box(modifier)
                    },
                )
            }
        }

        assertEquals(RunMapDot.NONE to null, received)
    }
}
