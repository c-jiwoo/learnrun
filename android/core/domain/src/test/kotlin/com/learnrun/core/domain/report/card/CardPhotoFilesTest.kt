package com.learnrun.core.domain.report.card

import com.learnrun.core.domain.model.Id
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.util.UUID

// T257: 사진만 담은 이미지는 카드 id로 경로를 정하고, 앱 시작 정리는 같은 id의 합성 이미지로 남길지 정한다.
class CardPhotoFilesTest {
    private val id = Id(UUID.fromString("00000000-0000-0000-0000-000000000007"))

    @Test
    fun `사진만 담은 이미지는 cards 아래 카드 id 이름의 webp다`() {
        assertEquals("cards/$id-photo.webp", CardPhotoFiles.pathFor(id))
    }

    @Test
    fun `사진 파일 경로에서 같은 카드의 합성 이미지 경로를 찾는다`() {
        assertEquals("cards/$id.png", CardPhotoFiles.cardImagePathOf(CardPhotoFiles.pathFor(id)))
    }

    @Test
    fun `규칙에 맞지 않는 경로는 null이다`() {
        assertNull(CardPhotoFiles.cardImagePathOf("cards/$id.png"))
        assertNull(CardPhotoFiles.cardImagePathOf("other/$id-photo.webp"))
    }
}
