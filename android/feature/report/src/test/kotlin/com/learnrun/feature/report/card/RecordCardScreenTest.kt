package com.learnrun.feature.report.card

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.SavedStateHandle
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.report.card.CardContent
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.feature.report.ResultFixtures
import com.learnrun.feature.report.ResultFixtures.record
import com.learnrun.feature.report.ResultFixtures.report
import com.learnrun.feature.report.navigation.ReportRoutes
import com.learnrun.feature.report.usecase.ComparisonPhrase
import com.learnrun.feature.report.usecase.CumulativeDistanceCard
import com.learnrun.feature.report.usecase.DistanceMilestoneRepository
import com.learnrun.feature.report.usecase.MilestoneForRun
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import java.time.ZoneId

// T069: "오늘의 한 장" → 사진 선택 → 공유 3번 탭, 비교 문구 켜기, 선택기 취소 → 자동 카드만, 카드에 위치·경로·닉네임 없음.
// 같은 내용의 기기 테스트는 androidTest/RecordCardTest.kt이고, 에뮬레이터가 없어 여기 Robolectric으로 돌린다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecordCardScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val clock = FixedClock(Instant.parse("2026-10-22T09:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val runs = MutableStateFlow<RunRecord?>(record(report = report(ratio = 0.889)))
    private val cards = FakeRecordCards()
    private val images = FakeCardImages()
    private val phrase =
        ComparisonPhrase(
            targetKey = "eiffel",
            ratio = 12.0,
            form = com.learnrun.core.domain.records.ComparisonForm.MULTIPLE_INT,
            displayValue = "에펠탑 높이의 12배를 달렸어요",
        )
    private var phrases = listOf(phrase)

    private val runRepository: RunRepository =
        object : RunRepository by InMemoryRunRepository(ResultFixtures.RUN_ID, clock, SeededIdGenerator(1)) {
            override fun observe(id: RunId): Flow<RunRecord?> = runs
        }

    private val milestones =
        object : DistanceMilestoneRepository {
            override fun observeForRun(runId: RunId): Flow<List<MilestoneForRun>> = flowOf(emptyList())

            override suspend fun markCelebrated(
                runId: RunId,
                targetKey: String,
            ): DomainResult<Unit> = DomainResult.Success(Unit)

            override fun observeCumulative(): Flow<CumulativeDistanceCard> = flowOf(CumulativeDistanceCard(4_000.0, listOf(phrase), false))

            override fun phrasesFor(
                totalMeters: Double,
                previousFirstKey: String?,
            ): List<ComparisonPhrase> = phrases
        }

    private val content = CardContent(stageNumber = 3, elapsedMs = 1_800_000, inRangeRatioPercent = 88, comparisonText = null)
    private val photo = Bitmap.createBitmap(40, 50, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.GREEN) }

    private fun viewModel(handle: SavedStateHandle = SavedStateHandle(mapOf(ReportRoutes.RUN_ID to ResultFixtures.RUN_ID.toString()))) =
        RecordCardViewModel(
            handle,
            RecordCardMaker(runRepository, cards, images, SeededIdGenerator(5), clock),
            milestones,
        )

    /** 공유하기로 연 카드 시트만 그린다. 사진은 없다. */
    private fun shareSheet(vm: RecordCardViewModel) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                val state by vm.uiState.collectAsState()
                if (state.editing) {
                    RecordCardScreen(
                        state = state,
                        photo = null,
                        onToggleComparison = vm::toggleComparison,
                        onShare = { vm.share(it) },
                        onBack = vm::closeEditor,
                        onShareFailed = vm::onShareFailed,
                    )
                }
            }
        }
    }

    /** 결과 화면 맨 아래 블록과 카드 화면을 ResultRoute처럼 바꿔 그린다. 선택기는 [pickAnswer]로 대신한다. */
    private fun host(
        vm: RecordCardViewModel,
        pickAnswer: String?,
        onTap: () -> Unit = {},
        onAuto: (CardImage) -> Unit = {},
    ) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                val state by vm.uiState.collectAsState()
                if (state.editing) {
                    RecordCardScreen(
                        state = state,
                        photo = photo.asImageBitmap(),
                        onToggleComparison = vm::toggleComparison,
                        onShare = {
                            onTap()
                            vm.share(it)
                        },
                        onBack = vm::closeEditor,
                        onShareFailed = vm::onShareFailed,
                    )
                } else {
                    // 결과 화면처럼 스크롤 안에 둔다.
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        RecordCardSection(
                            content = content,
                            message = state.message,
                            onPick = {
                                onTap()
                                // 사진 선택기에서 사진 하나를 누르는 탭.
                                if (pickAnswer != null) onTap()
                                vm.onPhotoPicked(pickAnswer)
                            },
                            onAutoCardRendered = onAuto,
                        )
                    }
                }
            }
        }
    }

    /** Robolectric은 화면을 그리지 않으니 한 번 그려 GraphicsLayer에 미리보기를 기록하게 한다. 기기에서는 매 프레임 그린다. */
    private fun drawFrame() {
        composeRule.onRoot().captureToImage()
    }

    @Test
    fun `share opens a card without a photo and requests sharing an automatic card`() {
        val vm = viewModel()
        composeRule.setContent {
            LearnRunTheme {
                val state by vm.uiState.collectAsState()
                if (state.editing) {
                    RecordCardScreen(
                        state = state,
                        photo = null,
                        onToggleComparison = vm::toggleComparison,
                        onShare = { vm.share(it) },
                        onBack = vm::closeEditor,
                        onShareFailed = vm::onShareFailed,
                    )
                }
            }
        }
        composeRule.runOnIdle { vm.openEditor() }
        composeRule.waitUntil { vm.uiState.value.content != null }
        assertEquals(null, vm.uiState.value.photoUri)
        drawFrame()
        composeRule.onNodeWithTag(RecordCardTestTags.SHARE).performScrollTo().performClick()
        composeRule.waitUntil { cards.cards.value.isNotEmpty() }
        val request = runBlocking { vm.shareRequests.first() }
        assertEquals(
            CardKind.AUTO,
            cards.cards.value
                .single()
                .kind,
        )
        assertEquals(
            cards.cards.value
                .single()
                .id,
            request.cardId,
        )
        composeRule.runOnIdle { vm.closeEditor() }
        assertTrue(!vm.uiState.value.editing)
    }

    // MR !637 리뷰: 비교 문구를 켜고 사진 없이 공유하면 문구가 든 자동 카드로 저장하고 그 카드를 공유한다.
    @Test
    fun `비교 문구를 켜고 사진 없이 공유하면 문구가 든 자동 카드로 저장한다`() {
        val vm = viewModel()
        shareSheet(vm)
        composeRule.runOnIdle { vm.openEditor() }
        composeRule.waitUntil { vm.uiState.value.content != null }

        composeRule.onNodeWithTag(RecordCardTestTags.COMPARISON).performScrollTo().performClick()
        composeRule.onNodeWithText(phrase.displayValue).assertExists()
        drawFrame()
        composeRule.onNodeWithTag(RecordCardTestTags.SHARE).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) { cards.cards.value.isNotEmpty() }

        val card = cards.cards.value.single()
        assertEquals(CardKind.AUTO, card.kind)
        assertEquals(phrase.displayValue, card.content.comparisonText)
        assertEquals(card.id, runBlocking { vm.shareRequests.first() }.cardId)
    }

    // MR !637 리뷰: 공유하기로 연 시트는 프로세스가 다시 만들어져도 열린 채로 돌아오고, 닫으면 저장된 열림 상태도 지운다.
    @Test
    fun `공유하기로 연 카드 시트는 저장 상태에서 다시 열리고 닫으면 열림 상태를 지운다`() {
        val handle = SavedStateHandle(mapOf(ReportRoutes.RUN_ID to ResultFixtures.RUN_ID.toString()))
        val vm = viewModel(handle)

        vm.openEditor()
        assertTrue(vm.uiState.value.editing)
        assertEquals(true, handle.get<Boolean>("report_card_editor"))
        // 같은 SavedStateHandle로 ViewModel을 다시 만들면(프로세스 복원) 시트가 열린 채다.
        assertTrue(viewModel(handle).uiState.value.editing)

        vm.closeEditor()
        assertTrue(!vm.uiState.value.editing)
        assertEquals(false, handle.get<Boolean>("report_card_editor"))
        assertTrue(!viewModel(handle).uiState.value.editing)
    }

    @Test
    fun `사진 없이 연 카드 시트는 사진 촬영하기로, 사진을 고른 뒤에는 다시 찍기로 보인다`() {
        var state by mutableStateOf(RecordCardUiState(content = content, editorOpen = true))
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                RecordCardScreen(
                    state = state,
                    photo = null,
                    onToggleComparison = {},
                    onShare = {},
                    onBack = {},
                    onShareFailed = {},
                    onRetake = {},
                    onPickFromAlbum = {},
                )
            }
        }

        composeRule.onNodeWithTag(RecordCardTestTags.RETAKE).assertTextEquals("사진 촬영하기")
        composeRule.runOnIdle { state = state.copy(photoUri = "content://cards/photo.jpg") }
        composeRule.onNodeWithTag(RecordCardTestTags.RETAKE).assertTextEquals("다시 찍기")
    }

    @Test
    fun `자동 카드에는 스테이지·달린 시간·목표 페이스를 지킨 시간만 있고 위치·경로·닉네임은 없다`() {
        var auto: CardImage? = null
        host(viewModel(), pickAnswer = null, onAuto = { auto = it })

        composeRule.onNodeWithText("스테이지 3").assertExists()
        composeRule.onNodeWithText("30:00").assertExists()
        composeRule.onNodeWithText("목표 페이스를 지킨 시간 88%").assertExists()
        listOf("37.5", "127.0", "러너", "경로", "출발", "도착").forEach {
            composeRule.onAllNodesWithText(it, substring = true).assertCountEquals(0)
        }
        drawFrame()
        composeRule.waitUntil { auto != null }
    }

    @Test
    fun `오늘의 한 장에서 사진을 고르고 공유까지 3번 탭이면 사진 카드를 저장하고 공유를 요청한다`() {
        var taps = 0
        val vm = viewModel()
        val requests = mutableListOf<ShareRequest>()
        host(vm, pickAnswer = "content://media/picker/0/photo/1", onTap = { taps++ })

        composeRule.onNodeWithTag(RecordCardTestTags.PICK).performScrollTo().performClick()
        composeRule.onNodeWithTag(RecordCardTestTags.PHOTO).assertExists()
        composeRule.onNodeWithText("목표 페이스를 지킨 시간 88%").assertExists()
        drawFrame()
        composeRule.onNodeWithTag(RecordCardTestTags.SHARE).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { cards.get(ResultFixtures.RUN_ID, CardKind.PHOTO) }.let { (it as DomainResult.Success).value != null }
        }
        runBlocking { requests += vm.shareRequests.first() }

        assertEquals(3, taps)
        val card = cards.cards.value.single()
        assertEquals(CardKind.PHOTO, card.kind)
        assertEquals(listOf(ShareRequest(card.id, card.imagePath)), requests)
        assertTrue(images.files.getValue(card.imagePath).isNotEmpty())
    }

    @Test
    fun `비교 문구를 켜면 카드에 011 문구가 더해지고 그 문구로 저장한다`() {
        val vm = viewModel()
        host(vm, pickAnswer = "content://media/picker/0/photo/1")

        composeRule.onNodeWithTag(RecordCardTestTags.PICK).performScrollTo().performClick()
        composeRule.onAllNodesWithText(phrase.displayValue).assertCountEquals(0)
        // 비교 문구 줄은 스위치다.
        composeRule
            .onNodeWithTag(RecordCardTestTags.COMPARISON)
            .assertIsOff()
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithText(phrase.displayValue).assertExists()
        composeRule.onNodeWithTag(RecordCardTestTags.COMPARISON).assertIsOn()

        drawFrame()
        composeRule.onNodeWithTag(RecordCardTestTags.SHARE).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) { cards.cards.value.isNotEmpty() }

        assertEquals(
            phrase.displayValue,
            cards.cards.value
                .single()
                .content.comparisonText,
        )
    }

    // MR !121 리뷰: 미리보기를 이미지로 바꾸지 못하면 조용히 무시하지 않고 공유 실패 안내를 보인다.
    @Test
    fun `카드 이미지를 만들지 못하면 공유 실패를 알리고 카드를 저장하지 않는다`() {
        host(viewModel(), pickAnswer = "content://media/picker/0/photo/1")

        composeRule.onNodeWithTag(RecordCardTestTags.PICK).performScrollTo().performClick()
        // 그리기 전이라 GraphicsLayer가 비어 있어 이미지로 바꾸지 못한다.
        composeRule.onNodeWithTag(RecordCardTestTags.SHARE).performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("카드를 공유하지 못했어요. 다시 눌러 주세요.").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(cards.cards.value.isEmpty())
    }

    @Test
    fun `비교 문구가 없으면 비교 문구 넣기를 보이지 않는다`() {
        phrases = emptyList()
        host(viewModel(), pickAnswer = "content://media/picker/0/photo/1")

        composeRule.onNodeWithTag(RecordCardTestTags.PICK).performScrollTo().performClick()

        composeRule.onAllNodesWithTag(RecordCardTestTags.COMPARISON).assertCountEquals(0)
    }

    @Test
    fun `선택기를 취소하면 카드 화면을 열지 않고 사진 카드도 만들지 않는다`() {
        host(viewModel(), pickAnswer = null)

        composeRule.onNodeWithTag(RecordCardTestTags.PICK).performScrollTo().performClick()

        composeRule.onAllNodesWithTag(RecordCardTestTags.SHARE).assertCountEquals(0)
        assertTrue(cards.cards.value.isEmpty())
    }

    @Test
    fun `선택기를 열 수 없으면 자동 카드만 만든다고 알린다`() {
        val vm = viewModel()
        host(vm, pickAnswer = null)

        vm.onPickerUnavailable()

        composeRule.onNodeWithText("사진을 고를 수 없어서 자동 카드만 만들어요.").assertExists()
    }

    @Test
    fun `카드 화면에서 돌아가면 결과 화면 블록으로 돌아온다`() {
        host(viewModel(), pickAnswer = "content://media/picker/0/photo/1")

        composeRule.onNodeWithTag(RecordCardTestTags.PICK).performScrollTo().performClick()
        composeRule.onNodeWithTag(RecordCardTestTags.BACK).performScrollTo().performClick()

        composeRule.onNodeWithTag(RecordCardTestTags.PICK).assertExists()
        assertTrue(cards.cards.value.isEmpty())
    }

    @Test
    fun `자동 카드 블록에 앨범에서 고르기가 있고 누르면 앨범을 연다`() {
        var camera = 0
        var album = 0
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RecordCardSection(
                        content = content,
                        message = null,
                        onPick = { camera += 1 },
                        onAutoCardRendered = null,
                        onPickFromAlbum = { album += 1 },
                    )
                }
            }
        }

        composeRule.onNodeWithTag(RecordCardTestTags.PICK).performScrollTo().performClick()
        composeRule.onNodeWithText("앨범에서 고르기").performScrollTo().performClick()

        assertEquals(1, camera)
        assertEquals(1, album)
    }

    @Test
    fun `카드 시트에서 다시 찍기와 앨범에서 고르기로 사진을 바꾼다`() {
        var retake = 0
        var album = 0
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                RecordCardScreen(
                    state = RecordCardUiState(content = content, photoUri = "content://cards/photo.jpg"),
                    photo = photo.asImageBitmap(),
                    onToggleComparison = {},
                    onShare = {},
                    onBack = {},
                    onShareFailed = {},
                    onRetake = { retake += 1 },
                    onPickFromAlbum = { album += 1 },
                )
            }
        }

        composeRule.onNodeWithTag(RecordCardTestTags.RETAKE).performScrollTo().performClick()
        composeRule.onNodeWithTag(RecordCardTestTags.PICK_ALBUM).performScrollTo().performClick()

        assertEquals(1, retake)
        assertEquals(1, album)
    }

    @Test
    fun `새 촬영 파일을 만들 때 지금 쓰는 사진만 남기고 이전 촬영 파일을 지운다`() {
        val cacheDir = composeRule.activity.cacheDir

        // 카메라가 사진을 써 넣은 것처럼 파일을 만든다. 카드에는 FileProvider URI로 들어가 마지막 경로가 파일 이름이다.
        fun capture(keep: String?) = CardCameraCapture.newPhotoFile(cacheDir, keep).apply { writeText("photo") }

        val first = capture(keep = null)
        Thread.sleep(2)
        val second = capture(keep = "content://com.learnrun.cards/card_photos/${first.name}")
        Thread.sleep(2)
        CardCameraCapture.newPhotoFile(cacheDir, keep = "content://com.learnrun.cards/card_photos/${second.name}")

        assertEquals(listOf(second.name), File(cacheDir, CardCameraCapture.DIRECTORY).listFiles()!!.map { it.name })
    }
}
