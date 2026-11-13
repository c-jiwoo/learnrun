package com.learnrun.core.domain.report.card

import com.learnrun.core.domain.model.Id

/**
 * 사진 카드의 사진만 담은 이미지(011 DEC-011-16). 기록 글자 없이 사진만 카드 비율로 다시 그린 파일이고 011 앨범 칸이 쓴다.
 * `record_cards`에 경로를 따로 적지 않고, 카드 id로 정한 앱 내부 경로 `cards/{id}-photo.webp`에 둔다.
 * 파일이 없으면(이 규칙 전 카드·쓰기 실패) 앨범은 사진 대신 그날 스테이지 섬을 그린다.
 */
object CardPhotoFiles {
    private const val DIRECTORY = "cards"
    private const val SUFFIX = "-photo.webp"

    fun pathFor(cardId: Id): String = "$DIRECTORY/$cardId$SUFFIX"

    /** [path]가 이 규칙의 사진 파일이면 그 카드의 합성 이미지 경로(`cards/{id}.png`). 앱 시작 정리가 남길 파일을 고를 때 쓴다. */
    fun cardImagePathOf(path: String): String? =
        path.takeIf { it.startsWith("$DIRECTORY/") && it.endsWith(SUFFIX) }?.removeSuffix(SUFFIX)?.plus(".png")
}
