package com.learnrun.feature.prerun.section

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunSegmentOption
import com.learnrun.core.designsystem.component.LearnRunSegmented
import com.learnrun.core.designsystem.component.LearnRunSwitch
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.ShapedPressIndication
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.prerun.PreRunPhrases
import com.learnrun.core.domain.prerun.model.RunModeLock
import com.learnrun.core.domain.prerun.model.RunModeOption
import com.learnrun.feature.prerun.R
import com.learnrun.core.designsystem.R as DesignR
import com.learnrun.core.domain.prerun.model.RunModeSummary as Summary

/**
 * 방식은 현재 연결 상태로 잠그고, 위치는 PHONE에서만 묻는다. 방식·위치 기본값 저장은 여기서 하지 않는다.
 */
@Composable
fun RunModeSummary(
    summary: Summary,
    options: List<RunModeOption>,
    onToggle: () -> Unit,
    onMode: (RunMode) -> Unit,
    onPosition: (PhonePosition) -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    // 워치 측정 권한이 없어 잠겼으면 설정으로 보내지 않고 그 자리에서 워치 앱을 열어 묻는다(013 FR-003, S15P31E104-597).
    onRequestWatchPermission: () -> Unit = onSettings,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunCard(modifier.fillMaxWidth()) {
        val text =
            buildList {
                add(summary.mode.label())
                if (summary.mode == RunMode.PHONE) summary.phonePosition?.let { add(it.label()) }
            }.joinToString(" · ")
        if (!summary.expanded) {
            // 접힌 상태: 지난 값 요약 줄 전체를 눌러 펼친다.
            // 눌림 물결은 둥근 칸 안에만 그린다. 글자가 칸 끝에 붙어 있어 겹 칸만 자른다(S15P31E104-670).
            val interaction = remember { MutableInteractionSource() }
            Box(
                Modifier
                    .fillMaxWidth()
                    .clickable(interaction, indication = null, role = Role.Button, onClick = onToggle)
                    .testTag("prerun_mode_summary"),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        SectionTitle()
                        Text(
                            text,
                            style = LearnRunTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(top = spacing.xxs),
                        )
                    }
                    Text(stringResource(R.string.start_method_change), style = LearnRunTheme.typography.label, color = colors.primaryText)
                }
                ShapedPressIndication(interaction, LearnRunTheme.shapes.inset)
            }
            return@LearnRunCard
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SectionTitle() }
            TitleLink(
                stringResource(R.string.start_method_collapse),
                onToggle,
                enabled =
                    !(summary.mode == RunMode.PHONE && summary.phonePosition == null) &&
                        options.none { it.mode == summary.mode && !it.enabled },
            )
        }
        val paired = options.any { it.mode != RunMode.PHONE && it.lockReason != RunModeLock.WATCH_NOT_CONNECTED }
        if (paired) {
            LearnRunSegmented(
                options =
                    options.map { option ->
                        LearnRunSegmentOption(
                            label = option.mode.label(),
                            enabled = option.enabled,
                            icon = if (!option.enabled) DesignR.drawable.ic_lucide_lock else null,
                            testTag = "prerun_mode_${option.mode}",
                        )
                    },
                selectedIndex = options.indexOfFirst { it.mode == summary.mode }.takeIf { it >= 0 },
                onSelect = { onMode(options[it].mode) },
                modifier = Modifier.padding(top = spacing.sm),
            )
        }
        options.mapNotNull { it.lockReason }.distinct().forEach { reason ->
            val key =
                when (reason) {
                    RunModeLock.WATCH_PERMISSION -> PreRunPhrases.WATCH_PERMISSION_LOCK
                    RunModeLock.WATCH_DISCONNECTED -> PreRunPhrases.WATCH_DISCONNECTED_LOCK
                    RunModeLock.WATCH_NOT_CONNECTED -> null
                }
            key?.let { LockNotice(PreRunPhrases.text(it)) }
            if (reason == RunModeLock.WATCH_PERMISSION) {
                LearnRunTextLink("워치에서 허용하기", onRequestWatchPermission, Modifier.testTag("prerun_watch_permission"))
            } else if (reason == RunModeLock.WATCH_DISCONNECTED) {
                LearnRunTextLink("설정으로 가기", onSettings, Modifier.testTag("prerun_watch_settings"))
            }
        }
        if (summary.mode == RunMode.PHONE) {
            Text(
                stringResource(R.string.start_position),
                style = LearnRunTheme.typography.labelSmall,
                color = colors.textSecondary,
                modifier = Modifier.padding(top = spacing.lg),
            )
            LearnRunSegmented(
                options = PhonePosition.entries.map { LearnRunSegmentOption(it.label(), testTag = "prerun_position_$it") },
                selectedIndex = PhonePosition.entries.indexOf(summary.phonePosition).takeIf { it >= 0 },
                onSelect = { onPosition(PhonePosition.entries[it]) },
                modifier = Modifier.padding(top = spacing.xs),
            )
        } else if (summary.mode == RunMode.PHONE_WATCH) {
            Notice("케이던스와 심박은 워치로 재요")
        }
    }
}

@Composable
private fun SectionTitle() {
    Text(
        stringResource(R.string.prerun_section_run_mode),
        style = LearnRunTheme.typography.title,
        color = LearnRunTheme.colors.textPrimary,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun LockNotice(text: String) {
    Text(
        text,
        style = LearnRunTheme.typography.labelSmall,
        color = LearnRunTheme.colors.warningText,
        modifier = Modifier.padding(top = LearnRunTheme.spacing.xs),
    )
}

@Composable
private fun Notice(text: String) {
    Text(
        text,
        style = LearnRunTheme.typography.caption,
        color = LearnRunTheme.colors.textSecondary,
        modifier = Modifier.padding(top = LearnRunTheme.spacing.xs),
    )
}

private fun RunMode.label(): String =
    when (this) {
        RunMode.PHONE -> "휴대폰만"

        RunMode.PHONE_WATCH -> "휴대폰+워치"

        // 이전 기록 읽기용 값이다. RunModePolicy가 휴대폰만으로 바꿔 선택지·요약에 나오지 않는다(S15P31E104-622).
        RunMode.WATCH -> "휴대폰만"
    }

private fun PhonePosition.label(): String =
    when (this) {
        PhonePosition.POCKET -> "주머니"
        PhonePosition.ARMBAND -> "암밴드"
        PhonePosition.HAND -> "손"
    }
