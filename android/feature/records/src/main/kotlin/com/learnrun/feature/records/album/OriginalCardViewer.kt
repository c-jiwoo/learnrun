package com.learnrun.feature.records.album

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.domain.report.card.RecordCard
import com.learnrun.feature.records.R
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import com.learnrun.core.designsystem.R as DesignR

private data class OriginalImage(
    val bitmap: Bitmap? = null,
    val loading: Boolean = true,
)

private const val CARD_RATIO = 4f / 5f

/**
 * 카드 크게 보기(DEC-011-16). 어두운 전체 화면에 009가 저장한 카드 PNG를 크게 띄운다.
 * 위에는 닫기·카드 종류·[subtitle], 사진첩 저장 키(Android 10 이상), 아래에는 [onDetail]이 있으면 이 러닝 기록 상세 키를 둔다.
 * 카드 내용과 공유 상태는 바꾸지 않는다.
 * [readDispatcher]는 PNG를 읽는 스레드다. Robolectric 테스트에서 IO 스레드로 읽고 돌아오는 재개가 가끔 멈춰
 * 테스트가 깨져서(2026-11-13 Jenkins #977·#980·#991) 테스트는 바로 읽는 디스패처를 넘긴다.
 */
@Composable
fun OriginalCardViewer(
    card: RecordCard,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    onDetail: (() -> Unit)? = null,
    readDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val image by produceState(OriginalImage(), card.id, card.imagePath) {
        value = OriginalImage()
        val bitmap = withContext(readDispatcher) { readOriginalCard(context.filesDir, card) }
        value = OriginalImage(bitmap, false)
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(colors.inverseSurface)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(spacing.lg)
                .testTag("album_viewer"),
            verticalArrangement = Arrangement.spacedBy(spacing.lg),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
                LearnRunRoundIconButton(DesignR.drawable.ic_lucide_x, stringResource(R.string.album_close), onDismiss)
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(if (card.kind == CardKind.PHOTO) R.string.album_photo else R.string.album_auto),
                        style = LearnRunTheme.typography.title,
                        color = colors.onAccent,
                    )
                    subtitle?.let { Text(it, style = LearnRunTheme.typography.caption, color = colors.onAccent) }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && image.bitmap != null) {
                    LearnRunRoundIconButton(
                        DesignR.drawable.ic_lucide_download,
                        stringResource(R.string.album_save_to_gallery),
                        {
                            scope.launch {
                                val saved = withContext(Dispatchers.IO) { saveToGallery(context, card) }
                                Toast
                                    .makeText(
                                        context,
                                        if (saved) R.string.album_saved_to_gallery else R.string.album_save_failed,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                            }
                        },
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                when {
                    image.loading -> {
                        Text(stringResource(R.string.album_loading), style = LearnRunTheme.typography.body, color = colors.onAccent)
                    }

                    image.bitmap == null -> {
                        Text(stringResource(R.string.album_image_missing), style = LearnRunTheme.typography.body, color = colors.onAccent)
                    }

                    else -> {
                        Image(
                            image.bitmap!!.asImageBitmap(),
                            contentDescription = stringResource(R.string.album_original_image),
                            modifier = Modifier.fillMaxWidth().aspectRatio(CARD_RATIO).clip(LearnRunTheme.shapes.choice),
                            contentScale = ContentScale.Fit,
                        )
                    }
                }
            }
            onDetail?.let {
                LearnRunKeycapButton(
                    text = stringResource(R.string.album_viewer_detail),
                    onClick = it,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * 앱이 만든 카드 PNG를 사진첩(Pictures/LearnRun)에 복사한다. Android 10 이상(MediaStore, 권한 없음)에서만 부른다.
 * 카드 PNG는 Bitmap으로 다시 그린 파일이라 원본 사진의 EXIF·위치가 없다.
 */
private fun saveToGallery(
    context: Context,
    card: RecordCard,
): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || card.imagePath != "cards/${card.id}.png") return false
    val source = File(context.filesDir, card.imagePath)
    if (!source.isFile) return false
    val resolver = context.contentResolver
    val values =
        ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "learnrun-${card.id}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/LearnRun")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
    return try {
        resolver.openOutputStream(uri)?.use { out -> source.inputStream().use { it.copyTo(out) } } ?: error("no stream")
        resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        true
    } catch (e: IOException) {
        resolver.delete(uri, null, null)
        false
    } catch (e: IllegalStateException) {
        resolver.delete(uri, null, null)
        false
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
