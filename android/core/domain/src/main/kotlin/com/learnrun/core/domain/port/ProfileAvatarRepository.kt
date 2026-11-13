package com.learnrun.core.domain.port

import com.learnrun.core.domain.common.DomainResult

/**
 * 본인 프로필 사진(019 FR-019·FR-021). 사진 주소는 계정 users 행의 `avatarUrl`이고, 이 저장소는 사진을 올리고 지우고 받는다.
 * 사진은 본인 화면에만 보인다(친구 기능 제거, 팀 결정 2026-11-13).
 */
interface ProfileAvatarRepository {
    /** [url]의 JPEG 바이트. 기기 캐시에 있으면 그대로, 없으면 서버에서 받는다. 받지 못하면 null이다. */
    suspend fun image(url: String): ByteArray?

    /**
     * 정사각형 JPEG(최대 512KB)를 올리고 계정 users 행의 사진 주소를 바꾼다. 실패하면 이전 사진을 그대로 둔다.
     * 너무 크면 Validation([TOO_LARGE]), JPEG가 아니면 Validation([WRONG_TYPE]), 연결이 없으면 Offline이다.
     */
    suspend fun upload(jpeg: ByteArray): DomainResult<Unit>

    suspend fun delete(): DomainResult<Unit>

    /** 다른 기기에서 바꾼 사진을 알도록 서버 프로필의 사진 주소만 다시 받는다. */
    suspend fun refresh(): DomainResult<Unit>

    companion object {
        const val TOO_LARGE = "AVATAR_TOO_LARGE"
        const val WRONG_TYPE = "AVATAR_TYPE"
    }
}
