package com.learnrun.core.data.report

import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.report.card.CardContent
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.domain.report.card.RecordCard
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.UUID

// T070: 009 기록 카드 record_cards. 기록당 AUTO·PHOTO 각 1개, 서버 동기화가 없어 outbox를 만들지 않는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RecordCardRepositoryTest {
    private lateinit var account: TestAccount
    private lateinit var repository: RecordCardRepositoryImpl
    private val runId = RepositoryFixtures.WATCH_RUN_ID
    private val createdAt = Instant.parse("2026-10-20T06:31:00Z")

    private fun card(
        id: String,
        kind: CardKind,
        comparisonText: String? = null,
    ) = RecordCard(
        id = Id(UUID.fromString(id)),
        runId = runId,
        userId = account.userId,
        kind = kind,
        content = CardContent(stageNumber = 5, elapsedMs = 1_200_000, inRangeRatioPercent = 88, comparisonText = comparisonText),
        imagePath = "cards/$id.png",
        createdAt = createdAt,
        sharedAt = null,
    )

    @Before
    fun setUp() {
        account = TestAccount.open()
        repository = RecordCardRepositoryImpl(account.databases)
        insertRun(runId)
    }

    @After
    fun tearDown() = account.close()

    private fun insertRun(id: Id) {
        account.db.openHelper.writableDatabase.execSQL(
            """
            INSERT INTO runs (id, user_id, kind, mode, started_at, sync_state, supplemented_groups, goal_snapshot_kind,
                goal_snapshot_ladder_id, goal_snapshot_stage_number, goal_snapshot_goal_axis, goal_snapshot_goal_duration_ms,
                start_axis, start_ladder_id, start_current_stage_number, start_selected_stage_number, start_zone_id,
                start_local_date, start_belonging_week, start_weight_kg, start_weight_source, ended_at, elapsed_ms, moving_ms,
                distance_meters, heart_rate_collected, intervals_present, completed, judgement_status, promotion_applied,
                contract_version, start_local_revision, tracking_local_revision, report_local_revision, judgement_local_revision)
            VALUES ('$id', '${account.userId}', 'MAINTENANCE', 'PHONE', 1792368000000, 'PENDING', '[]', 'STAGE',
                'ladder', 5, 'DURATION', 1200000, 'DURATION', 'ladder', 5, 5, 'Asia/Seoul',
                '2026-10-20', '2026-10-19', 65, 'DEFAULT', 1792369200000, 1200000, 1200000,
                3200, 0, 0, 1, 'NOT_APPLICABLE', 0, '1.1.0', 1, 2, 0, 1)
            """.trimIndent(),
        )
    }

    @Test
    fun `저장한 카드를 그대로 읽고 관찰한다`() =
        runTest {
            val auto = card(AUTO_ID, CardKind.AUTO)
            val photo = card(PHOTO_ID, CardKind.PHOTO, comparisonText = "에펠탑 높이 12개만큼 달렸어요")

            assertEquals(DomainResult.Success(null), repository.save(auto))
            assertEquals(DomainResult.Success(null), repository.save(photo))

            assertEquals(DomainResult.Success(auto), repository.get(runId, CardKind.AUTO))
            assertEquals(DomainResult.Success(photo), repository.get(runId, CardKind.PHOTO))
            assertEquals(listOf(photo, auto), repository.observe(runId).first())
        }

    @Test
    fun `같은 종류를 새로 만들면 교체하고 이전 카드를 돌려준다`() =
        runTest {
            val first = card(PHOTO_ID, CardKind.PHOTO)
            val second = card(OTHER_PHOTO_ID, CardKind.PHOTO, comparisonText = "남산타워 높이 20개만큼 달렸어요")
            repository.save(first)
            repository.save(card(AUTO_ID, CardKind.AUTO))

            assertEquals(DomainResult.Success(first), repository.save(second))

            assertEquals(DomainResult.Success(second), repository.get(runId, CardKind.PHOTO))
            assertEquals(2, repository.observe(runId).first().size)
        }

    @Test
    fun `같은 카드를 다시 저장하면 이전 카드로 돌려주지 않는다`() =
        runTest {
            val auto = card(AUTO_ID, CardKind.AUTO)
            repository.save(auto)

            assertEquals(DomainResult.Success(null), repository.save(auto.copy(imagePath = "cards/again.png")))
            assertEquals("cards/again.png", (repository.get(runId, CardKind.AUTO) as DomainResult.Success).value!!.imagePath)
        }

    @Test
    fun `공유 시각은 마지막 값을 남긴다`() =
        runTest {
            val auto = card(AUTO_ID, CardKind.AUTO)
            repository.save(auto)
            val first = createdAt.plusSeconds(10)
            val second = createdAt.plusSeconds(20)

            assertEquals(DomainResult.Success(Unit), repository.markShared(auto.id, first))
            assertEquals(DomainResult.Success(Unit), repository.markShared(auto.id, second))

            assertEquals(second, (repository.get(runId, CardKind.AUTO) as DomainResult.Success).value!!.sharedAt)
            assertEquals(
                DomainResult.Failure(DomainError.Validation(ValidationCodes.REQUIRED, "id")),
                repository.markShared(Id(UUID.fromString(OTHER_PHOTO_ID)), first),
            )
        }

    @Test
    fun `run 행이 없으면 저장하지 않는다`() =
        runTest {
            val result = repository.save(card(AUTO_ID, CardKind.AUTO).copy(runId = OTHER_RUN_ID))

            assertEquals(DomainResult.Failure(DomainError.Validation(ValidationCodes.REQUIRED, "runId")), result)
        }

    @Test
    fun `다른 계정 카드나 앱 밖 경로는 저장하지 않는다`() =
        runTest {
            val auto = card(AUTO_ID, CardKind.AUTO)

            assertEquals(
                DomainResult.Failure(DomainError.Validation(ValidationCodes.MISMATCH, "userId")),
                repository.save(auto.copy(userId = OTHER_RUN_ID)),
            )
            listOf("/sdcard/DCIM/a.png", "content://media/1", "../cards/a.png", "").forEach { path ->
                assertEquals(
                    DomainResult.Failure(DomainError.Validation(ValidationCodes.INVALID_FORMAT, "imagePath")),
                    repository.save(auto.copy(imagePath = path)),
                )
            }
            assertEquals(DomainResult.Success(null), repository.get(runId, CardKind.AUTO))
        }

    @Test
    fun `표에는 좌표·경로·닉네임 열이 없다`() {
        val columns =
            account.db.openHelper.readableDatabase.query("PRAGMA table_info(record_cards)").use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name"))) }
            }

        assertEquals(
            listOf(
                "id",
                "run_id",
                "user_id",
                "kind",
                "stage_number",
                "elapsed_ms",
                "in_range_ratio_percent",
                "comparison_text",
                "image_path",
                "created_at",
                "shared_at",
            ),
            columns,
        )
        assertFalse(columns.any { it.contains("lat") || it.contains("lng") || it.contains("route") || it.contains("nickname") })
    }

    @Test
    fun `run을 지우면 카드도 지워지고 outbox는 만들지 않는다`() =
        runTest {
            repository.save(card(AUTO_ID, CardKind.AUTO))
            assertTrue(account.outbox().isEmpty())

            runBlocking {
                account.db.openHelper.writableDatabase
                    .execSQL("DELETE FROM runs WHERE id = '$runId'")
            }

            assertEquals(emptyList<RecordCard>(), repository.observe(runId).first())
        }

    @Test
    fun `계정 DB가 잠겨 있으면 Unauthenticated다`() =
        runTest {
            account.close()

            assertEquals(DomainResult.Failure(DomainError.Unauthenticated), repository.get(runId, CardKind.AUTO))
        }

    private companion object {
        const val AUTO_ID = "cccccccc-cccc-4ccc-8ccc-000000000001"
        const val PHOTO_ID = "cccccccc-cccc-4ccc-8ccc-000000000002"
        const val OTHER_PHOTO_ID = "cccccccc-cccc-4ccc-8ccc-000000000003"
        val OTHER_RUN_ID = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000009"))
    }
}
