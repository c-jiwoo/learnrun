package com.learnrun.feature.foundation.account

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.component.LearnRunCautionButton
import com.learnrun.core.designsystem.component.LearnRunIconTile
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunPill
import com.learnrun.core.designsystem.component.LearnRunPillTone
import com.learnrun.core.designsystem.component.LearnRunSheet
import com.learnrun.core.designsystem.theme.IconTileColors
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.foundation.R
import com.learnrun.core.designsystem.R as DesignR

// 기록 초기화 확인은 계정 삭제와 같이 두 단계다(FR-030).
private const val DATA_RESET_STEPS = 2

private val deletedItems =
    listOf(
        R.string.account_reset_deleted_runs,
        R.string.account_reset_deleted_stage,
        R.string.account_reset_deleted_measurements,
        R.string.account_reset_deleted_xp,
        R.string.account_reset_deleted_streak,
        R.string.account_reset_deleted_weekly_guide,
        R.string.account_reset_deleted_goal,
        R.string.account_reset_deleted_weights,
        R.string.account_reset_deleted_notifications,
        R.string.account_reset_deleted_feedback,
    )

// 신체 정보·프로필 사진은 가입 때만 받아 온보딩에서 다시 묻지 않으므로 남긴다(FR-031, S15P31E104-615).
private val keptItems =
    listOf(
        R.string.account_reset_kept_account,
        R.string.account_reset_kept_nickname,
        R.string.account_reset_kept_avatar,
        R.string.account_reset_kept_birth_year,
        R.string.account_reset_kept_height,
        R.string.account_reset_kept_sex,
        R.string.account_reset_kept_weight,
        R.string.account_reset_kept_consent,
    )

private val finalFacts =
    listOf(R.string.account_reset_fact_undo, R.string.account_reset_fact_devices)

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
 * 1단계에서 2단계로 넘어갈 때는 시트를 다시 올리지 않고 안 내용만 바꾼다.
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
    DataResetTopRow(step = if (step == DataResetStep.FIRST_CONFIRM) 1 else 2)
    when (step) {
        DataResetStep.FIRST_CONFIRM -> {
            SheetTitle(R.string.account_reset_first_title, Modifier.padding(top = spacing.lg))
            ScrollingBody {
                ItemGroup(
                    label = R.string.account_reset_deleted_label,
                    icon = DesignR.drawable.ic_lucide_x,
                    tint = colors.cautionText,
                    background = colors.cautionSurface,
                    items = deletedItems,
                    tone = LearnRunPillTone.SURFACE_CAUTION,
                ) {
                    if (pendingCount > 0) {
                        HorizontalDivider(color = colors.cautionLip, modifier = Modifier.padding(top = spacing.md))
                        Row(
                            modifier = Modifier.padding(top = spacing.md),
                            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painter = painterResource(DesignR.drawable.ic_lucide_triangle_alert),
                                contentDescription = null,
                                tint = colors.warningText,
                                modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
                            )
                            Text(
                                text = stringResource(R.string.account_reset_pending, pendingCount),
                                style = LearnRunTheme.typography.caption,
                                color = colors.warningText,
                            )
                        }
                    }
                }
                ItemGroup(
                    label = R.string.account_reset_kept_label,
                    icon = DesignR.drawable.ic_lucide_check,
                    tint = colors.primaryText,
                    background = colors.surfaceTint,
                    items = keptItems,
                    tone = LearnRunPillTone.SURFACE,
                )
            }
            SheetButtons {
                LearnRunCautionButton(
                    text = stringResource(R.string.account_reset_continue),
                    // 진행 중에 다시 눌러도 AccountViewModel이 무시한다.
                    onClick = actions.onContinue,
                    modifier = Modifier.fillMaxWidth().testTag(AccountTestTags.RESET_CONTINUE),
                )
                LearnRunKeycapButton(
                    text = stringResource(R.string.account_cancel),
                    onClick = actions.onDismiss,
                    style = LearnRunKeycapStyle.SECONDARY,
                    modifier = Modifier.testTag(AccountTestTags.RESET_CANCEL),
                )
            }
        }

        DataResetStep.FINAL_CONFIRM -> {
            SheetTitle(R.string.account_reset_final_title, Modifier.padding(top = spacing.lg))
            ScrollingBody {
                Bullets(finalFacts, colors.cautionText, Modifier.padding(top = spacing.lg))
                AcknowledgeRow(
                    checked = acknowledged,
                    onChange = actions.onAcknowledge,
                    text = R.string.account_reset_acknowledge,
                    tag = AccountTestTags.RESET_ACKNOWLEDGE,
                )
            }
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

/**
 * 제목과 키 사이 내용. 시트가 화면보다 길어지면 이 칸만 줄여 안에서 스크롤하고, 위 단계 줄·제목과 아래 키는 늘 보인다(S15P31E104-681).
 * 시트 몸통 Column이 화면 높이를 넘지 않으므로 `weight(fill = false)`가 남은 높이까지만 차지한다.
 */
@Composable
private fun ColumnScope.ScrollingBody(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier =
            Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .testTag(AccountTestTags.RESET_BODY),
        content = content,
    )
}

/** 시트 맨 위 줄. 왼쪽에 빨간 되돌리기 키, 오른쪽에 단계 막대와 "1/2"를 둔다. 지난 단계와 지금 단계 막대를 채우고 지금 단계는 길게 그린다. */
@Composable
private fun DataResetTopRow(step: Int) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LearnRunIconTile(
            icon = DesignR.drawable.ic_lucide_rotate_ccw,
            colors = IconTileColors(colors.danger, colors.dangerLip),
            size = LearnRunTheme.sizes.controlButton,
        )
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.xxs), verticalAlignment = Alignment.CenterVertically) {
            repeat(DATA_RESET_STEPS) { index ->
                Box(
                    Modifier
                        .width(if (index + 1 == step) spacing.lg else spacing.xs)
                        .height(spacing.xs)
                        .clip(LearnRunTheme.shapes.pill)
                        .background(if (index < step) colors.cautionText else colors.cautionLip),
                )
            }
            Text(
                text = stringResource(R.string.account_reset_step, step, DATA_RESET_STEPS),
                style = LearnRunTheme.typography.labelSmall,
                color = colors.cautionText,
                modifier = Modifier.padding(start = spacing.xxs),
            )
        }
    }
}

/** 지워지는 것·남는 것 묶음. 색 면 위에 아이콘이 붙은 이름과 알약 목록을 두고, [extra]는 알약 아래 덧붙일 줄 자리다. */
@Composable
private fun ItemGroup(
    @StringRes label: Int,
    @DrawableRes icon: Int,
    tint: Color,
    background: Color,
    items: List<Int>,
    tone: LearnRunPillTone,
    extra: @Composable ColumnScope.() -> Unit = {},
) {
    val spacing = LearnRunTheme.spacing
    Column(
        modifier =
            Modifier
                .padding(top = spacing.lg)
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.iconTile)
                .background(background)
                .padding(horizontal = spacing.section, vertical = spacing.md),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
            )
            Text(text = stringResource(label), style = LearnRunTheme.typography.label, color = tint)
        }
        FlowRow(
            modifier = Modifier.padding(top = spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            items.forEach { item -> LearnRunPill(text = stringResource(item), tone = tone) }
        }
        extra()
    }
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

@Preview(name = "기록 초기화 1/2 · 작은 화면", widthDp = 320, heightDp = 568)
@Composable
private fun DataResetFirstSmallPreview() = DataResetPreview(DataResetStep.FIRST_CONFIRM, pendingCount = 3)
