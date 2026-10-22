package com.learnrun.feature.tracking.settings

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunSettingsCard
import com.learnrun.core.designsystem.component.LearnRunSettingsRow
import com.learnrun.core.designsystem.component.LearnRunSwitch
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.tracking.R
import com.learnrun.feature.tracking.di.TrackingScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 음성 안내 켜기·끄기(FR-022, research 11절, T064). 001 프로필에 필드가 없어 기기 DataStore에 둔다. 기본은 켜짐이다.
 * 꺼져 있어도 음성 큐는 요청을 받고 Skipped(VOICE_DISABLED)를 돌려준다. 008·007 판정과 기록은 그대로 간다.
 */
@Singleton
class VoiceGuidanceSettings internal constructor(
    private val store: DataStore<Preferences>,
    scope: CoroutineScope,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @TrackingScope scope: CoroutineScope,
    ) : this(PreferenceDataStoreFactory.create(scope = scope) { context.preferencesDataStoreFile(FILE) }, scope)

    // 파일을 처음 읽기 전에는 null이다. 꺼 둔 설정을 기본값 true로 잘못 보지 않게 한다.
    private val loaded: StateFlow<Boolean?> =
        store.data.map<Preferences, Boolean?> { it[KEY] ?: true }.stateIn(scope, SharingStarted.Eagerly, null)

    /** 설정 화면 표시용. 읽기 전에는 기본값(켜짐)을 보여 준다. 재생 여부 판단에는 [current]·[awaitEnabled]를 쓴다. */
    val enabled: StateFlow<Boolean> =
        loaded.map { it ?: true }.stateIn(scope, SharingStarted.Eagerly, true)

    /** 읽은 설정값. 아직 읽지 못했으면 null이다. */
    val current: Boolean? get() = loaded.value

    /** 설정을 읽을 때까지 기다린 뒤 값을 돌려준다. */
    suspend fun awaitEnabled(): Boolean = loaded.filterNotNull().first()

    suspend fun setEnabled(value: Boolean) {
        store.edit { it[KEY] = value }
    }

    private companion object {
        const val FILE = "voice_guidance"
        val KEY = booleanPreferencesKey("voiceGuidanceEnabled")
    }
}

object VoiceGuidanceSettingsTags {
    const val SWITCH = "voice_guidance_switch"
}

/** 설정 "목표·달리기 > 음성 안내" 화면. app 모듈이 설정 route에 붙인다. */
@Composable
fun VoiceGuidanceSettingsRoute(
    settings: VoiceGuidanceSettings,
    modifier: Modifier = Modifier,
) {
    val enabled by settings.enabled.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val spacing = LearnRunTheme.spacing
    val title = stringResource(R.string.voice_guidance_title)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.screenHorizontal)
                .padding(top = spacing.xl, bottom = spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing.section),
    ) {
        Text(
            text = title,
            style = LearnRunTheme.typography.headline,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.padding(horizontal = spacing.xs).semantics { heading() },
        )
        LearnRunSettingsCard {
            LearnRunSettingsRow(
                title = title,
                description = stringResource(R.string.voice_guidance_description),
                trailing = {
                    LearnRunSwitch(
                        checked = enabled,
                        onCheckedChange = { value -> scope.launch { settings.setEnabled(value) } },
                        modifier =
                            Modifier
                                .semantics { contentDescription = title }
                                .testTag(VoiceGuidanceSettingsTags.SWITCH),
                    )
                },
            )
        }
    }
}
