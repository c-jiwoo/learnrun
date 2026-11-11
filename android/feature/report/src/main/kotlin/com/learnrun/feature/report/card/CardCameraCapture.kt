package com.learnrun.feature.report.card

import android.content.Context
import android.net.Uri
import androidx.annotation.VisibleForTesting
import androidx.core.content.FileProvider
import java.io.File

/**
 * 오늘의 한 장 촬영 파일(009 FR-029, T141). 시스템 카메라(`TakePicture`)가 쓸 파일을 `cacheDir/card-photos/`에 만들고
 * [RecordCardFileProvider] URI로 넘긴다. 찍은 사진은 카드에만 쓰고 기기 갤러리에 저장하지 않는다.
 * 공유용 복사본 폴더(`cacheDir/cards/`)는 공유할 때마다 비우므로 따로 둔다.
 */
object CardCameraCapture {
    @VisibleForTesting
    internal const val DIRECTORY = "card-photos"

    /** 새 촬영 파일 URI. [keep]과 같은 파일(지금 카드에 쓰는 사진)만 남기고 이전 촬영 파일을 지운다. */
    fun newPhotoUri(
        context: Context,
        keep: String?,
    ): Uri = FileProvider.getUriForFile(context, ShareLauncher.authority(context), newPhotoFile(context.cacheDir, keep))

    @VisibleForTesting
    internal fun newPhotoFile(
        cacheDir: File,
        keep: String?,
    ): File {
        val directory = File(cacheDir, DIRECTORY).apply { mkdirs() }
        val keepName = keep?.let { Uri.parse(it).lastPathSegment }
        directory.listFiles()?.filter { it.name != keepName }?.forEach { it.delete() }
        return File(directory, "photo-${System.currentTimeMillis()}.jpg")
    }
}
