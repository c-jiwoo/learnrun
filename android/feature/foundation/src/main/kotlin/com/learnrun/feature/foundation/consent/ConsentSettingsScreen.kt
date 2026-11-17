package com.learnrun.feature.foundation.consent

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunPill
import com.learnrun.core.designsystem.component.LearnRunSettingsPage
import com.learnrun.core.designsystem.component.LearnRunSheet
import com.learnrun.core.designsystem.component.LearnRunSwitch
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.diorama.SettingsObjectKind
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentStatus
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.feature.foundation.R
import com.learnrun.core.designsystem.R as DesignR

object ConsentTestTags {
    const val SETTINGS_SCREEN = "consent_settings"
    const val CONFIRM_WITHDRAW = "consent_confirm_withdraw"
    const val MESSAGE = "consent_message"
    const val RECONSENT_SCREEN = "reconsent_screen"
    const val RECONSENT_CHECKING = "reconsent_checking"

    fun item(kind: ConsentKind) = "consent_item_${kind.name}"

    fun status(kind: ConsentKind) = "consent_status_${kind.name}"

    fun awaitingSync(kind: ConsentKind) = "consent_awaiting_${kind.name}"

    fun withdraw(kind: ConsentKind) = "consent_withdraw_${kind.name}"

    fun agree(kind: ConsentKind) = "consent_agree_${kind.name}"

    fun reconsentAgree(kind: ConsentKind) = "reconsent_agree_${kind.name}"

    fun reconsentDecline(kind: ConsentKind) = "reconsent_decline_${kind.name}"
}

/** app NavHost의 설정 "개인정보·동의" route가 그린다. port 구현은 app의 Hilt 그래프가 넘긴다. */
@Composable
fun ConsentSettingsRoute(
    consents: ConsentRepository,
    sync: SyncCoordinator,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    val viewModel = viewModel { ConsentSettingsViewModel(consents, sync) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    ConsentSettingsScreen(
        state = state,
        onWithdraw = viewModel::withdraw,
        onAgree = viewModel::agree,
        onDismissMessage = viewModel::dismissMessage,
        modifier = modifier,
        onBack = onBack,
    )
}

/**
 * 설정 > 개인정보·동의 > 동의 관리(FR-016, 디자인 188). 항목마다 지금 동의 상태 스위치와 보내는 것을 보여 준다. 철회하면 달라지는 것은 철회 확인 창에서 알린다.
 * [onOpenHistory]가 있으면 맨 아래에 동의·철회 기록 보기 링크를 둔다.
 */
@Composable
fun ConsentSettingsScreen(
    state: ConsentSettingsUiState,
    onWithdraw: (ConsentKind) -> Unit,
    onAgree: (ConsentKind) -> Unit,
    onDismissMessage: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onOpenHistory: (() -> Unit)? = null,
) {
    var confirming by rememberSaveable { mutableStateOf<ConsentKind?>(null) }
    // 닫히는 동안에도 시트가 고른 항목을 쓰도록 마지막 값을 둔다.
    var lastConfirming by rememberSaveable { mutableStateOf<ConsentKind?>(null) }
    LearnRunSettingsPage(
        title = stringResource(R.string.consent_settings_title),
        onBack = onBack,
        backContentDescription = stringResource(R.string.profile_back),
        modifier = modifier.testTag(ConsentTestTags.SETTINGS_SCREEN),
        headerObject = SettingsObjectKind.Shield,
        overlay = {
            WithdrawSheet(
                visible = confirming != null,
                kind = lastConfirming,
                onConfirm = {
                    confirming = null
                    lastConfirming?.let(onWithdraw)
                },
                onDismiss = { confirming = null },
            )
        },
    ) {
        state.message?.let { message ->
            ConsentMessageBanner(message = message, onDismiss = onDismissMessage)
        }
        state.items.forEach { item ->
            ConsentItemCard(
                item = item,
                onWithdraw = {
                    confirming = item.kind
                    lastConfirming = item.kind
                },
                onAgree = { onAgree(item.kind) },
            )
        }
        if (onOpenHistory != null) {
            HistoryLink(onOpenHistory)
        }
    }
}

@Composable
private fun HistoryLink(onClick: () -> Unit) {
    val colors = LearnRunTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                // 글자가 가운데에 있어 알약 모양으로 잘라도 내용이 잘리지 않는다. 눌림 물결을 그 안에만 그린다(S15P31E104-670).
                .clip(LearnRunTheme.shapes.pill)
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = LearnRunTheme.sizes.roundButton),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = stringResource(R.string.consent_settings_history), style = LearnRunTheme.typography.label, color = colors.primaryText)
        Icon(
            painter = painterResource(DesignR.drawable.ic_lucide_chevron_right),
            contentDescription = null,
            tint = colors.primaryText,
            modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
        )
    }
}

