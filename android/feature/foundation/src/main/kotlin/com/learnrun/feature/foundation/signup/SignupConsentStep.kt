package com.learnrun.feature.foundation.signup

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunCheckBox
import com.learnrun.core.designsystem.component.diorama.FirstRunScaffold
import com.learnrun.core.designsystem.component.diorama.FirstRunScene
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.feature.foundation.R
import com.learnrun.core.designsystem.R as DesignR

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
    actions: SignupActions,
    modifier: Modifier = Modifier,
) {
    FirstRunScaffold(
        scene = FirstRunScene.CONSENT,
        modifier = modifier.testTag(SignupConsentTestTags.STEP),
        topBar = { SignupTopBar(state, index = 2, onBack = actions.back) },
        bottomBar = {
            SignupNextButton(
                state = state,
                onNext = actions.submitConsent,
                text = R.string.signup_consent_submit,
                tag = SignupConsentTestTags.SUBMIT,
            )
        },
    ) {
        StepHeader(
            R.string.signup_consent_title,
            R.string.signup_consent_message,
            tag = "${SignupConsentTestTags.STEP}_header",
            modifier = Modifier.padding(horizontal = LearnRunTheme.spacing.sm),
        )
        ConsentItem(
            kind = ConsentKind.AI_FEEDBACK,
            title = R.string.signup_consent_ai_title,
            sends = R.string.signup_consent_ai_sends,
            document = state.documents.firstOrNull { it.kind == ConsentKind.AI_FEEDBACK },
            agreed = state.aiFeedbackAgreed,
            onAgreedChange = actions.setAiFeedbackAgreed,
        )
        ConsentItem(
            kind = ConsentKind.TRAINING,
            title = R.string.signup_consent_training_title,
            sends = R.string.signup_consent_training_sends,
            document = state.documents.firstOrNull { it.kind == ConsentKind.TRAINING },
            agreed = state.trainingAgreed,
            onAgreedChange = actions.setTrainingAgreed,
        )
        SignupStatus(state, onRetry = actions.retry)
    }
    if (state.showConsentRejected) {
        ConsentRejectedDialog(onReconsent = actions.reconsent, onCancelSignup = actions.cancelSignup)
    }
}

/** 동의 항목 toy 카드. 체크하면 주요 테두리를 두른다. 문구를 받기 전에는 체크할 수 없다. */
@Composable
private fun ConsentItem(
    kind: ConsentKind,
    @StringRes title: Int,
    @StringRes sends: Int,
    document: ConsentDocument?,
    agreed: Boolean,
    onAgreedChange: (Boolean) -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val enabled = document != null
    LearnRunCard(
        Modifier
            .fillMaxWidth()
            .then(
                if (agreed) {
                    Modifier.border(
                        LearnRunTheme.sizes.selectionBorder,
                        colors.primary.mid,
                        LearnRunTheme.shapes.card,
                    )
                } else {
                    Modifier
                },
            ).testTag(SignupConsentTestTags.item(kind)),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.md),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = LearnRunTheme.sizes.touchTarget)
                        .toggleable(value = agreed, enabled = enabled, role = Role.Checkbox, onValueChange = onAgreedChange)
                        .testTag(SignupConsentTestTags.checkbox(kind)),
            ) {
                LearnRunCheckBox(checked = agreed, enabled = enabled)
                Text(
                    text = stringResource(title),
                    style = LearnRunTheme.typography.title,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
            }
            ConsentNote(DesignR.drawable.ic_lucide_send, stringResource(sends), colors.surfaceTint, colors.primaryText)
            ConsentNote(DesignR.drawable.ic_lucide_lock, stringResource(R.string.signup_consent_not_sent), colors.field, colors.textStrong)
            document?.let {
                Text(text = it.text, style = LearnRunTheme.typography.caption, color = colors.textSecondary)
            }
        }
    }
}

/** 보내는 것·보내지 않는 것 한 칸. */
@Composable
private fun ConsentNote(
    @DrawableRes icon: Int,
    text: String,
    background: Color,
    tint: Color,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.inset)
                .background(background)
                .padding(LearnRunTheme.spacing.md),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
        )
        Text(text = text, style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textStrong, modifier = Modifier.weight(1f))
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
