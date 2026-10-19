package com.learnrun.feature.foundation.consent

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentStatus
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.feature.foundation.R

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
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 20.dp)
                .testTag(ConsentTestTags.SETTINGS_SCREEN),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text = stringResource(R.string.consent_settings_title), style = MaterialTheme.typography.headlineMedium)
        Text(
            text = stringResource(R.string.consent_settings_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        state.message?.let { message ->
            ConsentMessageBanner(message = message, onDismiss = onDismissMessage)
        }
        state.items.forEachIndexed { index, item ->
            if (index > 0) HorizontalDivider()
            ConsentItemRow(item = item, onWithdraw = { confirming = item.kind }, onAgree = { onAgree(item.kind) })
        }
    }
    confirming?.let { kind ->
        AlertDialog(
            onDismissRequest = { confirming = null },
            title = { Text(text = stringResource(R.string.consent_withdraw_confirm_title)) },
            text = { Text(text = stringResource(R.string.consent_withdraw_confirm_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = null
                        onWithdraw(kind)
                    },
                    modifier = Modifier.testTag(ConsentTestTags.CONFIRM_WITHDRAW),
                ) { Text(text = stringResource(R.string.consent_withdraw_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirming = null }) { Text(text = stringResource(R.string.consent_withdraw_cancel)) }
            },
        )
    }
}

@Composable
private fun ConsentItemRow(
    item: ConsentItemUi,
    onWithdraw: () -> Unit,
    onAgree: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag(ConsentTestTags.item(item.kind)),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(text = stringResource(item.kind.title()), style = MaterialTheme.typography.titleMedium)
        Text(
            text = stringResource(item.kind.summary()),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(item.status.label()),
            style = MaterialTheme.typography.labelLarge,
            color = if (item.status == ConsentStatus.GRANTED) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag(ConsentTestTags.status(item.kind)),
        )
        if (item.awaitingSync) {
            Text(
                text = stringResource(R.string.consent_awaiting_sync),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.testTag(ConsentTestTags.awaitingSync(item.kind)),
            )
        }
        if (item.canWithdraw) {
            OutlinedButton(onClick = onWithdraw, modifier = Modifier.testTag(ConsentTestTags.withdraw(item.kind))) {
                Text(text = stringResource(R.string.consent_action_withdraw))
            }
        }
        if (item.canAgree) {
            Button(onClick = onAgree, modifier = Modifier.testTag(ConsentTestTags.agree(item.kind))) {
                Text(text = stringResource(R.string.consent_action_agree))
            }
        }
    }
}

@Composable
private fun ConsentMessageBanner(
    message: ConsentMessage,
    onDismiss: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().testTag(ConsentTestTags.MESSAGE)) {
        Text(
            text =
                stringResource(
                    when (message) {
                        ConsentMessage.VERSION_CHANGED -> R.string.consent_message_version_changed
                        ConsentMessage.FAILED -> R.string.consent_message_failed
                    },
                ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        TextButton(onClick = onDismiss) { Text(text = stringResource(R.string.consent_message_dismiss)) }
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