/** 철회 확인 시트. 화면 맨 위 레이어에 둔다. */
@Composable
private fun WithdrawSheet(
    visible: Boolean,
    kind: ConsentKind?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    if (visible) BackHandler(onBack = onDismiss)
    LearnRunSheet(visible = visible, onDismissRequest = onDismiss) {
        Text(
            text = stringResource(R.string.consent_withdraw_confirm_title),
            style = LearnRunTheme.typography.headline,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.semantics { heading() },
        )
        if (kind != null) {
            Text(
                text = stringResource(kind.withdrawMessage()),
                style = LearnRunTheme.typography.body,
                color = LearnRunTheme.colors.textStrong,
                modifier = Modifier.padding(top = spacing.sm),
            )
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = spacing.xl),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            LearnRunKeycapButton(
                text = stringResource(R.string.consent_withdraw_confirm),
                onClick = onConfirm,
                style = LearnRunKeycapStyle.DANGER,
                modifier = Modifier.testTag(ConsentTestTags.CONFIRM_WITHDRAW),
            )
            LearnRunKeycapButton(
                text = stringResource(R.string.consent_withdraw_cancel),
                onClick = onDismiss,
                style = LearnRunKeycapStyle.SECONDARY,
            )
        }
    }
}

/**
 * 동의 항목 카드. 스위치는 지금 동의 상태다. 켜져 있으면 눌러 철회를, 꺼져 있으면 눌러 동의를 한다.
 * 문구가 바뀌어 재동의가 필요한 항목은 스위치를 켠 채로 두고 아래에 동의 키를 따로 보인다.
 */
@Composable
private fun ConsentItemCard(
    item: ConsentItemUi,
    onWithdraw: () -> Unit,
    onAgree: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val title = stringResource(item.kind.settingsTitle())
    val switchLabel = stringResource(R.string.consent_switch_label, title)
    LearnRunCard(Modifier.fillMaxWidth().testTag(ConsentTestTags.item(item.kind)), contentPadding = PaddingValues(spacing.lg)) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                    Text(text = title, style = LearnRunTheme.typography.title, color = colors.textPrimary)
                    LearnRunPill(text = stringResource(item.kind.requirement()), small = true)
                }
                Text(
                    text = item.statusText(),
                    style = LearnRunTheme.typography.labelSmall,
                    color =
                        when (item.status) {
                            ConsentStatus.GRANTED -> colors.successText
                            ConsentStatus.RECONSENT_REQUIRED -> colors.cautionText
                            else -> colors.textSecondary
                        },
                    modifier = Modifier.testTag(ConsentTestTags.status(item.kind)),
                )
            }
            val switchModifier = Modifier.semantics { contentDescription = switchLabel }
            when {
                item.canWithdraw -> {
                    LearnRunSwitch(
                        checked = true,
                        onCheckedChange = { onWithdraw() },
                        modifier = switchModifier.testTag(ConsentTestTags.withdraw(item.kind)),
                    )
                }

                item.canAgree -> {
                    LearnRunSwitch(
                        checked = false,
                        onCheckedChange = { onAgree() },
                        modifier = switchModifier.testTag(ConsentTestTags.agree(item.kind)),
                    )
                }

                else -> {
                    LearnRunSwitch(
                        checked = item.status == ConsentStatus.GRANTED,
                        onCheckedChange = null,
                        enabled = false,
                        modifier = switchModifier,
                    )
                }
            }
        }
        Text(
            text = stringResource(item.kind.summary()),
            style = LearnRunTheme.typography.bodySmall,
            color = colors.textStrong,
            modifier =
                Modifier
                    // 스위치 터치 영역(48)이 윗줄 높이를 정해서 따로 띄우지 않아도 시안 간격이 된다.
                    .fillMaxWidth()
                    .clip(LearnRunTheme.shapes.inset)
                    .background(colors.field)
                    .padding(horizontal = spacing.section, vertical = spacing.section),
        )
        if (item.awaitingSync) {
            Text(
                text = stringResource(R.string.consent_awaiting_sync),
                style = LearnRunTheme.typography.caption,
                color = colors.warningText,
                modifier = Modifier.padding(top = spacing.sm).testTag(ConsentTestTags.awaitingSync(item.kind)),
            )
        }
        // 재동의가 필요하면 철회(스위치)와 동의를 둘 다 고를 수 있다.
        if (item.canWithdraw && item.canAgree) {
            LearnRunKeycapButton(
                text = stringResource(R.string.consent_action_agree),
                onClick = onAgree,
                style = LearnRunKeycapStyle.PRIMARY,
                modifier = Modifier.padding(top = spacing.md).testTag(ConsentTestTags.agree(item.kind)),
            )
        }
    }
}

