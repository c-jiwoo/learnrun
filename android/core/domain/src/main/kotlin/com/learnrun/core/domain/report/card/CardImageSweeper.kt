package com.learnrun.core.domain.report.card

/**
 * 카드 이미지 파일 정리. run이 지워지면 `record_cards` 행은 CASCADE로 지워지지만 이미지 파일은 남으므로,
 * 앱 시작 뒤 계정 DB가 열릴 때 core:data가 부른다. 구현은 feature:report의 파일 저장소다.
 */
interface CardImageSweeper {
    /** 보관 디렉터리 `files/cards/`에서 [keep](`record_cards.image_path` 전체)에 없는 이미지를 지운다. 방금 쓴 파일은 남긴다. */
    suspend fun deleteUnreferenced(keep: Set<String>)

    /** 공유용 복사본 `cacheDir/cards/`를 비운다. */
    suspend fun clearShareCopies()
}
