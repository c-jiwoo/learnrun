package com.learnrun.feature.report.card

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.report.card.CardContent
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.domain.report.card.CardPhotoFiles
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.feature.report.ResultFixtures
import com.learnrun.feature.report.ResultFixtures.record
import com.learnrun.feature.report.ResultFixtures.report
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

// T069·T072·T075: 카드 저장 순서. 이미지는 files/cards/{id}.png, 기록당 종류별 1개(바뀐 이전 이미지는 지움),
// 사진 카드가 있으면 자동 카드를 만들지 않음, 공유 시각 기록.
class RecordCardMakerTest {
    private val now = Instant.parse("2026-10-22T09:00:00Z")
    private val clock = FixedClock(now, ZoneId.of("Asia/Seoul"))
    private val runs = MutableStateFlow<RunRecord?>(record(report = report(ratio = 0.889)))
    private val cards = FakeRecordCards()
    private val images = FakeCardImages()

    private val runRepository: RunRepository =
        object : RunRepository by InMemoryRunRepository(ResultFixtures.RUN_ID, clock, SeededIdGenerator(1)) {
            override fun observe(id: RunId): Flow<RunRecord?> = runs
        }

    private val maker = RecordCardMaker(runRepository, cards, images, SeededIdGenerator(7), clock)

    private val expectedContent =
        CardContent(stageNumber = 3, elapsedMs = 1_800_000, inRangeRatioPercent = 88, comparisonText = null)

    @Test
    fun `sharing an automatic card preserves an existing photo card`() =
        runTest {
            val photo = (maker.savePhoto(ResultFixtures.RUN_ID, null, fakeImage("photo")) as DomainResult.Success).value
            val auto = (maker.saveAutoForShare(ResultFixtures.RUN_ID, null, fakeImage("auto")) as DomainResult.Success).value

            assertEquals(CardKind.AUTO, auto.kind)
            assertEquals(expectedContent, auto.content)
            assertEquals(setOf(photo, auto), cards.cards.value.toSet())
            assertEquals("photo", images.files.getValue(photo.imagePath).decodeToString())
        }

    // MR !637 리뷰: 비교 문구를 넣어 공유한 자동 카드를 결과 화면을 떠날 때의 자동 저장이 문구 없는 카드로 덮어쓰면 안 된다.
    @Test
    fun `비교 문구를 넣어 공유한 자동 카드는 떠날 때 자동 저장이 덮어쓰지 않는다`() =
        runTest {
            val phrase = "에펠탑 높이의 12배를 달렸어요"
            val saved = maker.saveAutoForShare(ResultFixtures.RUN_ID, phrase, fakeImage("shared"))
            val shared = (saved as DomainResult.Success).value

            val again = maker.saveAutoIfNoPhoto(ResultFixtures.RUN_ID, fakeImage("leave"))

            assertEquals(DomainResult.Success(null), again)
            assertEquals(listOf(shared), cards.cards.value)
            assertEquals(phrase, shared.content.comparisonText)
            assertEquals("shared", images.files.getValue(shared.imagePath).decodeToString())
        }

    @Test
    fun `카드 내용은 기록 값으로 만들고 선택한 비교 문구만 넣는다`() =
        runTest {
            assertEquals(expectedContent, maker.content(ResultFixtures.RUN_ID, null))
            assertEquals(
                expectedContent.copy(comparisonText = "에펠탑 높이의 12배를 달렸어요"),
                maker.content(ResultFixtures.RUN_ID, "에펠탑 높이의 12배를 달렸어요"),
            )
        }

    @Test
    fun `사진 카드는 내부 저장소 cards 경로에 이미지를 쓰고 PHOTO로 저장한다`() =
        runTest {
            val saved = maker.savePhoto(ResultFixtures.RUN_ID, "에펠탑 높이의 12배를 달렸어요", fakeImage("photo"))

            val card = (saved as DomainResult.Success).value
            assertEquals(CardKind.PHOTO, card.kind)
            assertEquals("cards/${card.id}.png", card.imagePath)
            assertEquals("photo", images.files.getValue(card.imagePath).decodeToString())
            assertEquals(expectedContent.copy(comparisonText = "에펠탑 높이의 12배를 달렸어요"), card.content)
            assertEquals(ResultFixtures.RUN_ID, card.runId)
            assertEquals(now, card.createdAt)
            assertNull(card.sharedAt)
            assertEquals(listOf(card), cards.cards.value)
        }

    @Test
    fun `사진 카드를 다시 만들면 이전 카드를 바꾸고 이전 이미지를 지운다`() =
        runTest {
            val first = (maker.savePhoto(ResultFixtures.RUN_ID, null, fakeImage("a")) as DomainResult.Success).value
            val second = (maker.savePhoto(ResultFixtures.RUN_ID, null, fakeImage("b")) as DomainResult.Success).value

            assertEquals(listOf(second), cards.cards.value)
            assertEquals(listOf(first.imagePath), images.deleted)
            assertEquals(setOf(second.imagePath), images.files.keys)
        }

