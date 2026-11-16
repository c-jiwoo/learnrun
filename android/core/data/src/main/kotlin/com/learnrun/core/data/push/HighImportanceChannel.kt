package com.learnrun.core.data.push

import android.app.NotificationChannel
import android.app.NotificationManager

/**
 * 상단 팝업(heads-up)으로 뜨는 IMPORTANCE_HIGH 채널을 만들고 예전 채널을 지운다(S15P31E104-630).
 * 이미 만든 채널의 중요도는 앱이 올릴 수 없어 새 id로 다시 만든다. 예전 채널은 IMPORTANCE_DEFAULT로 만들었으므로 그보다 낮으면
 * (끔·조용히 등) 사용자가 직접 낮춘 것이라 새 채널도 그 중요도로 만들어 선택을 이어 간다. 기본값 그대로였던 채널만 HIGH로 올린다.
 * 이미 있는 채널에 다시 부르면 이름만 바뀌고 중요도·사용자 설정은 그대로다.
 */
internal fun NotificationManager.ensureHighImportanceChannel(
    id: String,
    name: CharSequence,
    legacyId: String,
) {
    val legacy = getNotificationChannel(legacyId)
    val legacyImportance = legacy?.importance
    val importance =
        if (legacyImportance != null &&
            legacyImportance in NotificationManager.IMPORTANCE_NONE until NotificationManager.IMPORTANCE_DEFAULT
        ) {
            legacyImportance
        } else {
            NotificationManager.IMPORTANCE_HIGH
        }
    createNotificationChannel(NotificationChannel(id, name, importance))
    if (legacy != null) deleteNotificationChannel(legacyId)
}
