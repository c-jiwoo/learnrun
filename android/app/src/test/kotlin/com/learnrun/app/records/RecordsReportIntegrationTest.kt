package com.learnrun.app.records

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.learnrun.app.navigation.LearnRunNavHost
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.entity.run.RunCompletionOriginEntity
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.records.DistanceMilestoneRepositoryImpl
import com.learnrun.core.data.records.MilestoneOnRunCompleted
import com.learnrun.core.data.records.ResultSeenRepositoryImpl
import com.learnrun.core.data.report.RecordCardRepositoryImpl
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.records.ComparisonPhraseFormatter
import com.learnrun.core.domain.records.ComparisonTargetCatalog
import com.learnrun.core.domain.records.ViewOrigin
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import com.learnrun.feature.report.card.CardImage
import com.learnrun.feature.report.card.CardImageStore
import com.learnrun.feature.report.card.CardPhoto
import com.learnrun.feature.report.card.RecordCardMaker
import com.learnrun.feature.report.card.RecordCardViewModel
import com.learnrun.feature.report.navigation.ReportRoutes
import com.learnrun.feature.report.usecase.MilestoneCelebration
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class RecordsReportIntegrationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val clock = RecordsScenarios.clock()
    private val ids = SeededIdGenerator(1197)
    private val fixture = RecordsScenarios.generate(RecordsScenario.MILESTONE_ONCE)
    private val run = fixture.foundation.runs.last()
    private lateinit var databases: UserDatabaseProvider
    private lateinit var db: LearnRunDatabase

    @Before fun setUp() =
        runBlocking {
            databases =
                UserDatabaseProvider(ApplicationProvider.getApplicationContext()) { context, _ ->
                    Room.inMemoryDatabaseBuilder(context, LearnRunDatabase::class.java).allowMainThreadQueries().build()
                }
            db = databases.open(run.userId)
            fixture.foundation.runs.forEach { db.runDao().upsertAggregate(it.toAggregate()) }
        }

    @After fun tearDown() = runBlocking { databases.lock() }

    @Test fun `NEW_RESULT actual result route records first RESULT_SCREEN visit only`() {
        val seen = ResultSeenRepositoryImpl(databases, clock)
        val signedIn = mutableStateOf(true)
        lateinit var nav: NavHostController
        assertTrue(runBlocking { run.id in seen.observeNewResultIds().first() })
        compose.setContent {
            nav = rememberNavController()
            LearnRunTheme {
                LearnRunNavHost(
                    navController = nav,
                    signedIn = signedIn.value,
                    stageAccountId = run.userId,
                    resultSeen = seen,
                    resultScreen = { _, _, _, _, _ -> Text("Result body") },
                )
            }
        }

        fun visit(id: String) {
            compose.runOnIdle { nav.navigate(ReportRoutes.result(id)) }
            compose.waitForIdle()
        }
        visit("invalid-id")
        assertTrue(runBlocking { run.id in seen.observeNewResultIds().first() })
        visit(run.id.toString())
        compose.waitUntil {
            runBlocking { db.runResultViewDao().get(run.userId.toString(), run.id.toString()) != null }
        }
        val first = runBlocking { db.runResultViewDao().get(run.userId.toString(), run.id.toString())!! }
        assertEquals(ViewOrigin.RESULT_SCREEN, first.origin)
        assertFalse(runBlocking { run.id in seen.observeNewResultIds().first() })
        compose.runOnIdle { nav.popBackStack() }
        visit(run.id.toString())
        assertEquals(first, runBlocking { db.runResultViewDao().get(run.userId.toString(), run.id.toString()) })
        val unseen = fixture.foundation.runs.first()
        compose.runOnIdle { signedIn.value = false }
        compose.waitForIdle()
        visit(unseen.id.toString())
        assertNull(runBlocking { db.runResultViewDao().get(run.userId.toString(), unseen.id.toString()) })
    }

    @Test fun `MILESTONE_ONCE real records repository feeds report celebration and saved card phrase`() =
        runBlocking {
            compose.setContent { }
            db.runCompletionOriginDao().insertIfAbsent(RunCompletionOriginEntity(run.id.toString(), CompletionOrigin.LOCAL_FINISH))
            MilestoneOnRunCompleted(
                databases,
                clock,
                ids,
            ).apply(databases.current.value!!, run.id.toString(), CompletionOrigin.LOCAL_FINISH)
            val milestones = DistanceMilestoneRepositoryImpl(databases, clock, ids, Random(1197))
            val celebration = MilestoneCelebration(milestones)
            val pending = requireNotNull(celebration.find(run.id))
            assertEquals("MARIANA_TRENCH", pending.shown.targetKey)
            val before = db.outboxDao().listAll().filter { it.kind == OutboxKind.MILESTONE }
            assertEquals(DomainResult.Success(Unit), celebration.markShown(run.id, pending))
            val row = db.distanceMilestoneDao().get(run.userId.toString(), pending.shown.targetKey)!!
            assertNotNull(row.celebratedAt)
            val after = db.outboxDao().listAll().filter { it.kind == OutboxKind.MILESTONE }
            assertEquals(before.size + pending.targetKeys.size, after.size)
            assertNull(celebration.find(run.id))
            assertEquals(DomainResult.Success(Unit), celebration.markShown(run.id, pending))
            assertEquals(after, db.outboxDao().listAll().filter { it.kind == OutboxKind.MILESTONE })
            assertEquals(row, db.distanceMilestoneDao().get(run.userId.toString(), pending.shown.targetKey))

            val runs =
                object : RunRepository by InMemoryRunRepository(run.userId, clock, ids) {
                    override fun observe(id: RunId): Flow<RunRecord?> = flowOf(run.takeIf { it.id == id })
                }
            val cards = RecordCardRepositoryImpl(databases)
            val images =
                object : CardImageStore {
                    override suspend fun write(
                        cardId: Id,
                        image: CardImage,
                    ): DomainResult<String> = DomainResult.Success("cards/$cardId.png")

                    override suspend fun writePhoto(
                        cardId: Id,
                        photo: CardPhoto,
                    ): DomainResult<String> = DomainResult.Success("cards/$cardId-photo.webp")

                    override suspend fun exists(path: String) = true

                    override suspend fun delete(path: String) = Unit
                }
            lateinit var vm: RecordCardViewModel
            compose.runOnIdle {
                vm =
                    RecordCardViewModel(
                        SavedStateHandle(mapOf(ReportRoutes.RUN_ID to run.id.toString())),
                        RecordCardMaker(runs, cards, images, ids, clock),
                        milestones,
                    )
                vm.onPhotoPicked("content://photo")
            }
            compose.waitUntil {
                compose.runOnIdle { }
                vm.uiState.value.content != null
            }
            val phrase = requireNotNull(vm.uiState.value.comparison)
            val total = milestones.observeCumulative().first().totalMeters
            val expected =
                ComparisonPhraseFormatter
                    .format(
                        total,
                        requireNotNull(ComparisonTargetCatalog.find(phrase.targetKey)),
                    ).displayValue
            compose.runOnIdle {
                vm.toggleComparison()
                vm.share(CardImage { })
            }
            compose.waitUntil {
                compose.runOnIdle { }
                runBlocking { (cards.get(run.id, CardKind.PHOTO) as DomainResult.Success).value != null }
            }
            val saved = (cards.get(run.id, CardKind.PHOTO) as DomainResult.Success).value!!
            assertEquals(
                expected,
                vm.uiState.value.content!!
                    .comparisonText,
            )
            assertEquals(expected, saved.content.comparisonText)
        }
}
