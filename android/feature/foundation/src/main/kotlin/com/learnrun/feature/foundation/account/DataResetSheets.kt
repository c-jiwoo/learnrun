package com.learnrun.feature.foundation.account

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.component.LearnRunCautionButton
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunSheet
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.diorama.SettingsKey
import com.learnrun.core.designsystem.component.diorama.SettingsKeyTone
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.foundation.R
import com.learnrun.core.designsystem.R as DesignR

// 기록 초기화 확인은 계정 삭제와 같이 두 단계다(FR-030).
private const val DATA_RESET_STEPS = 2

private val deletedItems =
    listOf(
        R.string.account_reset_deleted_runs,
        R.string.account_reset_deleted_rewards,
        R.string.account_reset_deleted_profile,
    )

// 신체 정보·프로필 사진은 가입 때만 받아 온보딩에서 다시 묻지 않으므로 남긴다(FR-031, S15P31E104-615).
private val keptItems =
    listOf(R.string.account_reset_kept_account, R.string.account_reset_kept_body, R.string.account_reset_kept_consent)

private val finalFacts =
    listOf(R.string.account_reset_fact_undo, R.string.account_reset_fact_devices, R.string.account_reset_fact_onboarding)

/** 기록 초기화 시트에서 누를 수 있는 동작. 미리보기는 빈 동작을 쓴다. */
internal class DataResetActions(
    val onContinue: () -> Unit = {},
    val onAcknowledge: (Boolean) -> Unit = {},
    val onConfirm: () -> Unit = {},
    val onDismiss: () -> Unit = {},
)

/**
 * 기록 초기화 두 단계 확인(US7, FR-030). Figma에 화면이 없어 계정 삭제 시트(179:2·180:2)와 같은 틀을 쓴다(docs/design/screens.md).
 * 첫 확인은 지워지는 것·남는 것과 올리지 못한 기록 수를, 두 번째는 되돌릴 수 없다는 점을 보여 주고 체크를 받는다.
 */
@Composable
internal fun DataResetSheets(
    state: AccountUiState,
    viewModel: AccountViewModel,
) {
    val step = state.dataResetStep
    // 닫히는 동안에도 마지막 내용을 그대로 그린다.
    var shown by remember { mutableStateOf(step) }
    if (step != null) shown = step
    AccountSheet(visible = step != null, onDismiss = viewModel::dismissDataReset) {
        DataResetSheetContent(
            step = shown ?: DataResetStep.FIRST_CONFIRM,
            acknowledged = state.dataResetAcknowledged,
            busy = state.busy,
            pendingCount = state.pendingCount,
            actions =
                DataResetActions(
                    onContinue = viewModel::confirmDataResetFirst,
                    onAcknowledge = viewModel::acknowledgeDataReset,
                    onConfirm = viewModel::confirmDataResetFinal,
                    onDismiss = viewModel::dismissDataReset,
                ),
        )
    }
}

@Composable
internal fun ColumnScope.DataResetSheetContent(
    step: DataResetStep,
    acknowledged: Boolean,
    busy: Boolean,
    pendingCount: Int,
    actions: DataResetActions,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    SettingsKey(
        icon = DesignR.drawable.ic_lucide_rotate_ccw,
        tone = SettingsKeyTone.SLATE,
        size = LearnRunTheme.sizes.controlButton,
        modifier = Modifier.padding(top = spacing.xxs),
    )
    Text(
        text = stringResource(R.string.account_reset_step, if (step == DataResetStep.FIRST_CONFIRM) 1 else 2, DATA_RESET_STEPS),
        style = LearnRunTheme.typography.labelSmall,
        color = colors.cautionText,
        modifier = Modifier.padding(top = spacing.lg),
    )
    when (step) {
        DataResetStep.FIRST_CONFIRM -> {
            SheetTitle(R.string.account_reset_first_title, Modifier.padding(top = spacing.sm))
            SheetMessage(R.string.account_reset_first_message)
            ItemGroup(R.string.account_reset_deleted_label, deletedItems, colors.cautionText)
            ItemGroup(R.string.account_reset_kept_label, keptItems, colors.textSecondary)
            if (pendingCount > 0) {
                Text(
                    text = stringResource(R.string.account_reset_pending, pendingCount),
                    style = LearnRunTheme.typography.label,
                    color = colors.warningText,
                    modifier =
                        Modifier
                            .padding(top = spacing.lg)
                            .fillMaxWidth()
                            .clip(LearnRunTheme.shapes.iconTile)
                            .background(colors.cautionSurface)
                            .padding(horizontal = spacing.section, vertical = spacing.md),
                )
            }
            SheetButtons {
                LearnRunCautionButton(
                    text = stringResource(R.string.account_reset_continue),
                    // 진행 중에 다시 눌러도 AccountViewModel이 무시한다.
                    onClick = actions.onContinue,
                    modifier = Modifier.testTag(AccountTestTags.RESET_CONTINUE),
                )
                LearnRunTextLink(
                    text = stringResource(R.string.account_cancel),
                    onClick = actions.onDismiss,
                    color = colors.textSecondary,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
        }

        DataResetStep.FINAL_CONFIRM -> {
            SheetTitle(R.string.account_reset_final_title, Modifier.padding(top = spacing.sm))
            Bullets(finalFacts, colors.cautionText, Modifier.padding(top = spacing.lg))
            AcknowledgeRow(
                checked = acknowledged,
                onChange = actions.onAcknowledge,
                text = R.string.account_delete_acknowledge,
                tag = AccountTestTags.RESET_ACKNOWLEDGE,
            )
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = spacing.lg),
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                LearnRunKeycapButton(
                    text = stringResource(R.string.account_reset_confirm),
                    onClick = actions.onConfirm,
                    style = LearnRunKeycapStyle.DESTRUCTIVE,
                    enabled = acknowledged && !busy,
                    modifier = Modifier.testTag(AccountTestTags.RESET_CONFIRM),
                )
                LearnRunKeycapButton(
                    text = stringResource(R.string.account_cancel),
                    onClick = actions.onDismiss,
                    style = LearnRunKeycapStyle.SECONDARY,
                )
            }
        }
    }
}

