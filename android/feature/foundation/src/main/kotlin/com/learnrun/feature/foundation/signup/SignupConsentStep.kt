package com.learnrun.feature.foundation.signup

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunCheckBox
import com.learnrun.core.designsystem.component.LearnRunRequirementTag
import com.learnrun.core.designsystem.component.LearnRunSwitch
import com.learnrun.core.designsystem.component.ShapedPressIndication
import com.learnrun.core.designsystem.component.diorama.FirstRunScaffold
import com.learnrun.core.designsystem.component.diorama.FirstRunScene
import com.learnrun.core.designsystem.component.enterUp
import com.learnrun.core.designsystem.component.keycap
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.feature.foundation.R
import kotlinx.coroutines.delay
import com.learnrun.core.designsystem.R as DesignR

object SignupConsentTestTags {
    const val STEP = "signup_consent"
    const val SUBMIT = "signup_consent_submit"
    const val REJECTED_DIALOG = "signup_consent_rejected"
    const val RECONSENT = "signup_consent_reconsent"
    const val CANCEL = "signup_consent_cancel"
    const val TERMS = "signup_consent_terms"
    const val TRAINING_TERMS = "signup_consent_training_terms"
    const val TRAINING_HEADER = "signup_consent_training_header"

    fun item(kind: ConsentKind) = "signup_consent_item_${kind.name}"

    fun checkbox(kind: ConsentKind) = "signup_consent_check_${kind.name}"
}

/**
 * 동의 단계가 화면에 들어온 뒤 "동의하고 시작하기"가 탭을 받지 않는 시간. 이 키는 2/3 "다음"과 같은 자리라, "다음"을 빠르게 두 번 누르면
 * 두 번째 탭이 동의 화면을 보기도 전에 이 키에 들어가 필수 동의가 처리됐다(S15P31E104-611).
 * 시스템 더블탭 간격(300ms)보다 넉넉하게 잡되, 화면을 보고 누르는 사람은 느끼지 못할 만큼 짧게 둔다.
 */
internal const val CONSENT_SUBMIT_GUARD_MILLIS = 500L

// 선택 항목을 펼치면 아래 화살표를 반 바퀴 돌린다.
private const val HALF_TURN = 180f

/**
 * 가입 동의 단계(T097, US5 AS1·AS2, FR-013). 필수인 AI 피드백 외부 전송은 카드의 체크가 켜져 있을 때 아래 "동의하고 시작하기" 키로 동의하고,
 * 선택인 학습 활용은 카드 안 스위치로 따로 받는다. "전문 보기"를 누르면 `GET /consent-documents`의 현재 문구를 카드 안에 펼친다.
 */
@Composable
internal fun SignupConsentStep(
    state: SignupUiState,
    actions: SignupActions,
    modifier: Modifier = Modifier,
) {
    val stagger = LearnRunTheme.motion.staggerMillis
    var showTerms by rememberSaveable { mutableStateOf(false) }
    // 막 나타난 동안 들어온 탭은 앞 단계 연타로 보고 버린다. 키 모양은 그대로 두므로 화면에서 달라지는 건 없다.
    var acceptsSubmit by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(CONSENT_SUBMIT_GUARD_MILLIS)
        acceptsSubmit = true
    }
    FirstRunScaffold(
        scene = FirstRunScene.CONSENT,
        modifier = modifier.testTag(SignupConsentTestTags.STEP),
        topBar = { SignupTopBar(state, index = 2, onBack = actions.back) },
        bottomBar = {
            SignupNextButton(
                state = state,
                onNext = {
                    if (!acceptsSubmit) return@SignupNextButton
                    actions.submitConsent()
                },
                text = R.string.signup_consent_submit,
                tag = SignupConsentTestTags.SUBMIT,
                // 필수 항목 체크를 끄면 막는다.
                enabled = state.aiFeedbackAgreed,
            )
        },
    ) {
        ConsentHeader(showTerms = showTerms, onTerms = { showTerms = !showTerms }, modifier = Modifier.enterUp())
        RequiredItem(
            document = state.documents.firstOrNull { it.kind == ConsentKind.AI_FEEDBACK },
            agreed = state.aiFeedbackAgreed,
            onAgreedChange = actions.setAiFeedbackAgreed,
            showTerms = showTerms,
            modifier = Modifier.enterUp(delayMillis = stagger),
        )
        OptionalItem(
            document = state.documents.firstOrNull { it.kind == ConsentKind.TRAINING },
            agreed = state.trainingAgreed,
            onAgreedChange = actions.setTrainingAgreed,
            showTerms = showTerms,
            modifier = Modifier.enterUp(delayMillis = stagger * 2),
        )
        SignupStatus(state, onRetry = actions.retry)
    }
    if (state.showConsentRejected) {
        ConsentRejectedDialog(onReconsent = actions.reconsent, onCancelSignup = actions.cancelSignup)
    }
}

