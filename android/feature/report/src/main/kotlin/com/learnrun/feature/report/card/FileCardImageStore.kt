package com.learnrun.feature.report.card

import android.content.Context
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 보관용 카드 이미지를 앱 내부 저장소 `files/cards/{id}.png`에 둔다(data-model 3절). 011 앨범이 계속 열어야 하므로
 * OS가 지울 수 있는 `cacheDir`가 아니라 `filesDir`에 둔다. 다른 앱에 넘길 때는 [ShareLauncher]가 `cacheDir`로 복사한다.
 */
@Singleton
class FileCardImageStore
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : CardImageStore {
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

        override suspend fun delete(path: String) {
            withContext(Dispatchers.IO) { File(context.filesDir, path).delete() }
        }
    }
