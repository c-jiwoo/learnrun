package com.learnrun.feature.prerun.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.component.LearnRunSettingsCard
import com.learnrun.core.designsystem.component.LearnRunSettingsRow
import com.learnrun.core.designsystem.component.LearnRunSwitch
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

object AutoPauseSettingTags {
    const val TOGGLE = "settings_auto_pause"
    const val ERROR = "settings_auto_pause_error"
}

/**
 * 설정 "목표·달리기"의 자동 일시정지 항목(FR-029). 시작 화면 달리기 방식 카드의 토글과 같은 001 프로필 값을 보고 바꾼다.
 * 배치는 app 모듈 `SettingsScreen`이 맡는다.
 */
@Composable
fun AutoPauseSettingItem(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    saveFailed: Boolean = false,
    divider: Boolean = false,
) {
    val title = "자동 일시정지"
    Column(modifier) {
        LearnRunSettingsRow(
            title = title,
            description = "멈추면 기록도 잠깐 멈춰요. 시작 화면에서도 같은 값을 바꿀 수 있어요",
            divider = divider,
            trailing = {
                LearnRunSwitch(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                    enabled = enabled,
                    modifier = Modifier.semantics { contentDescription = title }.testTag(AutoPauseSettingTags.TOGGLE),
                )
            },
        )
        if (saveFailed) {
            Text(
                "자동 일시정지를 저장하지 못했어요. 기존 설정을 유지했어요. 다시 시도해 주세요",
                Modifier.padding(bottom = LearnRunTheme.spacing.md).testTag(AutoPauseSettingTags.ERROR),
                style = LearnRunTheme.typography.bodySmall,
                color = LearnRunTheme.colors.cautionText,
            )
        }
    }
}

/** 프로필 저장소에 연결한 항목. 바꾸는 즉시 저장하고, 화면 값은 프로필 관찰로 따라간다. 프로필을 읽기 전에는 조작을 막는다. */
@Composable
fun AutoPauseSetting(
    profiles: ProfileRepository,
    modifier: Modifier = Modifier,
    divider: Boolean = false,
) {
    val profile: UserProfile? by remember(profiles) { profiles.observe() }.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    var saving by remember(profiles) { mutableStateOf(false) }
    var saveFailed by remember(profiles) { mutableStateOf(false) }
    AutoPauseSettingItem(
        checked = profile?.autoPause ?: true,
        onCheckedChange = { enabled ->
            // 재구성 전에 콜백이 다시 와도 중복 저장을 막는다.
            if (profile != null && !saving) {
                saving = true
                saveFailed = false
                scope.launch {
                    try {
                        when (val result = profiles.patch(ProfilePatch(autoPause = Patch.Set(enabled)))) {
                            is DomainResult.Failure -> {
                                saveFailed = true
                            }

                            is DomainResult.Success -> {
                                // 저장 반환보다 Room 관찰이 늦어도 이전 값으로 다시 토글하지 않는다.
                                snapshotFlow { profile?.autoPause }.first { it == result.value.autoPause }
                            }
                        }
                    } finally {
                        saving = false
                    }
                }
            }
        },
        modifier = modifier,
        enabled = profile != null && !saving,
        saveFailed = saveFailed,
        divider = divider,
    )
}

@Preview(showBackground = true)
@Composable
private fun AutoPauseSettingItemOnPreview() {
    LearnRunTheme { LearnRunSettingsCard { AutoPauseSettingItem(checked = true, onCheckedChange = {}) } }
}

@Preview(showBackground = true)
@Composable
private fun AutoPauseSettingItemOffPreview() {
    LearnRunTheme { LearnRunSettingsCard { AutoPauseSettingItem(checked = false, onCheckedChange = {}, saveFailed = true) } }
}