/** 제목과 "전문 보기"(펼친 뒤에는 "접기"). 카드보다 조금 안쪽에서 시작한다. */
@Composable
private fun ConsentHeader(
    showTerms: Boolean,
    onTerms: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LearnRunTheme.spacing
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = spacing.sm).testTag("${SignupConsentTestTags.STEP}_header"),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        // 링크의 터치 영역(48dp)이 제목 줄 높이를 늘리지 않게 제목 높이에 맞춰 겹쳐 둔다.
        Box(Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.signup_consent_title),
                style = LearnRunTheme.typography.headline,
                color = LearnRunTheme.colors.textPrimary,
                modifier = Modifier.padding(end = LearnRunTheme.sizes.touchTarget * 2).semantics { heading() },
            )
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                // 시안의 "전문 보기"는 밑줄 친 작은 글자 링크다. 누르는 영역은 LearnRunTextLink처럼 48dp를 두고 눌림은 알약 모양으로 그린다.
                val interaction = remember { MutableInteractionSource() }
                Box(
                    modifier =
                        Modifier
                            .wrapContentHeight(unbounded = true)
                            .testTag(SignupConsentTestTags.TERMS)
                            .minimumInteractiveComponentSize()
                            .clickable(interaction, indication = null, role = Role.Button, onClick = onTerms),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(if (showTerms) R.string.signup_consent_terms_close else R.string.signup_consent_terms),
                        style = LearnRunTheme.typography.labelSmall.copy(textDecoration = TextDecoration.Underline),
                        color = LearnRunTheme.colors.primaryText,
                        // 시안은 링크를 제목 줄 아래쪽에 맞춘다.
                        modifier = Modifier.padding(top = spacing.sm),
                    )
                    ShapedPressIndication(interaction, LearnRunTheme.shapes.pill)
                }
            }
        }
    }
}

/**
 * 필수 항목 카드. 앞의 체크 키는 켠 채로 시작하고 눌러서 끌 수 있다. 끄면 아래 "동의하고 시작하기"가 막힌다.
 * 보내는 것을 한 칸에 가로로 꽉 채워 적는다.
 */
@Composable
private fun RequiredItem(
    document: ConsentDocument?,
    agreed: Boolean,
    onAgreedChange: (Boolean) -> Unit,
    showTerms: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val kind = ConsentKind.AI_FEEDBACK
    // 시안의 필수 카드는 고른 상태처럼 보라 lip을 단다. 나머지는 LearnRunCard와 같은 모양이다.
    val shape = LearnRunTheme.shapes.card
    Column(
        modifier
            .fillMaxWidth()
            .testTag(SignupConsentTestTags.item(kind))
            .keycap(shape, colors.focusLip, LearnRunTheme.elevation.card)
            .clip(shape)
            .background(colors.surface)
            .padding(spacing.lg),
    ) {
        // 눌림 물결은 둥근 칸 안에만 그린다. 앞 체크 키의 lip·그림자는 자르지 않도록 겹 칸만 자른다(S15P31E104-670).
        val interaction = remember { MutableInteractionSource() }
        Box(
            Modifier
                .fillMaxWidth()
                .toggleable(
                    value = agreed,
                    interactionSource = interaction,
                    indication = null,
                    enabled = document != null,
                    role = Role.Checkbox,
                    onValueChange = onAgreedChange,
                ).testTag(SignupConsentTestTags.checkbox(kind)),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.md),
                modifier = Modifier.fillMaxWidth(),
            ) {
                LearnRunCheckBox(checked = agreed)
                Text(
                    text = stringResource(R.string.signup_consent_ai_title),
                    style = LearnRunTheme.typography.title,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                LearnRunRequirementTag(text = stringResource(R.string.signup_consent_required), required = true)
            }
            ShapedPressIndication(interaction, LearnRunTheme.shapes.inset)
        }
        Spacer(Modifier.height(spacing.md))
        DataBox(
            title = R.string.signup_consent_sends_label,
            body = R.string.signup_consent_ai_sends,
            modifier = Modifier.fillMaxWidth(),
        )
        // 칸 아래 lip(3dp)이 레이아웃 밖에 그려지므로 그만큼 더 띄운다.
        Spacer(Modifier.height(spacing.md))
        Text(text = stringResource(R.string.signup_consent_ai_note), style = LearnRunTheme.typography.caption, color = colors.textSecondary)
        DocumentText(document, showTerms)
    }
}

