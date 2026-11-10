package com.learnrun.feature.engagement.home

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** 홈 배치 요약 카드를 닫은 첫 측정 run(018 FR-047). 서버로 보내지 않고 기기에만 남긴다(spec 핵심 개념 "배치 요약"). */
interface PlacementCardDismissals {
    fun observe(): Flow<Set<RunId>>

    suspend fun dismiss(runId: RunId)
}

/** 기기 DataStore에 닫은 run id를 모아 둔다. run id가 계정마다 달라 계정을 따로 나누지 않는다(research R25). */
@Singleton
class DataStorePlacementCardDismissals internal constructor(
    private val store: DataStore<Preferences>,
) : PlacementCardDismissals {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(
        PreferenceDataStoreFactory.create(scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) {
            context.preferencesDataStoreFile(FILE)
        },
    )

    override fun observe(): Flow<Set<RunId>> =
        store.data.map { prefs ->
            prefs[KEY].orEmpty().mapNotNull { text -> Id.parse(text).getOrNull() }.toSet()
        }

    override suspend fun dismiss(runId: RunId) {
        store.edit { it[KEY] = it[KEY].orEmpty() + runId.toString() }
    }

    private companion object {
        const val FILE = "placement_card"
        val KEY = stringSetPreferencesKey("dismissedRunIds")
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class PlacementCardModule {
    @Binds
    abstract fun dismissals(impl: DataStorePlacementCardDismissals): PlacementCardDismissals
}
