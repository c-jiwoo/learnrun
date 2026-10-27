package com.learnrun.app.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.app.R
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunPill
import com.learnrun.core.designsystem.component.LearnRunSettingsCard
import com.learnrun.core.designsystem.component.LearnRunSettingsPage
import com.learnrun.core.designsystem.component.LearnRunSettingsRow
import com.learnrun.core.designsystem.component.diorama.SettingsObjectKind
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.designsystem.R as DesignR

object WatchSettingsTestTags {
    const val STATUS = "watch_status"
    const val CONNECT = "watch_connect"
}

private val connectSteps =
    listOf(
        R.string.watch_step_install to R.string.watch_step_install_note,
        R.string.watch_step_permission to R.string.watch_step_permission_note,
        R.string.watch_step_health_connect to R.string.watch_step_health_connect_note,
    )

/**
 * 설정 > 연결 > 갤럭시 워치·Health Connect(디자인 187). 013 spec이 워치 연결을 만들기 전까지 테스트용 화면이다.
 * 연결 키를 누르면 화면 안 상태로만 연결됨으로 바뀐다. [connected]가 null이면 [SettingsDemo.summary] 값에서 시작한다.
 */
@Composable
fun WatchSettingsScreen(
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    connected: Boolean? = null,
) {
    var linked by remember { mutableStateOf(connected ?: SettingsDemo.summary.watchConnected) }
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunSettingsPage(
        title = stringResource(R.string.watch_title),
        onBack = onBack,
        backContentDescription = stringResource(R.string.settings_back),
        modifier = modifier,
        headerObject = if (linked) SettingsObjectKind.WatchOn else SettingsObjectKind.WatchOff,
        bottomBar =
            if (linked) {
                null
            } else {
                {
                    LearnRunKeycapButton(
                        text = stringResource(R.string.watch_connect),
                        onClick = { linked = true },
                        leadingIcon = DesignR.drawable.ic_lucide_watch,
                        modifier = Modifier.testTag(WatchSettingsTestTags.CONNECT),
                    )
                }
            },
    ) {
        LearnRunCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.section)) {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(text = stringResource(R.string.watch_name), style = LearnRunTheme.typography.title, color = colors.textPrimary)
                    Text(
                        text = stringResource(R.string.watch_note),
                        style = LearnRunTheme.typography.caption,
                        color = colors.textSecondary,
                    )
                }
                LearnRunPill(
                    text = stringResource(if (linked) R.string.settings_value_connected else R.string.settings_value_not_connected),
                    modifier = Modifier.testTag(WatchSettingsTestTags.STATUS),
                )
            }
        }
        if (!linked) {
            LearnRunCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = spacing.lg, end = spacing.lg, top = spacing.section)) {
                Text(text = stringResource(R.string.watch_steps_title), style = LearnRunTheme.typography.title, color = colors.textPrimary)
                Column(Modifier.padding(top = spacing.sm, bottom = spacing.xs)) {
                    connectSteps.forEachIndexed { index, (title, note) ->
                        if (index > 0) HorizontalDivider(color = colors.line)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = spacing.md),
                            horizontalArrangement = Arrangement.spacedBy(spacing.md),
                        ) {
                            Box(
                                Modifier
                                    .size(LearnRunTheme.sizes.iconKey)
                                    .clip(LearnRunTheme.shapes.checkbox)
                                    .background(colors.surfaceTint),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(text = "${index + 1}", style = LearnRunTheme.typography.numberSmall, color = colors.primaryText)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(text = stringResource(title), style = LearnRunTheme.typography.label, color = colors.textPrimary)
                                Text(text = stringResource(note), style = LearnRunTheme.typography.caption, color = colors.textSecondary)
                            }
                        }
                    }
                }
            }
        }
        LearnRunSettingsCard {
            val state = stringResource(if (linked) R.string.settings_value_on else R.string.settings_value_off)
            LearnRunSettingsRow(
                title = stringResource(R.string.watch_health_heart),
                description = stringResource(R.string.watch_health_heart_note),
                trailing = { Text(text = state, style = LearnRunTheme.typography.bodySmall, color = colors.textSecondary) },
            )
            LearnRunSettingsRow(
                title = stringResource(R.string.watch_health_weight),
                description = stringResource(R.string.watch_health_weight_note),
                divider = true,
                trailing = { Text(text = state, style = LearnRunTheme.typography.bodySmall, color = colors.textSecondary) },
            )
        }
    }
}