/**
 * 선택 항목 카드. 스위치로 동의하고, 목적·항목·보관은 평소에 접어 두었다가 제목 줄을 누르면 표처럼 펼친다.
 * 스위치는 제목 줄 누르기와 따로 켜고 끈다. 펼친 전문을 누르거나 스크롤해도 접히지 않게 펼치기는 제목 줄에만 둔다.
 */
@Composable
private fun OptionalItem(
    document: ConsentDocument?,
    agreed: Boolean,
    onAgreedChange: (Boolean) -> Unit,
    showTerms: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val kind = ConsentKind.TRAINING
    var expanded by rememberSaveable { mutableStateOf(false) }
    val rotation by animateFloatAsState(if (expanded) HALF_TURN else 0f, LearnRunTheme.motion.medium.tween(), label = "chevron")
    val stateText = stringResource(if (expanded) R.string.signup_consent_expanded else R.string.signup_consent_collapsed)
    LearnRunCard(modifier.fillMaxWidth().testTag(SignupConsentTestTags.item(kind)), contentPadding = PaddingValues(spacing.lg)) {
        // 스위치와 펼치기 영역을 형제로 둬 스크린리더에서 스위치 토글과 펼치기가 따로 잡히게 한다.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
            modifier = Modifier.fillMaxWidth(),
        ) {
            LearnRunSwitch(
                checked = agreed,
                onCheckedChange = onAgreedChange,
                enabled = document != null,
                modifier = Modifier.testTag(SignupConsentTestTags.checkbox(kind)),
            )
            // 눌림 물결은 둥근 칸 안에만 그린다. 글자가 칸 끝에 붙어 있어 겹 칸만 자른다(S15P31E104-670).
            val interaction = remember { MutableInteractionSource() }
            Box(
                Modifier
                    .weight(1f)
                    .clickable(interaction, indication = null, role = Role.Button) { expanded = !expanded }
                    .semantics {
                        stateDescription = stateText
                        if (expanded) {
                            collapse { true.also { expanded = false } }
                        } else {
                            expand { true.also { expanded = true } }
                        }
                    }.testTag(SignupConsentTestTags.TRAINING_HEADER),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.md),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.signup_consent_training_title),
                        style = LearnRunTheme.typography.title,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    LearnRunRequirementTag(text = stringResource(R.string.signup_consent_optional), required = false)
                    Icon(
                        painter = painterResource(DesignR.drawable.ic_lucide_chevron_down),
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(LearnRunTheme.sizes.iconSmall).rotate(rotation),
                    )
                }
                ShapedPressIndication(interaction, LearnRunTheme.shapes.inset)
            }
        }
        AnimatedVisibility(visible = expanded) {
            OptionalTerms(Modifier.padding(top = spacing.sm).testTag(SignupConsentTestTags.TRAINING_TERMS))
        }
        DocumentText(document, showTerms)
    }
}