/** 제목 한 줄과 점 목록. 지워지는 것·남는 것을 나눠 보여 준다. */
@Composable
private fun ItemGroup(
    @StringRes label: Int,
    items: List<Int>,
    dot: Color,
) {
    val spacing = LearnRunTheme.spacing
    Text(
        text = stringResource(label),
        style = LearnRunTheme.typography.labelSmall,
        color = LearnRunTheme.colors.textSecondary,
        modifier = Modifier.padding(top = spacing.lg),
    )
    Bullets(items, dot, Modifier.padding(top = spacing.sm))
}

@Composable
private fun Bullets(
    items: List<Int>,
    dot: Color,
    modifier: Modifier = Modifier,
) {
    val spacing = LearnRunTheme.spacing
    Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        items.forEach { item ->
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Box(
                    Modifier
                        .padding(top = spacing.sm)
                        .size(spacing.xs)
                        .clip(LearnRunTheme.shapes.circle)
                        .background(dot),
                )
                Text(text = stringResource(item), style = LearnRunTheme.typography.bodySmall, color = LearnRunTheme.colors.textStrong)
            }
        }
    }
}

@Composable
private fun DataResetPreview(
    step: DataResetStep,
    acknowledged: Boolean = false,
    busy: Boolean = false,
    pendingCount: Int = 0,
) {
    LearnRunTheme {
        Box(Modifier.fillMaxSize().background(LearnRunTheme.colors.screen)) {
            LearnRunSheet(
                visible = true,
                onDismissRequest = {},
                showHandle = false,
                modifier = Modifier.padding(horizontal = LearnRunTheme.spacing.md).padding(bottom = LearnRunTheme.spacing.md),
            ) {
                DataResetSheetContent(step, acknowledged, busy, pendingCount, DataResetActions())
            }
        }
    }
}

@Preview(name = "기록 초기화 1/2", widthDp = 390, heightDp = 844)
@Composable
private fun DataResetFirstPreview() = DataResetPreview(DataResetStep.FIRST_CONFIRM)

@Preview(name = "기록 초기화 1/2 · 올리지 못한 기록", widthDp = 390, heightDp = 844)
@Composable
private fun DataResetFirstPendingPreview() = DataResetPreview(DataResetStep.FIRST_CONFIRM, pendingCount = 3)

@Preview(name = "기록 초기화 2/2 · 체크 전", widthDp = 390, heightDp = 844)
@Composable
private fun DataResetFinalPreview() = DataResetPreview(DataResetStep.FINAL_CONFIRM)

@Preview(name = "기록 초기화 2/2 · 체크함", widthDp = 390, heightDp = 844)
@Composable
private fun DataResetFinalCheckedPreview() = DataResetPreview(DataResetStep.FINAL_CONFIRM, acknowledged = true)

@Preview(name = "기록 초기화 2/2 · 진행 중", widthDp = 390, heightDp = 844)
@Composable
private fun DataResetFinalBusyPreview() = DataResetPreview(DataResetStep.FINAL_CONFIRM, acknowledged = true, busy = true)
