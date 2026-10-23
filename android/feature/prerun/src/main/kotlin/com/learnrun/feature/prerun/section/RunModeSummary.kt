package com.learnrun.feature.prerun.section

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunChoiceButton
import com.learnrun.core.designsystem.component.LearnRunChoiceGroup
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.component.LearnRunToggle
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.prerun.PreRunPhrases
import com.learnrun.core.domain.prerun.model.RunModeLock
import com.learnrun.core.domain.prerun.model.RunModeOption
import com.learnrun.core.domain.prerun.model.RunModeSummary as Summary

/**
 * 방식은 현재 연결 상태로 잠그고, 위치는 PHONE에서만 묻는다. 방식·위치 기본값 저장은 여기서 하지 않는다.
 * 자동 일시정지는 설정 화면과 같은 001 프로필 값이라 [onAutoPause]가 바로 저장한다(FR-029).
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
    onAutoPause: (Boolean) -> Unit = {},
    autoPauseEnabled: Boolean = true,
) {
    LearnRunCard(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("달리기 방식", Modifier.weight(1f), style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
            if (summary.expanded) {
                LearnRunTextButton(
                    "접기",
                    onToggle,
                    enabled =
                        !(summary.mode == RunMode.PHONE && summary.phonePosition == null) &&
                            options.none { it.mode == summary.mode && !it.enabled },
                )
            }
        }
        val text =
            buildList {
                add(summary.mode.label())
                if (summary.mode == RunMode.PHONE) summary.phonePosition?.let { add(it.label()) }
                add("자동 일시정지 ${if (summary.autoPause) "켜짐" else "꺼짐"}")
            }.joinToString(" · ")
        if (!summary.expanded) LearnRunTextButton(text, onToggle, Modifier.testTag("prerun_mode_summary"))
        if (summary.expanded) {
            val paired = options.any { it.mode != RunMode.PHONE && it.lockReason != RunModeLock.WATCH_NOT_CONNECTED }
            if (paired) {
                LearnRunChoiceGroup(Modifier.fillMaxWidth()) {
                    options.forEach { option ->
                        LearnRunChoiceButton(
                            option.mode.label(),
                            summary.mode == option.mode,
                            { onMode(option.mode) },
                            Modifier.weight(1f).testTag("prerun_mode_${option.mode}"),
                            accent = false,
                            enabled = option.enabled,
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
                options.mapNotNull { it.lockReason }.distinct().forEach { reason ->
                    val key =
                        when (reason) {
                            RunModeLock.WATCH_PERMISSION -> PreRunPhrases.WATCH_PERMISSION_LOCK
                            RunModeLock.WATCH_DISCONNECTED -> PreRunPhrases.WATCH_DISCONNECTED_LOCK
                            RunModeLock.INTERVAL_NEEDS_PHONE -> PreRunPhrases.INTERVAL_NEEDS_PHONE_LOCK
                            RunModeLock.ASSESSMENT_NEEDS_PHONE -> PreRunPhrases.ASSESSMENT_NEEDS_PHONE_LOCK
                            RunModeLock.WATCH_NOT_CONNECTED -> null
                        }
                    key?.let { Notice(PreRunPhrases.text(it)) }
                    if (reason == RunModeLock.INTERVAL_NEEDS_PHONE && summary.mode == RunMode.WATCH) Notice("휴대폰+워치로 바꿔 주세요")
                    if (reason in setOf(RunModeLock.WATCH_PERMISSION, RunModeLock.WATCH_DISCONNECTED)) {
                        LearnRunTextButton("설정으로 가기", onSettings, Modifier.testTag("prerun_watch_settings"))
                    }
                }
            }
            if (summary.mode == RunMode.PHONE) {
                Notice("휴대폰 위치")
                LearnRunChoiceGroup(Modifier.fillMaxWidth()) {
                    PhonePosition.entries.forEach { position ->
                        LearnRunChoiceButton(
                            position.label(),
                            position == summary.phonePosition,
                            { onPosition(position) },
                            Modifier.weight(1f).testTag("prerun_position_$position"),
                            accent = false,
                        )
                    }
                }
                Notice(PreRunPhrases.text(PreRunPhrases.CADENCE_POSITION_NOTICE))
            } else if (summary.mode == RunMode.PHONE_WATCH) {
                Notice("케이던스와 심박은 워치로 재요")
            }
            LearnRunToggle(
                "자동 일시정지",
                summary.autoPause,
                onAutoPause,
                Modifier.testTag(AUTO_PAUSE_TAG),
                enabled = autoPauseEnabled,
            )
            Notice("멈추면 기록도 잠깐 멈춰요 · 설정과 같은 값")
        }
    }
}

internal const val AUTO_PAUSE_TAG = "prerun_auto_pause"

@Composable
private fun Notice(text: String) {
    Text(text, style = LearnRunTheme.typography.bodySmall, color = LearnRunTheme.colors.textSecondary)
}

private fun RunMode.label(): String =
    when (this) {
        RunMode.PHONE -> "휴대폰만"
        RunMode.PHONE_WATCH -> "휴대폰+워치"
        RunMode.WATCH -> "워치만"
    }

private fun PhonePosition.label(): String =
    when (this) {
        PhonePosition.POCKET -> "주머니"
        PhonePosition.ARMBAND -> "암밴드"
        PhonePosition.HAND -> "손"
    }
