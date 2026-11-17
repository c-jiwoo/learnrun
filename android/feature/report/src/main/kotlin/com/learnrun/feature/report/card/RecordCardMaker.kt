package com.learnrun.feature.report.card

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.report.card.CardContent
import com.learnrun.core.domain.report.card.CardContentBuilder
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.domain.report.card.CardPhotoFiles
import com.learnrun.core.domain.report.card.RecordCard
import com.learnrun.core.domain.report.card.RecordCardRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.OutputStream
import javax.inject.Inject

/** 카드 PNG. 화면이 기록한 미리보기 Bitmap을 감싼다([BitmapCardImage]). 저장 순서는 Android 그래픽을 몰라도 되게 이 모양만 쓴다. */
fun interface CardImage {
    fun writePng(out: OutputStream)
}

/** 사진 카드의 사진만 담은 이미지(011 DEC-011-16). 기록 글자 없이 카드 비율로 다시 그려 WebP로 쓴다([PhotoOnlyImage]). */
fun interface CardPhoto {
    fun writeWebp(out: OutputStream)
}

/**
 * 보관용 카드 이미지 파일(data-model 3절). 앱 내부 저장소 `files/cards/{id}.png`에 쓰고 [RecordCard.imagePath]에 넣을
 * 상대 경로 `cards/{id}.png`를 돌려준다. 공유할 때는 [ShareLauncher]가 `cacheDir`로 복사한 파일을 넘긴다.
 */
interface CardImageStore {
    suspend fun write(
        cardId: Id,
        image: CardImage,
    ): DomainResult<String>

    /** 사진만 담은 이미지를 [CardPhotoFiles.pathFor] 경로(`files/cards/{id}-photo.webp`)에 쓰고 그 상대 경로를 돌려준다. */
    suspend fun writePhoto(
        cardId: Id,
        photo: CardPhoto,
    ): DomainResult<String>

    /** [write]가 돌려준 경로의 파일이 지금 있는지. */
    suspend fun exists(path: String): Boolean

    /** 없는 파일이면 아무것도 하지 않는다. */
    suspend fun delete(path: String)

    companion object {
        const val DIRECTORY = "cards"

        fun pathFor(cardId: Id): String = "$DIRECTORY/$cardId.png"
    }
}

/**
 * 기록 카드 저장(T072·T075, data-model 3절). 이미지를 먼저 쓰고 `record_cards`에 저장한다.
 * 기록당 종류별 1개라 바뀌어 빠진 이전 카드의 이미지는 지우고, 저장이 실패하면 새로 쓴 이미지를 지운다.
 */
