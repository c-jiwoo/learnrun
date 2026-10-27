package com.learnrun.app.navigation

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.learnrun.app.watch.RunControllerHarness
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.domain.assessment.AssessmentPlanFactory
import com.learnrun.core.domain.assessment.AssessmentStartMapper
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

/** 실제 ASSESSMENT 바인딩·006 controller·Room을 연결한다. 기기 센서 대신 등록 응답만 제어한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class AssessmentStartIntegrationTest {
    private lateinit var harness: RunControllerHarness
    private val owner = Id(UUID.fromString("00500000-0000-4000-8000-000000000069"))

    @Before fun setUp() =
        runBlocking {
            harness =
                RunControllerHarness(
                    ApplicationProvider.getApplicationContext(),
                    owner,
                    5069,
                )
            harness.open()
        }

    @After fun tearDown() = runBlocking { harness.close() }

    @Test(timeout = 60_000)
    fun `NoPolicyInput 측정 요청도 실제 정책으로 시작하고 측정 기록으로 종료한다`() =
        runBlocking {
            val profile = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, harness.clock, owner).profile
            harness.databases
                .require()
                .userProfileDao()
                .upsert(profile.toEntity(null, null))
            val controller = harness.controller()
            val plan = requireNotNull(AssessmentPlanFactory.create(profile, null).getOrNull())
            val request = requireNotNull(AssessmentStartMapper.toStartRequest(plan, RunMode.PHONE, PhonePosition.HAND, false).getOrNull())
            assertNull(request.startSnapshot)
            val result = controller.start(RunStartRequest(request))
            assertTrue("$result", result is DomainResult.Success)
            val id = requireNotNull(result.getOrNull())
            assertEquals(
                RunKind.ASSESSMENT,
                harness.runs
                    .observe(id)
                    .first()!!
                    .kind,
            )
            assertNotNull(harness.holder.snapshot.value)
            assertEquals(DomainResult.Success(Unit), controller.finish())
            assertEquals(id, harness.holder.finishedRun.value)
            val saved = harness.runs.observe(id).first()!!
            assertNull(saved.checkIn)
            assertNull(saved.tracking.completed)
            assertNotNull(saved.endedAt)
        }
}
