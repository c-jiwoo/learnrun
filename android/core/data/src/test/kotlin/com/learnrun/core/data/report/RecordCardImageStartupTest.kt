package com.learnrun.core.data.report

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.report.card.CardContent
import com.learnrun.core.domain.report.card.CardImageSweeper
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.domain.report.card.RecordCard
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.UUID

// MR !121 리뷰: run이 지워져도(버리기·계정 삭제) 카드 이미지 파일이 남는다. 계정 DB가 열리면 한 번 record_cards에 없는 이미지와
// 공유용 복사본을 지운다. 다른 계정 DB가 기기에 있으면 그 계정의 이미지를 알 수 없어 보관 이미지는 지우지 않는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RecordCardImageStartupTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(121)
    private val runId = Id(UUID.fromString("cccccccc-cccc-4ccc-8ccc-000000000121"))
    private val cardId = Id(UUID.fromString("dddddddd-dddd-4ddd-8ddd-000000000121"))
    private lateinit var account: TestAccount

    private val calls = Channel<String>(Channel.UNLIMITED)
    private val sweeper =
        object : CardImageSweeper {
            override suspend fun deleteUnreferenced(keep: Set<String>) {
                calls.send("keep=${keep.sorted()}")
            }

            override suspend fun clearShareCopies() {
                calls.send("clearShare")
            }
        }

    @Before
    fun setUp() {
        account = TestAccount.open()
    }

    @After
    fun tearDown() = account.close()

    private suspend fun saveCard() {
        val outbox = OutboxWriter(ids)
        val runs = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), account.consents(outbox, clock, ids))
        runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
        val card =
            RecordCard(
                id = cardId,
                runId = runId,
                userId = account.userId,
                kind = CardKind.PHOTO,
                content = CardContent(stageNumber = 5, elapsedMs = 1_200_000, inRangeRatioPercent = 88, comparisonText = null),
                imagePath = "cards/$cardId.png",
                createdAt = Instant.parse("2026-10-20T06:31:00Z"),
                sharedAt = null,
            )
        assertEquals(DomainResult.Success(null), RecordCardRepositoryImpl(account.databases).save(card))
    }

    private fun startup(
        accountDatabases: Int,
        block: suspend (RecordCardImageStartup) -> Unit,
    ) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            block(RecordCardImageStartup(account.databases, sweeper, { accountDatabases }, scope))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `계정 DB가 열리면 공유 복사본을 비우고 카드 행에 있는 이미지만 남기도록 한 번 정리한다`() =
        startup(accountDatabases = 1) { startup ->
            saveCard()

            startup.install()

            // Room은 자기 executor에서 읽으므로 실제 시간으로 기다린다.
            assertEquals("clearShare", withTimeout(5_000) { calls.receive() })
            assertEquals("keep=[cards/$cardId.png]", withTimeout(5_000) { calls.receive() })
            assertNull(withTimeoutOrNull(300) { calls.receive() })
        }

    @Test
    fun `다른 계정 DB가 기기에 있으면 공유 복사본만 비운다`() =
        startup(accountDatabases = 2) { startup ->
            saveCard()

            startup.install()

            assertEquals("clearShare", withTimeout(5_000) { calls.receive() })
            assertNull(withTimeoutOrNull(300) { calls.receive() })
        }

    @Test
    fun `계정 DB 파일만 센다`() {
        val names = arrayOf("learnrun-a.db", "learnrun-a.db-wal", "learnrun-a.db-shm", "learnrun-b.db-journal", "migration-test.db")

        assertEquals(1, RecordCardImageStartup.countAccountDatabases(names))
    }
}
