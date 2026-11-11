package com.learnrun.feature.records.distance

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import com.learnrun.core.domain.port.AuthRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 누적 거리 장면을 마지막으로 보여 줬을 때의 누적 거리(m). 기록 탭에 다시 들어왔을 때 늘어난 만큼 마스코트를 달리게 하는 데만 쓴다.
 * 이 기기에만 두고 서버로 보내지 않는다.
 */
interface LastShownDistanceStore {
    suspend fun read(): Double?

    suspend fun write(meters: Double)
}

/** 계정마다 따로 SharedPreferences에 둔다. 로그인 전이면 읽지도 쓰지도 않는다. */
@Singleton
class PrefsLastShownDistanceStore
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val auth: AuthRepository,
    ) : LastShownDistanceStore {
        private val prefs by lazy { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

        override suspend fun read(): Double? {
            val key = key() ?: return null
            return withContext(Dispatchers.IO) { if (prefs.contains(key)) Double.fromBits(prefs.getLong(key, 0)) else null }
        }

        override suspend fun write(meters: Double) {
            val key = key() ?: return
            withContext(Dispatchers.IO) { prefs.edit().putLong(key, meters.toRawBits()).apply() }
        }

        // 세션이 아직 안 올라왔으면 기다리지 않고 건너뛴다. 이번 진입은 달려오기 없이 보여 준다.
        private suspend fun key(): String? =
            withTimeoutOrNull(SESSION_WAIT_MILLIS) { auth.observeSession().first() }?.userId?.let { "$KEY_PREFIX$it" }

        private companion object {
            const val PREFS_NAME = "records_distance_last_shown"
            const val KEY_PREFIX = "meters_"
            const val SESSION_WAIT_MILLIS = 1_000L
        }
    }

@Module
@InstallIn(SingletonComponent::class)
internal abstract class LastShownDistanceModule {
    @Binds
    abstract fun lastShownDistanceStore(impl: PrefsLastShownDistanceStore): LastShownDistanceStore
}

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface LastShownDistanceEntryPoint {
    fun lastShownDistanceStore(): LastShownDistanceStore
}

/**
 * Hilt 그래프에서 저장소를 꺼낸다. ViewModel은 앱 내비게이션에서 저장소 없이 만들어지므로 [CumulativeDistanceLifecycle]이 이 값을 붙인다.
 * 미리보기나 Hilt 앱이 아닌 테스트에서는 null이고, 그때는 달려오기 없이 보여 준다.
 */
@Composable
internal fun rememberLastShownDistanceStore(): LastShownDistanceStore? {
    val context = LocalContext.current
    val inspection = LocalInspectionMode.current
    return remember(context, inspection) {
        if (inspection) {
            null
        } else {
            runCatching {
                EntryPointAccessors
                    .fromApplication(
                        context.applicationContext,
                        LastShownDistanceEntryPoint::class.java,
                    ).lastShownDistanceStore()
            }.getOrNull()
        }
    }
}
