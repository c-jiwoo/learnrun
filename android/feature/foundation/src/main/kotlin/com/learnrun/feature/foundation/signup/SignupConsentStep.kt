package com.learnrun.feature.foundation.signup

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.feature.foundation.R

object SignupConsentTestTags {
    const val STEP = "signup_consent"
    const val SUBMIT = "signup_consent_submit"
    const val REJECTED_DIALOG = "signup_consent_rejected"
    const val RECONSENT = "signup_consent_reconsent"
    const val CANCEL = "signup_consent_cancel"

    fun item(kind: ConsentKind) = "signup_consent_item_${kind.name}"

    fun checkbox(kind: ConsentKind) = "signup_consent_check_${kind.name}"
}

/**
 * 가입 동의 단계(T097, US5 AS1·AS2, FR-013).
 * AI 피드백 외부 전송(필수)과 학습 활용(선택)을 따로 받는다. 본문은 `GET /consent-documents`의 현재 문구를 그대로 보여 주고,
 * 그 위에 보내는 것과 보내지 않는 것(위치 좌표·이름·연락처)을 짧게 적는다.
 */
@Composable
internal fun SignupConsentStep(
    state: SignupUiState,
    viewModel: SignupViewModel,
) {
    Column(modifier = Modifier.testTag(SignupConsentTestTags.STEP), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        StepHeader(R.string.signup_consent_title, R.string.signup_consent_message, tag = "${SignupConsentTestTags.STEP}_header")
        ConsentItem(
            kind = ConsentKind.AI_FEEDBACK,
            title = R.string.signup_consent_ai_title,
            sends = R.string.signup_consent_ai_sends,
            document = state.documents.firstOrNull { it.kind == ConsentKind.AI_FEEDBACK },
            agreed = state.aiFeedbackAgreed,
            onAgreedChange = viewModel::setAiFeedbackAgreed,
        )
        ConsentItem(
            kind = ConsentKind.TRAINING,
            title = R.string.signup_consent_training_title,
            sends = R.string.signup_consent_training_sends,
            document = state.documents.firstOrNull { it.kind == ConsentKind.TRAINING },
            agreed = state.trainingAgreed,
            onAgreedChange = viewModel::setTrainingAgreed,
        )
        StepButtons(
            state = state,
            onNext = viewModel::submitConsent,
            onBack = viewModel::back,
            nextText = R.string.signup_consent_submit,
            nextTag = SignupConsentTestTags.SUBMIT,
        )
    }
    if (state.showConsentRejected) {
        ConsentRejectedDialog(onReconsent = viewModel::reconsent, onCancelSignup = viewModel::cancelSignup)
    }
}

@Composable
private fun ConsentItem(
    kind: ConsentKind,
    @StringRes title: Int,
    @StringRes sends: Int,
    document: ConsentDocument?,
    agreed: Boolean,
    onAgreedChange: (Boolean) -> Unit,
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth().testTag(SignupConsentTestTags.item(kind))) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(text = stringResource(sends), style = MaterialTheme.typography.bodyMedium)
            Text(text = stringResource(R.string.signup_consent_not_sent), style = MaterialTheme.typography.bodyMedium)
            document?.let {
                Text(
                    text = it.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .toggleable(value = agreed, enabled = document != null, role = Role.Checkbox, onValueChange = onAgreedChange)
                        .testTag(SignupConsentTestTags.checkbox(kind)),
            ) {
                Checkbox(checked = agreed, onCheckedChange = null, enabled = document != null)
                Text(text = stringResource(R.string.signup_consent_agree))
            }
        }
    }
}

/** 필수 동의 거절(US5 AS2). 바깥을 눌러 닫으면 "다시 동의"와 같게 동의 화면에 머문다. */
@Composable
private fun ConsentRejectedDialog(
    onReconsent: () -> Unit,
    onCancelSignup: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onReconsent,
        modifier = Modifier.testTag(SignupConsentTestTags.REJECTED_DIALOG),
        title = { Text(text = stringResource(R.string.signup_consent_rejected_title)) },
        text = { Text(text = stringResource(R.string.signup_consent_rejected_message)) },
        confirmButton = {
            TextButton(onClick = onReconsent, modifier = Modifier.testTag(SignupConsentTestTags.RECONSENT)) {
                Text(text = stringResource(R.string.signup_consent_reconsent))
            }
        },
        dismissButton = {
            TextButton(onClick = onCancelSignup, modifier = Modifier.testTag(SignupConsentTestTags.CANCEL)) {
                Text(text = stringResource(R.string.signup_consent_cancel))
            }
        },
    )
}