@Composable
private fun ConsentMessageBanner(
    message: ConsentMessage,
    onDismiss: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.inset)
                .background(colors.warningBackground)
                .padding(start = spacing.section, end = spacing.xs)
                .testTag(ConsentTestTags.MESSAGE),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(DesignR.drawable.ic_lucide_info),
            contentDescription = null,
            tint = colors.warningText,
            modifier = Modifier.size(LearnRunTheme.sizes.icon),
        )
        Box(Modifier.weight(1f).padding(vertical = spacing.md)) {
            Text(
                text =
                    stringResource(
                        when (message) {
                            ConsentMessage.VERSION_CHANGED -> R.string.consent_message_version_changed
                            ConsentMessage.FAILED -> R.string.consent_message_failed
                        },
                    ),
                style = LearnRunTheme.typography.bodySmall,
                color = colors.warningText,
            )
        }
        LearnRunTextLink(text = stringResource(R.string.consent_message_dismiss), onClick = onDismiss, color = colors.warningText)
    }
}

@StringRes
internal fun ConsentKind.title(): Int =
    when (this) {
        ConsentKind.AI_FEEDBACK -> R.string.consent_kind_ai_feedback
        ConsentKind.TRAINING -> R.string.consent_kind_training
    }

// 설정 화면의 짧은 항목 이름. 가입·재동의 화면은 법적 이름(title)을 쓴다.
@StringRes
private fun ConsentKind.settingsTitle(): Int =
    when (this) {
        ConsentKind.AI_FEEDBACK -> R.string.consent_settings_kind_ai_feedback
        ConsentKind.TRAINING -> R.string.consent_settings_kind_training
    }

@StringRes
private fun ConsentKind.requirement(): Int =
    when (this) {
        ConsentKind.AI_FEEDBACK -> R.string.consent_settings_required
        ConsentKind.TRAINING -> R.string.consent_settings_optional
    }

// 철회 확인 창 본문. 철회하면 무엇이 달라지는지 동의마다 다르게 쓴다.
@StringRes
private fun ConsentKind.withdrawMessage(): Int =
    when (this) {
        ConsentKind.AI_FEEDBACK -> R.string.consent_withdraw_confirm_message_ai_feedback
        ConsentKind.TRAINING -> R.string.consent_withdraw_confirm_message_training
    }

@Composable
private fun ConsentItemUi.statusText(): String {
    // 동의한 날을 아직 화면 상태로 받지 못하면 날짜 없이 상태만 적는다.
    val date = agreedOn?.takeIf { status == ConsentStatus.GRANTED } ?: return stringResource(status.label())
    return stringResource(R.string.consent_status_granted_on, date.monthValue, date.dayOfMonth)
}

@StringRes
private fun ConsentKind.summary(): Int =
    when (this) {
        ConsentKind.AI_FEEDBACK -> R.string.consent_kind_ai_feedback_summary
        ConsentKind.TRAINING -> R.string.consent_kind_training_summary
    }

@StringRes
private fun ConsentStatus.label(): Int =
    when (this) {
        ConsentStatus.GRANTED -> R.string.consent_status_granted
        ConsentStatus.WITHDRAWN -> R.string.consent_status_withdrawn
        ConsentStatus.NOT_GRANTED -> R.string.consent_status_not_granted
        ConsentStatus.RECONSENT_REQUIRED -> R.string.consent_status_reconsent_required
    }
