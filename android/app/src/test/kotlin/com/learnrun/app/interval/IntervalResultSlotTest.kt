package com.learnrun.app.interval

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.learnrun.app.navigation.ResultSlots
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.report.chart.Band
import com.learnrun.core.domain.report.chart.BandKind
import com.learnrun.core.domain.report.chart.ChartSeriesBuilder
import com.learnrun.core.domain.report.slot.IntervalSectionMapper
import com.learnrun.core.fixtures.interval.IntervalSamples
import com.learnrun.feature.interval.result.IntervalResultSectionTestTags
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 007 T036: 앱이 009 결과 화면 인터벌 자리에 007 `IntervalResultSection`을 꽂는지, 009 지표 그래프의 빠른·회복 띠가
 * 007이 저장한 `intervals`의 시작·끝과 같은지 본다(FR-020·FR-023).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class IntervalResultSlotTest {
    @get:Rule
    val compose = createComposeRule()

    private val record = IntervalSamples.completed()

    @Test
    fun `앱 결과 화면 slot은 인터벌 자리에 009 기본 렌더러 대신 007 결과 섹션을 그린다`() {
        val model = requireNotNull(IntervalSectionMapper.map(record))

        compose.setContent { LearnRunTheme(darkTheme = false) { ResultSlots.intervalSection(model) } }

        compose.onNodeWithTag(IntervalResultSectionTestTags.SECTION).assertIsDisplayed()
        model.segments.forEach { bar -> compose.onNodeWithTag(IntervalResultSectionTestTags.bar(bar.index)).assertExists() }
    }

    @Test
    fun `009 그래프의 빠른·회복 띠는 저장된 구간 시작·끝과 같다`() {
        val intervals = requireNotNull(record.tracking.intervals)
        val expected =
            intervals
                .filter { it.kind == IntervalKind.FAST || it.kind == IntervalKind.RECOVERY }
                .map {
                    Band(
                        if (it.kind == IntervalKind.FAST) BandKind.FAST else BandKind.RECOVERY,
                        requireNotNull(it.startedAt),
                        requireNotNull(it.endedAt),
                    )
                }

        val bands = ChartSeriesBuilder.build(record).bands.filter { it.kind == BandKind.FAST || it.kind == BandKind.RECOVERY }

        assertEquals(12, expected.size)
        assertEquals(expected, bands)
    }
}
