package com.learnrun.core.data.friends

import com.learnrun.core.domain.friends.FriendNotificationChannelState
import javax.inject.Inject

/** `NotificationManagerCompat`로 앱 알림과 `friends` 채널이 켜져 있는지 읽는다(T057). 읽을 때마다 OS 값을 다시 본다. */
class AndroidFriendNotificationChannelState
    @Inject
    constructor(
        private val publisher: FriendNotificationPublisher,
    ) : FriendNotificationChannelState {
        override fun enabled(): Boolean = publisher.enabled
    }
