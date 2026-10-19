package com.learnrun.core.data.debug

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.repository.ConsentRepositoryImpl
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.port.RunQuery
import com.learnrun.core.fixtures.SampleRepositories
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// debug 샘플 주입이 Room repository에서도 모든 시나리오를 넣을 수 있는지 본다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoomFoundationSeedWriterTest {
    @Test
    fun `모든 샘플 시나리오를 Room에 넣고 outbox를 남긴다`() =
        runTest {
            for (scenario in SampleScenario.entries) {
                val account = TestAccount.open()
                try {
                    val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
                    val ids = SeededIdGenerator(5)
                    val outbox = OutboxWriter(ids)
                    val bundle = SampleRunGenerator.generate(scenario, seed = 11, clock = clock, owner = account.userId)
                    val repositories =
                        SampleRepositories(
                            profile = ProfileRepositoryImpl(account.databases, outbox, clock, ids),
                            stage = StageRepositoryImpl(account.databases, outbox, clock, ruleEngine = null),
                            run = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier()),
                            consent = ConsentRepositoryImpl(account.databases, outbox, clock, ids),
                            foundation = RoomFoundationSeedWriter(account.databases, outbox),
                        )

                    val result = bundle.seedInto(repositories)

                    assertTrue("$scenario: $result", result is DomainResult.Success)
                    val stored = repositories.run.observePage(RunQuery(limit = 100)).first()
                    assertEquals("$scenario", bundle.runs.map { it.id }.toSet(), stored.map { it.id }.toSet())
                    assertEquals("$scenario", bundle.stageState, repositories.stage.observe().first())
                    assertTrue("$scenario", account.outbox().isNotEmpty())
                } finally {
                    account.close()
                }
            }
        }
}
