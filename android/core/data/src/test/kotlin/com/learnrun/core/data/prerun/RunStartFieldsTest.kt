package com.learnrun.core.data.prerun

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CheckInInput
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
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

/** SC-003: 준비 화면이 넘기는 시작 필드가 실제 Room 조회에서도 보존되는지 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RunStartFieldsTest {
    private lateinit var account: TestAccount
    private lateinit var runs: RunRepositoryImpl
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(5064)

    @Before
    fun setUp() {
        account = TestAccount.open()
        val outbox = OutboxWriter(ids)
        runs = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), account.consents(outbox, clock, ids))
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `종류 방식 자동 일시정지와 휴대폰 위치 조합을 Room에서 복원한다`() =
        runTest {
            for (kind in RunKind.entries) {
                for (mode in RunMode.entries) {
                    if (mode == RunMode.WATCH && kind in setOf(RunKind.ASSESSMENT, RunKind.INTERVAL)) continue
                    for (autoPause in listOf(false, true)) {
                        val positions = if (mode == RunMode.PHONE) PhonePosition.entries.toList() else listOf(null)
                        for (position in positions) {
                            val id = ids.newId()
                            val base =
                                if (kind == RunKind.ASSESSMENT) {
                                    TrackingStarts.firstAssessment(startedAt = clock.now(), runId = id)
                                } else {
                                    RepositoryFixtures
                                        .maintenanceStart(
                                            id,
                                        ).copy(kind = kind, startSnapshot = RunFixtures.startSnapshot(id, kind))
                                }
                            val checkIn =
                                if (kind == RunKind.ASSESSMENT) {
                                    null
                                } else {
                                    CheckInInput(true, listOf("KNEE", "CALF"), 4, clock.now().minusSeconds(30))
                                }
                            val weather = listOf(WeatherHour(clock.now(), 5.2, 225.0))
                            val request =
                                base.copy(
                                    mode = mode,
                                    phonePosition = position,
                                    autoPause = autoPause,
                                    checkIn = checkIn,
                                    weather = weather,
                                    startSnapshot = requireNotNull(base.startSnapshot).copy(autoPause = autoPause),
                                )

                            val result = runs.start(request)
                            assertTrue("$kind/$mode/$autoPause/$position: $result", result is DomainResult.Success)
                            val saved = requireNotNull(runs.observe(id).first())
                            assertEquals(kind, saved.kind)
                            assertEquals(mode, saved.mode)
                            assertEquals(position, saved.phonePosition)
                            assertEquals(autoPause, saved.start.autoPause)
                            assertEquals(weather, saved.tracking.weather)
                            if (checkIn == null) {
                                assertNull(saved.checkIn)
                            } else {
                                assertEquals(checkIn.toCheckIn(id), saved.checkIn)
                            }
                            if (mode == RunMode.PHONE) assertNotNull(saved.phonePosition)
                        }
                    }
                }
            }
        }
}
