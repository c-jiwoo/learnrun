package com.learnrun.app.debug

import com.learnrun.core.data.engagement.FakeEngagementApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** fake 빌드의 "다른 기기에서 저장"(T087). 앱이 쓰는 FakeEngagementApi와 같은 인스턴스의 서버 설정을 바꾼다. */
@Module
@InstallIn(SingletonComponent::class)
object FakeOtherDeviceSettingsModule {
    @Provides
    fun otherDeviceSettingsSave(api: FakeEngagementApi): OtherDeviceSettingsSave = OtherDeviceSettingsSave { api.saveFromOtherDevice() }
}
