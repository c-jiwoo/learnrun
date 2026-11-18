package com.learnrun.core.data.sync

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.entity.UserProfileEntity

/**
 * 서버 프로필로 Room 프로필을 덮어쓸 때, 012가 아직 보내지 않은 알림 시간·요일은 로컬 값을 둔다(S15P31E104-418).
 * 두 값은 001 프로필 열이지만 012 알림 설정 API로 보낸다. 보낼 값이 남았는데 서버 값(빈 값)으로 덮으면
 * 012가 켜짐·시간 없음으로 보내 서버가 422로 거절하고, 켠 알림이 꺼진다. 012가 서버 설정을 받을 때도 같은 규칙을 쓴다.
 */
internal suspend fun UserProfileEntity.keepingUnsentNotification(
    db: LearnRunDatabase,
    local: UserProfileEntity?,
): UserProfileEntity {
    if (local == null || db.notificationSettingsDao().get(userId)?.pendingMutationId == null) return this
    return copy(notificationTime = local.notificationTime, notificationDays = local.notificationDays)
}
