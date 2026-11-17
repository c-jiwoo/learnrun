package com.learnrun.feature.tracking.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStoreFile
import com.learnrun.feature.tracking.di.TrackingScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/** 스테이지 러닝을 시작할 때 읽는 "목표 달성 시 자동 종료" 값(006 FR-025). */
fun interface GoalAutoFinishPreference {
    /** 저장값을 읽을 때까지 기다린다. 기본은 켜짐이다. */
    suspend fun awaitAutoFinish(): Boolean
}

/**
 * 설정 "목표·러닝 > 목표 달성 시 자동 종료"(006 FR-025, 2026-11-17). 001 프로필에 필드가 없어 음성 안내처럼 기기 DataStore에 둔다.
 * 기본은 켜짐이다. 값은 러닝을 시작할 때만 읽어 정책 상태에 넣으므로, 달리는 중에 바꿔도 그 러닝에는 영향이 없다.
 */
@Singleton
class GoalAutoFinishSettings internal constructor(
    private val store: DataStore<Preferences>,
    scope: CoroutineScope,
) : GoalAutoFinishPreference {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @TrackingScope scope: CoroutineScope,
    ) : this(PreferenceDataStoreFactory.create(scope = scope) { context.preferencesDataStoreFile(FILE) }, scope)

    // 파일을 처음 읽기 전에는 null이다. 꺼 둔 설정을 기본값 true로 잘못 보지 않게 한다.
    private val loaded: StateFlow<Boolean?> =
        store.data.map<Preferences, Boolean?> { it[KEY] ?: true }.stateIn(scope, SharingStarted.Eagerly, null)

    /** 설정 화면 표시용. 읽기 전에는 기본값(켜짐)을 보여 준다. */
    val enabled: StateFlow<Boolean> =
        loaded.map { it ?: true }.stateIn(scope, SharingStarted.Eagerly, true)

    override suspend fun awaitAutoFinish(): Boolean = loaded.filterNotNull().first()

    suspend fun setEnabled(value: Boolean) {
        store.edit { it[KEY] = value }
    }

    private companion object {
        const val FILE = "goal_auto_finish"
        val KEY = booleanPreferencesKey("goalAutoFinishEnabled")
    }
}
