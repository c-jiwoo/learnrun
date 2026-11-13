package com.learnrun.feature.report.card

import android.content.Context
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.report.card.CardImageSweeper
import com.learnrun.core.domain.report.card.CardPhotoFiles
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 보관용 카드 이미지를 앱 내부 저장소 `files/cards/{id}.png`에 둔다(data-model 3절). 011 앨범이 계속 열어야 하므로
 * OS가 지울 수 있는 `cacheDir`가 아니라 `filesDir`에 둔다. 다른 앱에 넘길 때는 [ShareLauncher]가 `cacheDir`로 복사한다.
 * 사진 카드의 사진만 담은 이미지는 `files/cards/{id}-photo.webp`에 둔다(011 DEC-011-16).
 * 앱 시작 정리([CardImageSweeper])도 맡아 `record_cards`에 없는 보관 이미지와 공유용 복사본을 지운다.
 */
@Singleton
class FileCardImageStore
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : CardImageStore,
        CardImageSweeper {
        override suspend fun write(
            cardId: Id,
            image: CardImage,
        ): DomainResult<String> =
            withContext(Dispatchers.IO) {
                val path = CardImageStore.pathFor(cardId)
                val file = File(context.filesDir, path)
                try {
                    file.parentFile?.mkdirs()
                    file.outputStream().use(image::writePng)
                    DomainResult.Success(path)
                } catch (e: IOException) {
                    file.delete()
                    DomainResult.Failure(DomainError.Unavailable())
                } catch (e: IllegalStateException) {
                    file.delete()
                    DomainResult.Failure(DomainError.Unavailable())
                }
            }

        override suspend fun writePhoto(
            cardId: Id,
            photo: CardPhoto,
        ): DomainResult<String> =
            withContext(Dispatchers.IO) {
                val path = CardPhotoFiles.pathFor(cardId)
                val file = File(context.filesDir, path)
                try {
                    file.parentFile?.mkdirs()
                    file.outputStream().use(photo::writeWebp)
                    DomainResult.Success(path)
                } catch (e: CancellationException) {
                    file.delete()
                    throw e
                } catch (e: IOException) {
                    file.delete()
                    DomainResult.Failure(DomainError.Unavailable())
                } catch (e: RuntimeException) {
                    // 사진만 담은 이미지는 앨범 칸용 부가 파일이라, 어떤 실패도 카드 저장을 막지 않게 받는다.
                    file.delete()
                    DomainResult.Failure(DomainError.Unavailable())
                } catch (e: OutOfMemoryError) {
                    file.delete()
                    DomainResult.Failure(DomainError.Unavailable())
                }
            }

        override suspend fun exists(path: String): Boolean = withContext(Dispatchers.IO) { File(context.filesDir, path).isFile }

        override suspend fun delete(path: String) {
            withContext(Dispatchers.IO) { File(context.filesDir, path).delete() }
        }

        override suspend fun deleteUnreferenced(keep: Set<String>) {
            withContext(Dispatchers.IO) {
                // 이미지를 쓰고 행을 넣기 전일 수 있는 최근 파일은 남긴다. 다음 정리 때 다시 본다.
                val writtenBefore = System.currentTimeMillis() - RECENT_MS
                File(context.filesDir, CardImageStore.DIRECTORY)
                    .listFiles { file -> file.isFile && (file.name.endsWith(PNG) || file.name.endsWith(WEBP)) }
                    ?.filter { file ->
                        val path = "${CardImageStore.DIRECTORY}/${file.name}"
                        // 사진만 담은 이미지는 같은 id의 합성 이미지가 남으면 같이 남긴다.
                        val owner = CardPhotoFiles.cardImagePathOf(path) ?: path
                        owner !in keep && file.lastModified() < writtenBefore
                    }?.forEach { it.delete() }
            }
        }

        override suspend fun clearShareCopies() {
            withContext(Dispatchers.IO) { ShareLauncher.clearShareCopies(context) }
        }

        private companion object {
            const val PNG = ".png"
            const val WEBP = ".webp"
            const val RECENT_MS = 10 * 60 * 1000L
        }
    }
