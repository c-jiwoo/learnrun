package com.learnrun.core.data.push

import android.app.NotificationChannel
import android.app.NotificationManager

/**
 * 상단 팝업(heads-up)으로 뜨는 IMPORTANCE_HIGH 채널을 만들고 예전 채널을 지운다(S15P31E104-630).
 * 이미 만든 채널의 중요도는 앱이 올릴 수 없어 새 id로 다시 만든다. 사용자가 예전 채널을 꺼 뒀으면 새 채널도 꺼진 채로 만들어
 * 그 선택을 이어 간다. 이미 있는 채널에 다시 부르면 이름만 바뀌고 중요도·사용자 설정은 그대로다.
 */
internal fun NotificationManager.ensureHighImportanceChannel(
    id: String,
    name: CharSequence,
    legacyId: String,
) {
    val legacy = getNotificationChannel(legacyId)
    val importance =
        if (legacy?.importance == NotificationManager.IMPORTANCE_NONE) {
            NotificationManager.IMPORTANCE_NONE
        } else {
            NotificationManager.IMPORTANCE_HIGH
        }
    createNotificationChannel(NotificationChannel(id, name, importance))
    if (legacy != null) deleteNotificationChannel(legacyId)
}