class RecordCardMaker
    @Inject
    constructor(
        private val runs: RunRepository,
        private val cards: RecordCardRepository,
        private val images: CardImageStore,
        private val ids: IdGenerator,
        private val clock: Clock,
    ) {
        /** 카드에 얹을 값. 기록이 없으면 null이다. */
        suspend fun content(
            runId: RunId,
            comparisonText: String?,
        ): CardContent? = runs.observe(runId).first()?.let { CardContentBuilder.build(it, comparisonText) }

        /** 자동 카드에 얹을 값을 기록이 바뀔 때마다 낸다. 결과 화면 밖(011 기록 상세)의 미리보기가 쓴다. */
        fun observeContent(runId: RunId): Flow<CardContent?> =
            runs.observe(runId).map { record -> record?.let { CardContentBuilder.build(it, comparisonText = null) } }

        /**
         * "오늘의 한 장" 사진 카드. 같은 기록의 이전 사진 카드는 바꾼다. [photo]가 있으면 사진만 담은 이미지도 함께 쓴다(011 앨범 칸).
         * 그 이미지를 쓰지 못해도 카드는 저장하고, 앨범은 합성 카드를 대신 보여 준다.
         */
        suspend fun savePhoto(
            runId: RunId,
            comparisonText: String?,
            image: CardImage,
            photo: CardPhoto? = null,
        ): DomainResult<RecordCard> {
            val run = runs.observe(runId).first() ?: return missingRun()
            return save(run, CardKind.PHOTO, CardContentBuilder.build(run, comparisonText), image, photo)
        }

        /**
         * 사진 카드가 없으면 자동 카드를 저장한다(FR-032). 자동 카드가 이미 같은 내용이고 이미지 파일도 있으면 다시 만들지 않고,
         * report가 늦게 와서 값이 바뀌었거나 이미지 파일이 없어졌으면 바꾼다. 만들지 않았으면 null이다. 기록이 지워졌으면 만들지 않는다.
         */
        suspend fun saveAutoIfNoPhoto(
            runId: RunId,
            image: CardImage,
        ): DomainResult<RecordCard?> {
            when (val photo = cards.get(runId, CardKind.PHOTO)) {
                is DomainResult.Failure -> return photo
                is DomainResult.Success -> if (photo.value != null) return DomainResult.Success(null)
            }
            val run = runs.observe(runId).first() ?: return DomainResult.Success(null)
            val content = CardContentBuilder.build(run, comparisonText = null)
            when (val auto = cards.get(runId, CardKind.AUTO)) {
                is DomainResult.Failure -> {
                    return auto
                }

                is DomainResult.Success -> {
                    // 이미지 파일이 없어졌으면(OS 정리·오류) 내용이 같아도 새 이미지로 바꾼다.
                    // 비교 문구는 사진 없이 공유할 때만 넣는다([saveAutoForShare]). 문구만 다르면 공유한 카드를 앨범에 그대로 둔다.
                    val existing = auto.value
                    val sameValues = existing?.content?.copy(comparisonText = null) == content
                    if (existing != null && sameValues && images.exists(existing.imagePath)) return DomainResult.Success(null)
                }
            }
            return save(run, CardKind.AUTO, content, image)
        }

        /**
         * 사진 없이 공유할 자동 카드를 저장한다. 같은 기록의 사진 카드는 유지한다.
         * 공유한 카드(비교 문구 포함)가 앨범 카드가 되고, 결과 화면을 떠날 때 [saveAutoIfNoPhoto]가 덮어쓰지 않는다.
         */
        suspend fun saveAutoForShare(
            runId: RunId,
            comparisonText: String?,
            image: CardImage,
        ): DomainResult<RecordCard> {
            val run = runs.observe(runId).first() ?: return missingRun()
            return save(run, CardKind.AUTO, CardContentBuilder.build(run, comparisonText), image)
        }

        /** 그 기록의 카드 이미지 경로. run을 지우기 전에 읽어 두었다가 지운 뒤 [deleteImages]로 지운다(행은 CASCADE로 지워진다). */
        suspend fun imagePaths(runId: RunId): List<String> = cards.observe(runId).first().flatMap { it.files() }

        suspend fun deleteImages(paths: List<String>) {
            paths.forEach { images.delete(it) }
        }

        /** 공유 시트를 연 시각을 남긴다. */
        suspend fun markShared(cardId: Id): DomainResult<Unit> = cards.markShared(cardId, clock.now())

        private suspend fun save(
            run: RunRecord,
            kind: CardKind,
            content: CardContent,
            image: CardImage,
            photo: CardPhoto? = null,
        ): DomainResult<RecordCard> {
            val id = ids.newId()
            val path =
                when (val written = images.write(id, image)) {
                    is DomainResult.Failure -> return written
                    is DomainResult.Success -> written.value
                }
            // 사진만 담은 이미지는 쓰지 못해도 카드는 저장한다. 앨범은 파일이 없으면 섬을 그린다.
            photo?.let { images.writePhoto(id, it) }
            val card =
                RecordCard(
                    id = id,
                    runId = run.id,
                    userId = run.userId,
                    kind = kind,
                    content = content,
                    imagePath = path,
                    createdAt = clock.now(),
                    sharedAt = null,
                )
            return when (val saved = cards.save(card)) {
                is DomainResult.Failure -> {
                    card.files().forEach { images.delete(it) }
                    saved
                }

                is DomainResult.Success -> {
                    saved.value?.let { replaced -> replaced.files().forEach { images.delete(it) } }
                    DomainResult.Success(card)
                }
            }
        }

        // 사진 카드는 합성 이미지와, 있으면 사진만 담은 이미지까지 두 파일이다.
        private suspend fun RecordCard.files(): List<String> =
            listOfNotNull(imagePath, CardPhotoFiles.pathFor(id).takeIf { kind == CardKind.PHOTO && images.exists(it) })

        private fun missingRun(): DomainResult<RecordCard> = validationFailure(ValidationCodes.REQUIRED, "runId")
    }
