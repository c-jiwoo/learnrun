package com.learnrun.core.data.auth

import com.learnrun.core.domain.model.Id

/**
 * 계정 삭제가 서버에서 확정되고 그 계정의 DB·outbox·예약 작업을 지운 뒤 불린다.
 * 다른 spec이 계정 DB 밖 기기 저장값(013 Health Connect 동기화 토큰, 워치 삭제 요청)을 정리할 때 끼워 넣는다.
 * [userId]는 지운 계정이고, 토큰도 DB도 없어 알 수 없으면 null이다. 훅이 실패해도 삭제 확정은 되돌리지 않는다.
 */
fun interface AccountDeletionHook {
    suspend fun onAccountDeleted(userId: Id?)
}
