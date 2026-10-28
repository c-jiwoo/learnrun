package com.learnrun.feature.records.album

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunModalSheet
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.report.card.RecordCard
import com.learnrun.feature.records.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

private data class OriginalImage(
    val bitmap: Bitmap? = null,
    val loading: Boolean = true,
)

/** 009가 저장한 files/cards PNG를 읽기만 한다. 공유 상태와 카드 내용은 바꾸지 않는다. */
@Composable
fun OriginalCardViewer(
    card: RecordCard,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val image by produceState(OriginalImage(), card.id, card.imagePath) {
        value = OriginalImage()
        val bitmap = withContext(Dispatchers.IO) { readOriginalCard(context.filesDir, card) }
        value = OriginalImage(bitmap, false)
    }
    LearnRunModalSheet(onDismissRequest = onDismiss) {
        when {
            image.loading -> {
                Text(stringResource(R.string.album_loading), style = LearnRunTheme.typography.body)
            }

            image.bitmap == null -> {
                Text(stringResource(R.string.album_image_missing), style = LearnRunTheme.typography.body)
            }

            else -> {
                Image(
                    image.bitmap!!.asImageBitmap(),
                    contentDescription = stringResource(R.string.album_original_image),
                    modifier = Modifier.fillMaxWidth().heightIn(max = LearnRunTheme.sizes.chartHeight * 2),
                    contentScale = ContentScale.Fit,
                )
            }
        }
        LearnRunTextButton(stringResource(R.string.album_close), onDismiss)
    }
}

internal fun readOriginalCard(
    filesDir: File,
    card: RecordCard,
): Bitmap? {
    // 실제 작성자가 쓰는 카드별 경로만 연다. 다른 내부 파일을 이미지로 열지 않는다.
    if (card.imagePath != "cards/${card.id}.png") return null
    return try {
        val file = File(filesDir, card.imagePath)
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply { inSampleSize = 1 }
        while (bounds.outWidth / options.inSampleSize > MAX_IMAGE_EDGE || bounds.outHeight / options.inSampleSize > MAX_IMAGE_EDGE) {
            options.inSampleSize *= 2
        }
        BitmapFactory.decodeFile(file.path, options)
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }
}

private const val MAX_IMAGE_EDGE = 2048