/** 선택 항목의 목적·항목·보관 세 줄. */
@Composable
private fun OptionalTerms(modifier: Modifier = Modifier) {
    val colors = LearnRunTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
        TermRow(R.string.signup_consent_purpose_label, stringResource(R.string.signup_consent_purpose))
        val sensitive = stringResource(R.string.signup_consent_sensitive)
        val items = stringResource(R.string.signup_consent_items)
        TermRow(R.string.signup_consent_items_label) {
            Text(
                text =
                    buildAnnotatedString {
                        append(items)
                        append(' ')
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = colors.accentText)) { append(sensitive) }
                    },
                style = LearnRunTheme.typography.caption,
                color = colors.textPrimary,
            )
        }
        TermRow(R.string.signup_consent_keep_label, stringResource(R.string.signup_consent_keep))
    }
}

@Composable
private fun TermRow(
    @StringRes label: Int,
    value: String,
) {
    TermRow(label) {
        Text(text = value, style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textPrimary)
    }
}

@Composable
private fun TermRow(
    @StringRes label: Int,
    value: @Composable () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs)) {
        Text(
            text = stringResource(label),
            style = LearnRunTheme.typography.labelSmall,
            color = LearnRunTheme.colors.textSecondary,
            modifier = Modifier.width(LearnRunTheme.sizes.touchTarget),
        )
        value()
    }
}

/** 필수 항목의 보내는 것 칸. 머리 줄에 아이콘과 이름, 아래에 항목을 줄마다 적는다. */
@Composable
private fun DataBox(
    @StringRes title: Int,
    @StringRes body: Int,
    modifier: Modifier = Modifier,
) {
    val spacing = LearnRunTheme.spacing
    val titleColor = LearnRunTheme.colors.primaryText
    Column(
        modifier =
            modifier
                .keycap(LearnRunTheme.shapes.inset, LearnRunTheme.colors.cardLip, LearnRunTheme.elevation.iconKey)
                .clip(LearnRunTheme.shapes.inset)
                .background(LearnRunTheme.colors.surfaceTint)
                .padding(start = spacing.md, end = spacing.md, top = spacing.md, bottom = spacing.xs),
        verticalArrangement = Arrangement.spacedBy(spacing.xxs),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = painterResource(DesignR.drawable.ic_lucide_send),
                contentDescription = null,
                tint = titleColor,
                modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
            )
            Text(text = stringResource(title), style = LearnRunTheme.typography.labelSmall, color = titleColor)
        }
        // 항목을 줄마다 적으므로 줄 간격을 조금 넓힌다.
        Text(
            text = stringResource(body),
            style = LearnRunTheme.typography.caption.copy(lineHeight = LearnRunTheme.typography.bodySmall.lineHeight),
            color = LearnRunTheme.colors.textStrong,
        )
    }
}

/** "전문 보기"로 펼치는 동의 문구 원문. 문구를 받기 전에는 아무것도 없다. */
@Composable
private fun DocumentText(
    document: ConsentDocument?,
    visible: Boolean,
) {
    AnimatedVisibility(visible = visible && document != null) {
        Text(
            text = document?.text.orEmpty(),
            style = LearnRunTheme.typography.caption,
            color = LearnRunTheme.colors.textSecondary,
            // 문구가 짧아도 칩처럼 보이지 않게 카드 폭을 채운 원문 상자로 둔다.
            modifier =
                Modifier
                    .padding(top = LearnRunTheme.spacing.md)
                    .fillMaxWidth()
                    .clip(LearnRunTheme.shapes.inset)
                    .background(LearnRunTheme.colors.field)
                    .padding(LearnRunTheme.spacing.md),
        )
    }
}

/** 필수 동의 거절(US5 AS2). 서버가 동의 없이 거절했을 때 보인다. 바깥을 눌러 닫으면 "다시 동의"와 같게 동의 화면에 머문다. */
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

@Preview(name = "동의 · 선택 끔", widthDp = 390, heightDp = 844)
@Composable
private fun SignupConsentStepPreview() {
    LearnRunTheme {
        SignupConsentStep(
            SignupUiState(
                step = SignupStep.CONSENT,
                documents =
                    listOf(
                        ConsentDocument(ConsentKind.AI_FEEDBACK, "v1", "AI 피드백 고지 본문", requiredForSignup = true),
                        ConsentDocument(ConsentKind.TRAINING, "v1", "학습 활용 고지 본문", requiredForSignup = false),
                    ),
            ),
            SignupActions(),
        )
    }
}