    @Test
    fun `사진만 담은 이미지를 함께 넘기면 카드 id로 정한 cards 경로에 webp로 쓴다`() =
        runTest {
            val card = (maker.savePhoto(ResultFixtures.RUN_ID, null, fakeImage("card"), fakePhoto("photo")) as DomainResult.Success).value

            assertEquals("cards/${card.id}-photo.webp", CardPhotoFiles.pathFor(card.id))
            assertEquals("photo", images.files.getValue("cards/${card.id}-photo.webp").decodeToString())
            assertEquals("card", images.files.getValue(card.imagePath).decodeToString())
        }

    @Test
    fun `사진만 담은 이미지를 쓰지 못해도 카드는 저장한다`() =
        runTest {
            images.photoFailure = DomainError.Unavailable()

            val card = (maker.savePhoto(ResultFixtures.RUN_ID, null, fakeImage(), fakePhoto()) as DomainResult.Success).value

            assertEquals(
                CardKind.PHOTO,
                cards.cards.value
                    .single()
                    .kind,
            )
            assertTrue(CardPhotoFiles.pathFor(card.id) !in images.files)
        }

    @Test
    fun `사진 카드를 바꾸면 이전 카드의 사진만 담은 이미지도 지우고 기록 삭제용 경로에도 넣는다`() =
        runTest {
            val first = (maker.savePhoto(ResultFixtures.RUN_ID, null, fakeImage("a"), fakePhoto("a")) as DomainResult.Success).value
            val second = (maker.savePhoto(ResultFixtures.RUN_ID, null, fakeImage("b"), fakePhoto("b")) as DomainResult.Success).value

            assertTrue(CardPhotoFiles.pathFor(first.id) in images.deleted)
            assertEquals(listOf(second.imagePath, CardPhotoFiles.pathFor(second.id)), maker.imagePaths(ResultFixtures.RUN_ID))
        }

    @Test
    fun `저장이 실패하면 새로 쓴 이미지를 지운다`() =
        runTest {
            cards.saveFailure = DomainError.Unavailable()

            val result = maker.savePhoto(ResultFixtures.RUN_ID, null, fakeImage())

            assertTrue(result is DomainResult.Failure)
            assertTrue(images.files.isEmpty())
            assertEquals(1, images.deleted.size)
        }

    @Test
    fun `사진 카드가 없으면 자동 카드를 만들고 같은 내용이면 다시 만들지 않는다`() =
        runTest {
            val first = (maker.saveAutoIfNoPhoto(ResultFixtures.RUN_ID, fakeImage()) as DomainResult.Success).value
            assertEquals(CardKind.AUTO, first?.kind)
            assertEquals(expectedContent, first?.content)

            val again = maker.saveAutoIfNoPhoto(ResultFixtures.RUN_ID, fakeImage())

            assertEquals(DomainResult.Success(null), again)
            assertEquals(listOf(first), cards.cards.value)
        }

    @Test
    fun `자동 카드 이미지 파일이 없어졌으면 같은 내용이어도 새 이미지로 바꾼다`() =
        runTest {
            val first = (maker.saveAutoIfNoPhoto(ResultFixtures.RUN_ID, fakeImage("a")) as DomainResult.Success).value!!
            images.files.remove(first.imagePath)

            val again = (maker.saveAutoIfNoPhoto(ResultFixtures.RUN_ID, fakeImage("b")) as DomainResult.Success).value

            assertEquals(expectedContent, again?.content)
            assertEquals(listOf(again), cards.cards.value)
            assertEquals("b", images.files.getValue(again!!.imagePath).decodeToString())
        }

    @Test
    fun `report가 늦게 와서 내용이 바뀌면 자동 카드를 바꾼다`() =
        runTest {
            runs.value = record(report = null)
            val pending = (maker.saveAutoIfNoPhoto(ResultFixtures.RUN_ID, fakeImage()) as DomainResult.Success).value
            assertNull(pending?.content?.inRangeRatioPercent)

            runs.value = record(report = report(ratio = 0.889))
            val updated = (maker.saveAutoIfNoPhoto(ResultFixtures.RUN_ID, fakeImage()) as DomainResult.Success).value

            assertEquals(88, updated?.content?.inRangeRatioPercent)
            assertEquals(listOf(updated), cards.cards.value)
            assertEquals(listOf(pending!!.imagePath), images.deleted)
        }

    @Test
    fun `사진 카드가 있으면 자동 카드를 만들지 않는다`() =
        runTest {
            maker.savePhoto(ResultFixtures.RUN_ID, null, fakeImage())

            assertEquals(DomainResult.Success(null), maker.saveAutoIfNoPhoto(ResultFixtures.RUN_ID, fakeImage()))
            assertEquals(listOf(CardKind.PHOTO), cards.cards.value.map { it.kind })
        }

    @Test
    fun `기록이 지워졌으면 자동 카드를 만들지 않는다`() =
        runTest {
            runs.value = null

            assertEquals(DomainResult.Success(null), maker.saveAutoIfNoPhoto(ResultFixtures.RUN_ID, fakeImage()))
            assertTrue(images.files.isEmpty())
        }

    @Test
    fun `공유 시트를 열면 공유 시각을 남긴다`() =
        runTest {
            val card = (maker.savePhoto(ResultFixtures.RUN_ID, null, fakeImage()) as DomainResult.Success).value

            maker.markShared(card.id)

            assertEquals(
                now,
                cards.cards.value
                    .single()
                    .sharedAt,
            )
        }
}
