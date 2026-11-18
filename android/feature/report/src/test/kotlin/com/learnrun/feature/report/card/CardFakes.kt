package com.learnrun.feature.report.card

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.domain.report.card.CardPhotoFiles
import com.learnrun.core.domain.report.card.RecordCard
import com.learnrun.core.domain.report.card.RecordCardRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.io.ByteArrayOutputStream
import java.time.Instant

/** Room `record_cards`처럼 기록당 종류별 1개를 두는 fake. 바뀐 이전 카드를 돌려준다. */
class FakeRecordCards : RecordCardRepository {
    val cards = MutableStateFlow<List<RecordCard>>(emptyList())
    var saveFailure: DomainError? = null

    override fun observe(runId: RunId): Flow<List<RecordCard>> =
        cards.map { rows -> rows.filter { it.runId == runId }.sortedBy { if (it.kind == CardKind.PHOTO) 0 else 1 } }

    override suspend fun get(
        runId: RunId,
        kind: CardKind,
    ): DomainResult<RecordCard?> = DomainResult.Success(cards.value.firstOrNull { it.runId == runId && it.kind == kind })

    override suspend fun save(card: RecordCard): DomainResult<RecordCard?> {
        saveFailure?.let { return DomainResult.Failure(it) }
        val invalid = card.validate()
        if (invalid is DomainResult.Failure) return invalid
        val replaced = cards.value.firstOrNull { it.runId == card.runId && it.kind == card.kind && it.id != card.id }
        cards.value = cards.value.filterNot { it.runId == card.runId && it.kind == card.kind } + card
        return DomainResult.Success(replaced)
    }

    override suspend fun markShared(
        id: Id,
        sharedAt: Instant,
    ): DomainResult<Unit> {
        if (cards.value.none { it.id == id }) return validationFailure(ValidationCodes.REQUIRED, "id")
        cards.value = cards.value.map { if (it.id == id) it.copy(sharedAt = sharedAt) else it }
        return DomainResult.Success(Unit)
    }
}

/** 파일 대신 메모리에 PNG 바이트를 둔다. 경로는 실제 저장소와 같은 `cards/{id}.png`다. */
class FakeCardImages : CardImageStore {
    val files = mutableMapOf<String, ByteArray>()
    val deleted = mutableListOf<String>()
    var writeFailure: DomainError? = null

    override suspend fun write(
        cardId: Id,
        image: CardImage,
    ): DomainResult<String> {
        writeFailure?.let { return DomainResult.Failure(it) }
        val path = CardImageStore.pathFor(cardId)
        files[path] = ByteArrayOutputStream().also(image::writePng).toByteArray()
        return DomainResult.Success(path)
    }

    var photoFailure: DomainError? = null

    override suspend fun writePhoto(
        cardId: Id,
        photo: CardPhoto,
    ): DomainResult<String> {
        photoFailure?.let { return DomainResult.Failure(it) }
        val path = CardPhotoFiles.pathFor(cardId)
        files[path] = ByteArrayOutputStream().also(photo::writeWebp).toByteArray()
        return DomainResult.Success(path)
    }

    override suspend fun exists(path: String): Boolean = path in files

    override suspend fun delete(path: String) {
        files.remove(path)
        deleted += path
    }
}

/** 내용이 [bytes]인 가짜 사진만 담은 이미지. */
fun fakePhoto(bytes: String = "webp"): CardPhoto = CardPhoto { it.write(bytes.toByteArray()) }

/** 내용이 [bytes]인 가짜 PNG. */
fun fakeImage(bytes: String = "png"): CardImage = CardImage { it.write(bytes.toByteArray()) }
