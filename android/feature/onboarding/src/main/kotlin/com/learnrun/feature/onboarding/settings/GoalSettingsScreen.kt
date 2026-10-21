package com.learnrun.feature.onboarding.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.feature.onboarding.OnboardingDimens
import com.learnrun.feature.onboarding.R
import com.learnrun.feature.onboarding.goal.kmText
import com.learnrun.feature.onboarding.goal.label
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

object GoalSettingsTestTags {
    const val AXIS = "settings_goal_axis"
    const val VALUE = "settings_goal_value"
    const val WEEKLY_FREQUENCY = "settings_goal_weekly_frequency"
}

/** 설정 "목표·주간 빈도"(T044, US2 AS6). 지금은 저장한 값만 보여 주고, 편집과 예약은 US5에서 더한다. */
@HiltViewModel
class GoalSettingsViewModel
    @Inject
    constructor(
        profiles: ProfileRepository,
    ) : ViewModel() {
        val profile: StateFlow<UserProfile?> =
            profiles.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }

@Composable
fun GoalSettingsRoute(viewModel: GoalSettingsViewModel) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    profile?.let { GoalSettingsScreen(it) }
}

@Composable
fun GoalSettingsScreen(
    profile: UserProfile,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(OnboardingDimens.screenPadding),
        verticalArrangement = Arrangement.spacedBy(OnboardingDimens.sectionGap),
    ) {
        Text(
            text = stringResource(R.string.settings_goal_title),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
        )
        Item(
            label = stringResource(R.string.settings_goal_axis),
            value = profile.axis?.let { stringResource(it.label()) } ?: stringResource(R.string.settings_goal_none),
            tag = GoalSettingsTestTags.AXIS,
        )
        Item(label = stringResource(R.string.settings_goal_value), value = goalText(profile), tag = GoalSettingsTestTags.VALUE)
        Item(
            label = stringResource(R.string.settings_goal_weekly_frequency),
            value =
                profile.weeklyFrequency?.let { stringResource(R.string.settings_goal_weekly_frequency_value, it) }
                    ?: stringResource(R.string.settings_goal_none),
            tag = GoalSettingsTestTags.WEEKLY_FREQUENCY,
        )
    }
}

@Composable
private fun Item(
    label: String,
    value: String,
    tag: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(OnboardingDimens.itemGap)) {
        Text(text = label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag(tag))
    }
}

@Composable
private fun goalText(profile: UserProfile): String {
    val goal = profile.goal
    val none = stringResource(R.string.settings_goal_none)
    return when (profile.axis) {
        Axis.DURATION -> {
            goal?.durationMs?.let { stringResource(R.string.settings_goal_minutes, it / 60_000) } ?: none
        }

        Axis.DISTANCE -> {
            goal?.distanceMeters?.let { stringResource(R.string.onboarding_goal_preset_km, kmText(it)) } ?: none
        }

        Axis.RECORD -> {
            val distance = profile.targetDistanceMeters?.let { stringResource(R.string.onboarding_goal_preset_km, kmText(it)) } ?: none
            val seconds = goal?.targetTimeMs?.div(1_000)
            if (seconds == null) {
                stringResource(R.string.settings_goal_record_without_time, distance)
            } else {
                stringResource(R.string.settings_goal_record, distance, seconds / 60, seconds % 60)
            }
        }

        Axis.WEIGHT, null -> {
            none
        }
    }
}
