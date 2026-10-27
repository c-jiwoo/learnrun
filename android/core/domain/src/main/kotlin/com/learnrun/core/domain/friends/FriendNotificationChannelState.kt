package com.learnrun.core.domain.friends

/**
 * OS 설정에서 `friends` 알림 채널(또는 앱 알림 전체)이 켜져 있는지(spec FR-022). 사용자가 설정을 바꾸고 돌아올 수 있어 화면이 앱 복귀 때 다시
 * 읽는다. 001 `PermissionState.notification`과 별개로, 권한은 있어도 채널만 끈 경우를 잡는다.
 */
fun interface FriendNotificationChannelState {
    fun enabled(): Boolean
}
