package com.learnrun.app.debug

import dagger.BindsOptionalOf
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * 012 quickstart 38 "다른 기기에서 저장"(T087). 서버 설정의 알림 기기를 다른 기기로 바꾼다.
 * fake 빌드만 FakeEngagementApi로 제공하고, server 빌드는 실제 두 기기로 확인하므로 비어 있다.
 */
fun interface OtherDeviceSettingsSave {
    operator fun invoke()
}

@Module
@InstallIn(SingletonComponent::class)
interface ReminderDebugModule {
    @BindsOptionalOf
    fun otherDeviceSettingsSave(): OtherDeviceSettingsSave
}
