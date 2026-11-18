package com.learnrun.feature.report

import android.graphics.Bitmap
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.report.card.CardContent
import com.learnrun.feature.report.card.BitmapCardImage
import com.learnrun.feature.report.card.CardImage
import com.learnrun.feature.report.card.CardMessage
import com.learnrun.feature.report.card.CardPhotoDecoder
import com.learnrun.feature.report.card.RecordCardScreen
import com.learnrun.feature.report.card.RecordCardSection
import com.learnrun.feature.report.card.RecordCardTestTags
import com.learnrun.feature.report.card.RecordCardUiState
import com.learnrun.feature.report.usecase.ComparisonPhrase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

// T069: "오늘의 한 장" → 사진 선택 → 공유 3번 탭, 비교 문구 켜기, 결과 PNG에 EXIF·좌표 문자열 없음, 선택기 취소 → 자동 카드만.
// 사진 없이 닫기 → AUTO 저장은 ResultViewModelTest·RecordCardMakerTest(JVM)가 본다. 에뮬레이터가 없어 지금은 컴파일만 한다.
@RunWith(AndroidJUnit4::class)
class RecordCardTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val content = CardContent(stageNumber = 3, elapsedMs = 1_800_000, inRangeRatioPercent = 88, comparisonText = null)
    private val phrase =
        ComparisonPhrase(
            targetKey = "eiffel",
            ratio = 12.0,
            form = com.learnrun.core.domain.records.ComparisonForm.MULTIPLE_INT,
            displayValue = "에펠탑 높이의 12배를 달렸어요",
        )
    private val photo = Bitmap.createBitmap(40, 50, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }

    /** 결과 화면 블록 → (선택기 결과) → 카드 화면. 선택기는 [picked]로 대신한다. */
    private fun host(
        picked: String?,
        onTap: () -> Unit,
        shared: MutableList<CardImage>,
        autoCards: MutableList<CardImage> = mutableListOf(),
    ) {
        composeRule.setContent {
            var state by remember { mutableStateOf(RecordCardUiState()) }
            LearnRunTheme(darkTheme = false) {
                if (state.editing) {
                    RecordCardScreen(
                        state = state,
                        photo = photo.asImageBitmap(),
                        onToggleComparison = {
                            val on = !state.comparisonOn
                            state =
                                state.copy(comparisonOn = on, content = content.copy(comparisonText = phrase.displayValue.takeIf { on }))
                        },
                        onShare = {
                            onTap()
                            shared += it
                        },
                        onBack = { state = RecordCardUiState() },
                        onShareFailed = { state = state.copy(message = CardMessage.SHARE_FAILED) },
                    )
                } else {
                    // 결과 화면처럼 스크롤 안에 둔다.
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        RecordCardSection(
                            content = content,
                            message = state.message,
                            onPick = {
                                onTap()
                                if (picked != null) {
                                    onTap()
                                    state = RecordCardUiState(photoUri = picked, content = content, comparison = phrase)
                                }
                            },
                            onAutoCardRendered = { autoCards += it },
                        )
                    }
                }
            }
        }
    }

    @Test
    fun pickPhotoAndShareInThreeTaps() {
        var taps = 0
        val shared = mutableListOf<CardImage>()
        host(picked = "content://media/picker/0/photo/1", onTap = { taps++ }, shared = shared)

        composeRule.onNodeWithTag(RecordCardTestTags.PICK).performScrollTo().performClick()
        composeRule.onNodeWithTag(RecordCardTestTags.PHOTO).assertExists()
        composeRule.onNodeWithTag(RecordCardTestTags.SHARE).performScrollTo().performClick()
        composeRule.waitUntil { shared.isNotEmpty() }

        assertEquals(3, taps)
    }

    @Test
    fun comparisonToggleAddsPhrase() {
        host(picked = "content://media/picker/0/photo/1", onTap = {}, shared = mutableListOf())

        composeRule.onNodeWithTag(RecordCardTestTags.PICK).performScrollTo().performClick()
        composeRule.onAllNodesWithText(phrase.displayValue).assertCountEquals(0)
        composeRule.onNodeWithTag(RecordCardTestTags.COMPARISON).performScrollTo().performClick()

        composeRule.onNodeWithText(phrase.displayValue).assertExists()
    }

    @Test
    fun cancelledPickerKeepsAutoCardOnly() {
        val autoCards = mutableListOf<CardImage>()
        host(picked = null, onTap = {}, shared = mutableListOf(), autoCards = autoCards)

        composeRule.onNodeWithTag(RecordCardTestTags.PICK).performScrollTo().performClick()

        composeRule.onAllNodesWithTag(RecordCardTestTags.SHARE).assertCountEquals(0)
        composeRule.waitUntil { autoCards.isNotEmpty() }
    }

    @Test
    fun cardPngHasNoExifOrCoordinates() =
        runBlocking {
            val file = File(context.cacheDir, "picked.jpg")
            file.outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            ExifInterface(file.absolutePath).apply {
                setAttribute(ExifInterface.TAG_GPS_LATITUDE, "37/1,30/1,0/1")
                setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
                setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "127/1,0/1,0/1")
                setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E")
                saveAttributes()
            }
            assertNotNull(ExifInterface(file.absolutePath).getAttribute(ExifInterface.TAG_GPS_LATITUDE))

            val decoded = requireNotNull(CardPhotoDecoder.decode(context, Uri.fromFile(file)))
            val bytes = ByteArrayOutputStream().also(BitmapCardImage(decoded)::writePng).toByteArray()
            val text = String(bytes, Charsets.ISO_8859_1)

            listOf("Exif", "GPS", "37/1", "127/1").forEach { assertFalse(it, text.contains(it)) }
            val out = File(context.cacheDir, "card.png").apply { writeBytes(bytes) }
            assertNull(ExifInterface(out.absolutePath).getAttribute(ExifInterface.TAG_GPS_LATITUDE))
        }
}
