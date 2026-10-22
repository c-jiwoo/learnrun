package com.learnrun.feature.report.card

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.learnrun.feature.report.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** 기록 카드 공유용 FileProvider. 다른 FileProvider와 authority·경로 설정이 섞이지 않게 따로 둔다. */
class RecordCardFileProvider : FileProvider()

/**
 * 기록 카드 공유(T074, research 10절). 보관용 `files/cards/{id}.png`를 `cacheDir/cards/`로 복사해 [RecordCardFileProvider]
 * URI로 `ACTION_SEND` + `Intent.createChooser`를 연다. 보관 디렉터리는 FileProvider로 내보내지 않는다.
 * `sharedAt` 갱신은 공유 시트를 연 뒤 [RecordCardViewModel.onShareOpened]가 한다.
 */
object ShareLauncher {
    const val MIME_TYPE = "image/png"

    // res/xml/report_card_paths.xml의 cache-path와 같은 디렉터리.
    const val SHARE_DIRECTORY = "cards"

    fun authority(context: Context): String = "${context.packageName}.cards"

    /** 공유용 복사본을 만들고 chooser intent를 돌려준다. 보관 파일이 없거나 복사하지 못하면 null이다. */
    suspend fun chooser(
        context: Context,
        imagePath: String,
    ): Intent? {
        val shared = withContext(Dispatchers.IO) { copyForShare(context, imagePath) } ?: return null
        val uri = FileProvider.getUriForFile(context, authority(context), shared)
        val send =
            Intent(Intent.ACTION_SEND).apply {
                type = MIME_TYPE
                putExtra(Intent.EXTRA_STREAM, uri)
                // chooser와 받는 앱이 같은 URI를 읽을 수 있게 ClipData에도 둔다.
                clipData = ClipData.newRawUri(null, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        return Intent.createChooser(send, context.getString(R.string.report_card_share_chooser)).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** 공유 시트를 연다. 열었으면 true다. */
    suspend fun launch(
        context: Context,
        imagePath: String,
    ): Boolean {
        val intent = chooser(context, imagePath) ?: return false
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
    }

    private fun copyForShare(
        context: Context,
        imagePath: String,
    ): File? {
        val source = File(context.filesDir, imagePath)
        if (!source.isFile) return null
        val target = File(File(context.cacheDir, SHARE_DIRECTORY), source.name)
        return try {
            source.copyTo(target, overwrite = true)
        } catch (e: IOException) {
            null
        }
    }
}
