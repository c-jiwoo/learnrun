package com.learnrun.feature.foundation.consent

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunSheet
import com.learnrun.core.designsystem.component.LearnRunSwitch
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.diorama.SettingsObject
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
) {
    val viewModel = viewModel { ConsentSettingsViewModel(consents, sync) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    ConsentSettingsScreen(
        state = state,
        onWithdraw = viewModel::withdraw,
        onAgree = viewModel::agree,
        onDismissMessage = viewModel::dismissMessage,
        modifier = modifier,
    )
}

@Composable
fun ConsentSettingsScreen(
    state: ConsentSettingsUiState,
    onWithdraw: (ConsentKind) -> Unit,
    onAgree: (ConsentKind) -> Unit,
    onDismissMessage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirming by rememberSaveable { mutableStateOf<ConsentKind?>(null) }
    Box(modifier.fillMaxSize().testTag(ConsentTestTags.SETTINGS_SCREEN)) {
        ConsentList(state, onAgree, onDismissMessage, onWithdraw = { confirming = it })
        confirming?.let { kind ->
            WithdrawSheet(
                onConfirm = {
                    confirming = null
                    onWithdraw(kind)
                },
                onDismiss = { confirming = null },
            )
        }
    }
}

@Composable
private fun ConsentList(
    state: ConsentSettingsUiState,
    onAgree: (ConsentKind) -> Unit,
    onDismissMessage: () -> Unit,
    onWithdraw: (ConsentKind) -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.screenHorizontal)
                .padding(top = spacing.xl, bottom = spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing.section),
    ) {
        Text(
            text = stringResource(R.string.consent_settings_title),
            style = LearnRunTheme.typography.headline,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.padding(horizontal = spacing.xs).semantics { heading() },
        )
        SettingsObject(kind = SettingsObjectKind.Shield, modifier = Modifier.align(Alignment.CenterHorizontally))
        Text(
            text = stringResource(R.string.consent_settings_description),
            style = LearnRunTheme.typography.bodySmall,
            color = LearnRunTheme.colors.textSecondary,
            modifier = Modifier.padding(horizontal = spacing.xs),
        )
        state.message?.let { message ->
            ConsentMessageBanner(message = message, onDismiss = onDismissMessage)
        }
        state.items.forEach { item ->
            ConsentItemCard(item = item, onWithdraw = { onWithdraw(item.kind) }, onAgree = { onAgree(item.kind) })
        }
    }
}

/** 철회 확인 시트. 화면 맨 위 레이어에 둔다. */
@Composable
private fun WithdrawSheet(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    BackHandler(onBack = onDismiss)
    LearnRunSheet(onDismissRequest = onDismiss) {
        Text(
            text = stringResource(R.string.consent_withdraw_confirm_title),
            style = LearnRunTheme.typography.headline,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.consent_withdraw_confirm_message),
            style = LearnRunTheme.typography.body,
            color = LearnRunTheme.colors.textStrong,
            modifier = Modifier.padding(top = spacing.sm),
        )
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
    val title = stringResource(item.kind.title())
    val switchLabel = stringResource(R.string.consent_switch_label, title)
    LearnRunCard(Modifier.fillMaxWidth().testTag(ConsentTestTags.item(item.kind))) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                Text(text = title, style = LearnRunTheme.typography.title, color = colors.textPrimary)
                Text(
                    text = stringResource(item.status.label()),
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
                    .padding(top = spacing.md)
                    .fillMaxWidth()
                    .clip(LearnRunTheme.shapes.inset)
                    .background(colors.field)
                    .padding(horizontal = spacing.section, vertical = spacing.md),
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
