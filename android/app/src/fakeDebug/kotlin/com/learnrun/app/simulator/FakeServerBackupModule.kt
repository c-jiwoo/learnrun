package com.learnrun.app.simulator

import android.content.Context
import com.learnrun.app.simulator.storage.OperationalBackup
import com.learnrun.core.data.network.FakeFoundationApi
import com.learnrun.core.data.network.FakeServerStore
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.onboarding.remote.FakeOnboardingApi
import com.learnrun.core.data.onboarding.remote.OnboardingApi
import com.learnrun.core.data.stage.remote.FakeStageApi
import com.learnrun.core.data.stage.remote.StageApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import java.io.File

/**
 * fake flavor: 가짜 서버 상태 파일(S15P31E104-342)을 반영 모드 백업에 함께 넣는다(T110, research §13).
 * 넣지 않으면 계정 DB만 되돌린 뒤 동기화가 가짜 서버에 남은 반영 기록을 다시 내려받는다.
 * 되돌린 파일은 가짜 서버가 메모리 상태로 다시 읽어야 하므로 [OperationalBackup.Extra.reload]에서 세 서버를 다시 읽힌다.
 */
@Module
@InstallIn(SingletonComponent::class)
object FakeServerBackupModule {
    @Provides
    @IntoSet
    fun fakeServerExtra(
        @ApplicationContext context: Context,
        foundation: FoundationApi,
        onboarding: OnboardingApi,
        stage: StageApi,
    ): OperationalBackup.Extra =
        object : OperationalBackup.Extra {
            private val directory = File(context.filesDir, FakeServerStore.DIRECTORY)

            override val name = FakeServerStore.DIRECTORY

            override fun files() = FakeServerStore.NAMES.map { File(directory, "$it.json") }

            override suspend fun reload() {
                (foundation as? FakeFoundationApi)?.reload()
                (onboarding as? FakeOnboardingApi)?.reload()
                (stage as? FakeStageApi)?.reload()
            }
        }
}
