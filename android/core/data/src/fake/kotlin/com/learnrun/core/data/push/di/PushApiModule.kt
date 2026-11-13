package com.learnrun.core.data.push.di

import com.learnrun.core.data.push.PushApi
import com.learnrun.core.data.push.PushDevicePutDto
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import retrofit2.Response
import java.util.UUID
import javax.inject.Singleton

/** fake flavor: 서버가 없으므로 등록·삭제를 성공으로 돌려주기만 한다. */
@Module
@InstallIn(SingletonComponent::class)
object PushApiModule {
    @Provides
    @Singleton
    fun pushApi(): PushApi =
        object : PushApi {
            override suspend fun putPushDevice(
                deviceId: UUID,
                body: PushDevicePutDto,
            ): Response<Unit> = Response.success(Unit)

            override suspend fun deletePushDevice(deviceId: UUID): Response<Unit> = Response.success(204, Unit)
        }
}
