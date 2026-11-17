package com.learnrun.feature.foundation.account

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunAlertDialog
import com.learnrun.core.designsystem.component.LearnRunAvatar
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunCautionButton
import com.learnrun.core.designsystem.component.LearnRunCheckBox
import com.learnrun.core.designsystem.component.LearnRunChoiceChip
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunNumberWheelModalSheet
import com.learnrun.core.designsystem.component.LearnRunPill
import com.learnrun.core.designsystem.component.LearnRunPillTone
import com.learnrun.core.designsystem.component.LearnRunSettingsCard
import com.learnrun.core.designsystem.component.LearnRunSettingsPage
import com.learnrun.core.designsystem.component.LearnRunSettingsRow
import com.learnrun.core.designsystem.component.LearnRunSheet
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.diorama.SettingsKey
import com.learnrun.core.designsystem.component.diorama.SettingsKeyTone
import com.learnrun.core.designsystem.component.diorama.SettingsObject
import com.learnrun.core.designsystem.component.diorama.SettingsObjectKind
import com.learnrun.core.designsystem.component.floating
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.input.TextInputFilter
import com.learnrun.core.domain.model.Sex
import com.learnrun.core.domain.model.User
import com.learnrun.core.domain.port.UnsyncedPolicy
import com.learnrun.feature.foundation.R
import com.learnrun.feature.foundation.signup.BodyError
import com.learnrun.feature.foundation.signup.BodyWheel
import com.learnrun.feature.foundation.signup.NicknameCheck
import com.learnrun.feature.foundation.signup.NicknameLine
import com.learnrun.feature.foundation.signup.NicknameLineText
import com.learnrun.feature.foundation.signup.formatBodyNumber
import com.learnrun.feature.foundation.signup.nicknameErrorText
import com.learnrun.feature.foundation.signup.nicknameFilter
import com.learnrun.feature.foundation.signup.nicknameLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.learnrun.core.designsystem.R as DesignR

object AccountTestTags {
    const val NICKNAME_FIELD = "account_nickname_field"
    const val NICKNAME_SAVE = "account_nickname_save"
    const val NICKNAME_SAVED = "account_nickname_saved"
    const val NICKNAME_STATUS = "account_nickname_status"
    const val HEIGHT_FIELD = "account_height_field"
    const val WEIGHT_FIELD = "account_weight_field"
    const val AVATAR = "account_avatar"
    const val AVATAR_PICK = "account_avatar_pick"
    const val AVATAR_DELETE = "account_avatar_delete"
    const val BODY_SAVE = "account_body_save"
    const val BODY_SAVED = "account_body_saved"

    fun sex(sex: Sex) = "account_sex_${sex.name}"

    const val LOGOUT = "account_logout"
    const val UPLOAD_FIRST = "account_logout_upload_first"
    const val KEEP_LOCAL = "account_logout_keep_local"
    const val DELETE = "account_delete"
    const val DELETE_CONTINUE = "account_delete_continue"
    const val LOGOUT_ONLY = "account_delete_logout_only"
    const val DELETE_ACKNOWLEDGE = "account_delete_acknowledge"
    const val DELETE_CONFIRM = "account_delete_confirm"
    const val RESET = "account_reset"
    const val RESET_CONTINUE = "account_reset_continue"
    const val RESET_ACKNOWLEDGE = "account_reset_acknowledge"
    const val RESET_CONFIRM = "account_reset_confirm"
}

// 계정 삭제 확인은 두 단계다(FR-004).
private const val DELETION_STEPS = 2

private val deletionFacts =
    listOf(R.string.account_delete_fact_data, R.string.account_delete_fact_login, R.string.account_delete_fact_purge)

/**
 * 설정 > 프로필(FR-002·FR-004·FR-030, 디자인 177~180). 닉네임·개인 정보(체중·키·성별)·로그인 계정과 로그아웃·기록 초기화·계정 삭제를 한 화면에 둔다.
 * 닉네임은 키보드 완료나 "저장"으로 저장한다. 로그아웃·기록 초기화·계정 삭제 확인은 이 화면 위 시트로 올린다.
 * 기록 초기화를 마치면 [onDataReset]을 한 번 부른다. app이 온보딩 첫 화면으로 보낸다.
 * 닉네임·단계·체중은 [AccountViewModel]이 받은 계정 값이다. 값이 없으면(측정 전 단계, 체중 기록 없음) 그 자리를 비운다.
 * 체중은 2026-11-06에 기록 탭으로 옮겼다가 019 FR-018로 다시 둔다. 저장하면 011 체중 기록에 한 건이 남는다.
 * 개인 정보는 카드 아래 "저장"을 눌러야 저장한다.
 */
@Composable
fun ProfileScreen(
    viewModel: AccountViewModel,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onDataReset: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.dataResetCompleted) {
        if (state.dataResetCompleted) {
            viewModel.onDataResetHandled()
            onDataReset()
        }
    }
    LearnRunSettingsPage(
        title = stringResource(R.string.profile_title),
        onBack = onBack,
        backContentDescription = stringResource(R.string.profile_back),
        modifier = modifier,
        overlay = {
            AvatarSheet(state, viewModel)
            LogoutSheets(state, viewModel)
            DataResetSheets(state, viewModel)
            DeletionSheets(state, viewModel)
        },
    ) {
        AvatarHeader(
            nickname = state.nickname,
            stage = state.account.stage,
            image = state.avatar,
            enabled = !state.avatarBusy,
            onClick = viewModel::openAvatarMenu,
        )
        NicknameCard(state, viewModel)
        BodyCard(state, viewModel)
        LearnRunSettingsCard {
            // 로그인은 Google만 지원한다. 이메일은 앱에 저장하지 않아 제공자만 적는다.
            LearnRunSettingsRow(
                title = stringResource(R.string.profile_login_account),
                trailing = {
                    Text(
                        text = stringResource(R.string.profile_login_provider_google),
                        style = LearnRunTheme.typography.bodySmall,
                        color = LearnRunTheme.colors.textSecondary,
                    )
                },
            )
            ActionRow(
                text = R.string.account_logout_button,
                icon = DesignR.drawable.ic_lucide_log_out,
                color = LearnRunTheme.colors.textPrimary,
                iconTint = LearnRunTheme.colors.textSecondary,
                enabled = !state.busy,
                onClick = viewModel::requestLogout,
                tag = AccountTestTags.LOGOUT,
            )
            ActionRow(
                text = R.string.account_reset_button,
                icon = DesignR.drawable.ic_lucide_rotate_ccw,
                color = LearnRunTheme.colors.textPrimary,
                iconTint = LearnRunTheme.colors.cautionText,
                enabled = !state.busy,
                onClick = viewModel::startDataReset,
                tag = AccountTestTags.RESET,
            )
            ActionRow(
                text = R.string.account_delete_button,
                icon = DesignR.drawable.ic_lucide_trash,
                color = LearnRunTheme.colors.cautionText,
                iconTint = LearnRunTheme.colors.cautionText,
                enabled = !state.busy,
                onClick = viewModel::startDeletion,
                tag = AccountTestTags.DELETE,
            )
        }
    }
    ProblemDialog(state.problem.takeIf { state.logoutDialog == null }, onDismiss = viewModel::dismissProblem)
    AvatarProblemDialog(state.avatarProblem, onDismiss = viewModel::dismissAvatarProblem)
}

/**
 * 머리 소품 자리의 아바타 키캡. 단계가 있으면 오른쪽 위에 지형·단계 알약을 붙이고 아래에 바닥 그림자를 깐다.
 * 프로필 사진이 있으면 사진을 보이고, 누르면 사진 고르기·지우기 시트를 연다(019 FR-019).
 */
@Composable
private fun AvatarHeader(
    nickname: String,
    stage: Int?,
    image: AvatarImage?,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val sizes = LearnRunTheme.sizes
    val spacing = LearnRunTheme.spacing
    // 머리 소품 칸 높이에서 카드 사이 간격을 빼 다른 설정 화면과 카드 시작 높이를 맞춘다.
    Box(Modifier.fillMaxWidth().height(sizes.settingsHeader - spacing.xl), contentAlignment = Alignment.Center) {
        // 시안은 아바타가 칸 가운데보다 조금 위, 조금 오른쪽에 있다(다른 설정 화면 머리 소품과 같은 쪽).
        Column(Modifier.padding(bottom = spacing.xxl).offset(x = spacing.xxs), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.floating()) {
                val bitmap = remember(image) { image?.let { BitmapFactory.decodeByteArray(it.bytes, 0, it.bytes.size)?.asImageBitmap() } }
                LearnRunAvatar(
                    initial = nickname.take(1),
                    image = bitmap,
                    onClick = onClick.takeIf { enabled },
                    onClickLabel = stringResource(R.string.profile_avatar_change),
                    modifier = Modifier.padding(top = spacing.lg).testTag(AccountTestTags.AVATAR),
                )
                if (stage != null) {
                    LearnRunPill(
                        text = stringResource(R.string.profile_place, LearnRunTheme.zones.forStage(stage).name, stage),
                        tone = LearnRunPillTone.INVERSE,
                        modifier = Modifier.offset(x = sizes.avatar),
                    )
                }
            }
            Box(
                Modifier
                    .padding(top = spacing.sm)
                    .width(sizes.avatar + spacing.lg)
                    .height(spacing.section)
                    .clip(LearnRunTheme.shapes.circle)
                    .background(LearnRunTheme.colors.line),
            )
        }
    }
}

@Composable
private fun NicknameCard(
    state: AccountUiState,
    viewModel: AccountViewModel,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    // 계정에 저장된 닉네임과 다를 때만 저장 링크를 보인다.
    val dirty = state.nickname != state.account.nickname.orEmpty() && !state.nicknameSaved
    ProfileFieldCard(
        label = stringResource(R.string.signup_nickname_label),
        trailing =
            if (dirty) {
                {
                    LearnRunTextLink(
                        text = stringResource(R.string.account_nickname_save),
                        onClick = viewModel::saveNickname,
                        enabled = !state.busy,
                        modifier = Modifier.height(LearnRunTheme.sizes.icon).testTag(AccountTestTags.NICKNAME_SAVE),
                    )
                }
            } else {
                null
            },
    ) {
        val errorText = state.nicknameError?.let { stringResource(nicknameErrorText(it)) }
        val filter = remember(viewModel) { nicknameFilter(viewModel::onNicknameCharsRejected) }
        InsetField(
            value = state.nickname,
            onValueChange = viewModel::onNicknameChange,
            suffix =
                stringResource(
                    R.string.account_nickname_count,
                    state.nickname.codePointCount(0, state.nickname.length),
                    User.NICKNAME_LENGTH.last,
                ),
            isError = state.nicknameError != null || state.nicknameCheck == NicknameCheck.TAKEN,
            inputFilter = filter,
            onDone = viewModel::saveNickname,
            modifier =
                Modifier
                    .testTag(AccountTestTags.NICKNAME_FIELD)
                    .semantics { if (errorText != null) error(errorText) },
        )
        val line =
            if (state.nicknameError == null && state.nicknameSaved) {
                NicknameLine(R.string.account_nickname_saved, colors.successText, AccountTestTags.NICKNAME_SAVED)
            } else {
                nicknameLine(
                    error = state.nicknameError,
                    check = state.nicknameCheck,
                    charsetHint = state.nicknameCharsetHint,
                    help = R.string.account_nickname_help,
                    statusTag = AccountTestTags.NICKNAME_STATUS,
                )
            }
        NicknameLineText(line, Modifier.padding(top = spacing.sm))
    }
}

/**
 * 개인 정보(체중·키·성별, 001 FR-005a와 같은 칸). 저장된 값과 다른 칸이 있을 때만 "저장"이 켜지고, 바뀐 칸만 저장한다.
 * 체중은 프로필 현재 체중을 보여 주고, 바꿔 저장하면 011 체중 기록에 한 건을 남긴다(019 FR-018). 체중 기록은 지울 수 없어 비우는 칸은 없다.
 */
@Composable
private fun BodyCard(
    state: AccountUiState,
    viewModel: AccountViewModel,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val dirty = state.body != state.account.bodyForm()
    // 체중·키는 직접 치지 않고 휠로만 고른다(019 FR-004). 가입과 같은 시트다.
    var picking by rememberSaveable { mutableStateOf<BodyWheel?>(null) }
    picking?.let { wheel ->
        val current = if (wheel == BodyWheel.WEIGHT) state.body.weightKg else state.body.heightCm
        // 키는 "비우기"로 지울 수 있다(001 FR-005a). 체중 기록은 지울 수 없어(019 FR-018) 체중 시트에는 두지 않는다.
        LearnRunNumberWheelModalSheet(
            title = stringResource(wheel.title),
            value = current.toDoubleOrNull() ?: wheel.start,
            min = wheel.min,
            max = wheel.max,
            unit = stringResource(wheel.unit),
            onConfirm = { value ->
                if (wheel == BodyWheel.WEIGHT) {
                    viewModel.onWeightChange(formatBodyNumber(value))
                } else {
                    viewModel.onHeightChange(formatBodyNumber(value))
                }
                picking = null
            },
            onDismissRequest = { picking = null },
            onClear =
                if (wheel == BodyWheel.HEIGHT && current.isNotEmpty()) {
                    {
                        viewModel.onHeightChange("")
                        picking = null
                    }
                } else {
                    null
                },
        )
    }
    ProfileFieldCard(label = stringResource(R.string.profile_body_title), trailing = null) {
        Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
            BodyPickerField(
                label = R.string.profile_weight,
                value = state.body.weightKg,
                onClick = { picking = BodyWheel.WEIGHT },
                suffix = R.string.profile_weight_unit,
                isError = BodyError.WEIGHT in state.bodyErrors,
                tag = AccountTestTags.WEIGHT_FIELD,
                modifier = Modifier.fillMaxWidth(),
            )
            if (BodyError.WEIGHT in state.bodyErrors) BodyMessage(R.string.signup_body_weight_error, colors.cautionText)
            BodyPickerField(
                label = R.string.profile_height,
                value = state.body.heightCm,
                onClick = { picking = BodyWheel.HEIGHT },
                suffix = R.string.profile_height_unit,
                isError = BodyError.HEIGHT in state.bodyErrors,
                tag = AccountTestTags.HEIGHT_FIELD,
                modifier = Modifier.fillMaxWidth(),
            )
            if (BodyError.HEIGHT in state.bodyErrors) BodyMessage(R.string.signup_body_height_error, colors.cautionText)
            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Text(
                    text = stringResource(R.string.signup_body_sex),
                    style = LearnRunTheme.typography.label,
                    color = colors.textSecondary,
                )
                Row(modifier = Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    SEX_OPTIONS.forEach { (sex, label) ->
                        LearnRunChoiceChip(
                            text = stringResource(label),
                            // 성별을 넣지 않은 계정은 "선택 안 함"이 골라진 모양이다.
                            selected = (state.body.sex ?: Sex.UNSPECIFIED) == sex,
                            onClick = { viewModel.onSexChange(sex) },
                            modifier = Modifier.weight(1f).testTag(AccountTestTags.sex(sex)),
                        )
                    }
                }
            }
            if (state.bodySaved) {
                BodyMessage(R.string.profile_body_saved, colors.successText, tag = AccountTestTags.BODY_SAVED)
            } else {
                BodyMessage(R.string.profile_body_help, colors.textSecondary)
            }
            LearnRunKeycapButton(
                text = stringResource(R.string.profile_body_save),
                onClick = viewModel::saveBody,
                enabled = dirty && !state.busy,
                modifier = Modifier.fillMaxWidth().testTag(AccountTestTags.BODY_SAVE),
            )
        }
    }
}

/** 개인 정보 숫자 칸. 위에 칸 이름, 오목한 칸 오른쪽에 단위를 보인다. 누르면 휠 시트가 열린다. 값이 없으면 "-"다. */
@Composable
private fun BodyPickerField(
    @StringRes label: Int,
    value: String,
    onClick: () -> Unit,
    @StringRes suffix: Int,
    isError: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val labelText = stringResource(label)
    val unsetDescription = stringResource(R.string.signup_body_unset_description)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(
            text = labelText,
            style = LearnRunTheme.typography.label,
            color = colors.textSecondary,
        )
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = LearnRunTheme.sizes.field)
                    .clip(LearnRunTheme.shapes.inset)
                    .background(if (isError) colors.warningBackground else colors.field)
                    .clickable(role = Role.Button, onClick = onClick)
                    .testTag(tag)
                    .semantics { if (isError) error(labelText) }
                    .padding(horizontal = spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = value.ifEmpty { stringResource(R.string.signup_body_unset) },
                style = if (value.isEmpty()) LearnRunTheme.typography.title else LearnRunTheme.typography.numberMedium,
                color = if (value.isEmpty()) colors.textDisabled else colors.textPrimary,
                // 빈 값 "-"는 스크린리더가 읽지 못하므로 "선택 안 함"으로 읽힌다.
                modifier = Modifier.weight(1f).semantics { if (value.isEmpty()) contentDescription = unsetDescription },
            )
            Text(text = stringResource(suffix), style = LearnRunTheme.typography.label, color = colors.textSecondary)
        }
    }
}

@Composable
private fun BodyMessage(
    @StringRes text: Int,
    color: Color,
    tag: String? = null,
) {
    Text(
        text = stringResource(text),
        style = LearnRunTheme.typography.caption,
        color = color,
        modifier = if (tag != null) Modifier.testTag(tag) else Modifier,
    )
}

private val SEX_OPTIONS =
    listOf(
        Sex.MALE to R.string.signup_body_sex_male,
        Sex.FEMALE to R.string.signup_body_sex_female,
        Sex.UNSPECIFIED to R.string.signup_body_sex_unspecified,
    )

@Composable
private fun ProfileFieldCard(
    label: String,
    trailing: (@Composable () -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    LearnRunCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.md)) {
        Row(Modifier.fillMaxWidth().padding(bottom = spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = LearnRunTheme.typography.title,
                color = LearnRunTheme.colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            trailing?.invoke()
        }
        content()
    }
}

/**
 * 원본 `.fld`. 오목한 회색 칸에 글자를 쓰고 오른쪽에 글자 수·단위를 보인다. [numeric]이면 숫자 글꼴이다.
 * [inputFilter]는 `InputFilters`의 칸별 규칙이고, null을 돌려주면 이번 입력을 버린다.
 */
@Composable
private fun InsetField(
    value: String,
    onValueChange: (String) -> Unit,
    suffix: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    numeric: Boolean = false,
    inputFilter: TextInputFilter? = null,
    onDone: (() -> Unit)? = null,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val shape = LearnRunTheme.shapes.inset
    val style: TextStyle =
        (if (numeric) LearnRunTheme.typography.numberMedium else LearnRunTheme.typography.title).copy(color = colors.textPrimary)
    BasicTextField(
        value = value,
        // LearnRunTextField와 같이 필터가 null을 돌려주면 이번 입력을 버린다(019 research R1).
        onValueChange = { new ->
            val accepted = if (inputFilter == null) new else inputFilter(value, new)
            if (accepted != null && accepted != value) onValueChange(accepted)
        },
        singleLine = true,
        textStyle = style,
        cursorBrush = SolidColor(colors.primaryText),
        keyboardOptions =
            KeyboardOptions(
                keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text,
                imeAction = ImeAction.Done,
            ),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { innerTextField ->
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = LearnRunTheme.sizes.field)
                        .clip(shape)
                        .background(if (isError) colors.warningBackground else colors.field)
                        .padding(horizontal = spacing.lg),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) { innerTextField() }
                Text(
                    text = suffix,
                    style = if (numeric) LearnRunTheme.typography.label else LearnRunTheme.typography.caption,
                    color = colors.textSecondary,
                )
            }
        },
    )
}

/** 계정 카드 안 아이콘이 붙은 동작 줄(로그아웃·계정 삭제). */
@Composable
private fun ActionRow(
    @StringRes text: Int,
    @DrawableRes icon: Int,
    color: Color,
    iconTint: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    tag: String,
) {
    LearnRunSettingsRow(
        title = stringResource(text),
        titleColor = color,
        divider = true,
        enabled = enabled,
        // 줄 둘레에 맞춰 눌림을 그리도록 행의 onClick을 쓴다. 동작 줄이라 꺾쇠는 두지 않는다(S15P31E104-670).
        onClick = onClick,
        chevron = false,
        modifier = Modifier.testTag(tag),
        leading = {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(LearnRunTheme.sizes.icon),
            )
        },
    )
}

/**
 * 프로필 사진 고르기·지우기(019 FR-019). 시스템 사진 선택기(PickVisualMedia)라 사진 접근 권한을 묻지 않는다.
 * 고른 사진은 기기에서 정사각형 512px JPEG로 줄인 뒤 올린다.
 */
@Composable
private fun AvatarSheet(
    state: AccountUiState,
    viewModel: AccountViewModel,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val jpeg = withContext(Dispatchers.Default) { AvatarImageEncoder.encode(context, uri) }
                if (jpeg == null) viewModel.onAvatarUnreadable() else viewModel.uploadAvatar(jpeg)
            }
        }
    AccountSheet(visible = state.avatarMenu, onDismiss = viewModel::dismissAvatarMenu) {
        SheetTitle(R.string.profile_avatar_title)
        SheetMessage(R.string.profile_avatar_message)
        SheetButtons {
            LearnRunKeycapButton(
                text = stringResource(R.string.profile_avatar_pick),
                onClick = {
                    viewModel.dismissAvatarMenu()
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                enabled = !state.avatarBusy,
                modifier = Modifier.testTag(AccountTestTags.AVATAR_PICK),
            )
            if (state.account.avatarUrl != null) {
                LearnRunCautionButton(
                    text = stringResource(R.string.profile_avatar_delete),
                    onClick = viewModel::deleteAvatar,
                    modifier = Modifier.fillMaxWidth().testTag(AccountTestTags.AVATAR_DELETE),
                )
            }
            LearnRunKeycapButton(
                text = stringResource(R.string.account_cancel),
                onClick = viewModel::dismissAvatarMenu,
                style = LearnRunKeycapStyle.SECONDARY,
            )
        }
    }
}

@Composable
private fun AvatarProblemDialog(
    problem: AvatarProblem?,
    onDismiss: () -> Unit,
) {
    val message =
        when (problem ?: return) {
            AvatarProblem.OFFLINE -> R.string.profile_avatar_problem_offline
            AvatarProblem.TOO_LARGE -> R.string.profile_avatar_problem_too_large
            AvatarProblem.UNREADABLE -> R.string.profile_avatar_problem_unreadable
            AvatarProblem.FAILED -> R.string.profile_avatar_problem_failed
        }
    LearnRunAlertDialog(
        title = stringResource(R.string.profile_avatar_problem_title),
        message = stringResource(message),
        confirmText = stringResource(R.string.account_ok),
        onConfirm = onDismiss,
    )
}

/** 로그아웃 확인. 미반영 기록이 있으면 올릴지 기기에 둘지 고르게 한다(spec Edge Cases). */
@Composable
private fun LogoutSheets(
    state: AccountUiState,
    viewModel: AccountViewModel,
) {
    val dialog = state.logoutDialog
    // 닫히는 동안에도 마지막 내용을 그대로 그린다.
    var shown by remember { mutableStateOf(dialog) }
    if (dialog != null) shown = dialog
    AccountSheet(visible = dialog != null, onDismiss = viewModel::dismissLogout) {
        when (shown) {
            LogoutDialog.CONFIRM, null -> {
                LogoutKey()
                SheetTitle(R.string.account_logout_confirm_title, Modifier.padding(top = LearnRunTheme.spacing.lg))
                SheetMessage(R.string.account_logout_message)
                SheetButtons {
                    LearnRunKeycapButton(
                        text = stringResource(R.string.account_logout_button),
                        onClick = { viewModel.logout(UnsyncedPolicy.UPLOAD_FIRST) },
                        enabled = !state.busy,
                    )
                    LearnRunKeycapButton(
                        text = stringResource(R.string.account_cancel),
                        onClick = viewModel::dismissLogout,
                        style = LearnRunKeycapStyle.SECONDARY,
                    )
                }
            }

            LogoutDialog.UNSYNCED -> {
                LogoutChoice(
                    R.string.account_logout_unsynced_title,
                    R.string.account_logout_unsynced_message,
                    R.string.account_logout_upload_first,
                    viewModel,
                )
            }

            LogoutDialog.UPLOAD_FAILED -> {
                LogoutChoice(
                    R.string.account_logout_upload_failed_title,
                    R.string.account_logout_upload_failed_message,
                    R.string.signup_retry,
                    viewModel,
                )
            }
        }
    }
}

@Composable
private fun LogoutKey() {
    SettingsKey(
        icon = DesignR.drawable.ic_lucide_log_out,
        tone = SettingsKeyTone.SLATE,
        size = LearnRunTheme.sizes.controlButton,
        modifier = Modifier.padding(top = LearnRunTheme.spacing.xxs),
    )
}

@Composable
private fun LogoutChoice(
    @StringRes title: Int,
    @StringRes message: Int,
    @StringRes uploadText: Int,
    viewModel: AccountViewModel,
) {
    LogoutKey()
    SheetTitle(title, Modifier.padding(top = LearnRunTheme.spacing.lg))
    SheetMessage(message)
    SheetButtons {
        LearnRunKeycapButton(
            text = stringResource(uploadText),
            onClick = { viewModel.logout(UnsyncedPolicy.UPLOAD_FIRST) },
            modifier = Modifier.testTag(AccountTestTags.UPLOAD_FIRST),
        )
        LearnRunKeycapButton(
            text = stringResource(R.string.account_logout_keep_local),
            onClick = { viewModel.logout(UnsyncedPolicy.KEEP_LOCAL) },
            style = LearnRunKeycapStyle.SECONDARY,
            modifier = Modifier.testTag(AccountTestTags.KEEP_LOCAL),
        )
        LearnRunKeycapButton(
            text = stringResource(R.string.account_cancel),
            onClick = viewModel::dismissLogout,
            style = LearnRunKeycapStyle.SECONDARY,
        )
    }
}

/** 계정 삭제 두 단계 확인. 첫 확인에서는 로그아웃만 하기를 권하고, 두 번째에서는 지워지는 것을 보여 주고 체크를 받는다. */
@Composable
private fun DeletionSheets(
    state: AccountUiState,
    viewModel: AccountViewModel,
) {
    val step = state.deletionStep
    var shown by remember { mutableStateOf(step) }
    if (step != null) shown = step
    val spacing = LearnRunTheme.spacing
    AccountSheet(visible = step != null, onDismiss = viewModel::dismissDeletion) {
        when (shown) {
            DeletionStep.FIRST_CONFIRM, null -> {
                DeletionStepLabel(step = 1, modifier = Modifier.padding(top = spacing.md))
                SheetTitle(R.string.account_delete_first_title, Modifier.padding(top = spacing.sm))
                SheetMessage(R.string.account_delete_first_message)
                SheetButtons {
                    LearnRunCautionButton(
                        text = stringResource(R.string.account_delete_continue),
                        onClick = viewModel::confirmDeletionFirst,
                        modifier = Modifier.testTag(AccountTestTags.DELETE_CONTINUE),
                    )
                    LearnRunKeycapButton(
                        text = stringResource(R.string.account_delete_logout_only),
                        onClick = viewModel::logoutInsteadOfDeletion,
                        modifier = Modifier.testTag(AccountTestTags.LOGOUT_ONLY),
                    )
                    LearnRunTextLink(
                        text = stringResource(R.string.account_cancel),
                        onClick = viewModel::dismissDeletion,
                        color = LearnRunTheme.colors.textSecondary,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                }
            }

            DeletionStep.FINAL_CONFIRM -> {
                // 휴지통은 칸보다 크게 그려 위쪽 여백까지 쓰고, 바닥 그림자는 아래 단계 글자 가까이 내린다(원본 시트의 휴지통 크기·자리).
                Box(
                    Modifier.fillMaxWidth().height(LearnRunTheme.sizes.settingsObjectSmall + spacing.xxs),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    SettingsObject(
                        kind = SettingsObjectKind.Trash,
                        size = LearnRunTheme.sizes.settingsObjectLarge,
                        modifier = Modifier.wrapContentSize(unbounded = true).offset(y = spacing.sm),
                    )
                }
                DeletionStepLabel(step = 2, modifier = Modifier.padding(top = spacing.xxs))
                SheetTitle(R.string.account_delete_final_title, Modifier.padding(top = spacing.sm))
                DeletionFacts()
                AcknowledgeRow(
                    checked = state.deletionAcknowledged,
                    onChange = viewModel::acknowledgeDeletion,
                    text = R.string.account_delete_acknowledge,
                    tag = AccountTestTags.DELETE_ACKNOWLEDGE,
                )
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = spacing.lg),
                    // 주요 키가 원본보다 조금 높아 키 사이를 좁혀 아래 취소 키 자리를 맞춘다.
                    verticalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    LearnRunKeycapButton(
                        text = stringResource(R.string.account_delete_confirm),
                        onClick = viewModel::confirmDeletionFinal,
                        style = LearnRunKeycapStyle.DESTRUCTIVE,
                        enabled = state.deletionAcknowledged && !state.busy,
                        modifier = Modifier.testTag(AccountTestTags.DELETE_CONFIRM),
                    )
                    LearnRunKeycapButton(
                        text = stringResource(R.string.account_cancel),
                        onClick = viewModel::dismissDeletion,
                        style = LearnRunKeycapStyle.SECONDARY,
                    )
                }
            }
        }
    }
}

@Composable
private fun DeletionFacts() {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Column(Modifier.padding(top = spacing.lg), verticalArrangement = Arrangement.spacedBy(spacing.sm + spacing.xxs / 2)) {
        deletionFacts.forEach { fact ->
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Box(
                    Modifier
                        .padding(top = spacing.sm)
                        .size(spacing.xs)
                        .clip(LearnRunTheme.shapes.circle)
                        .background(colors.cautionText),
                )
                Text(text = stringResource(fact), style = LearnRunTheme.typography.bodySmall, color = colors.textStrong)
            }
        }
    }
}

@Composable
internal fun AcknowledgeRow(
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    @StringRes text: Int,
    tag: String,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Row(
        modifier =
            Modifier
                .padding(top = spacing.lg + spacing.xxs / 2)
                .fillMaxWidth()
                .heightIn(min = LearnRunTheme.sizes.touchTarget)
                .clip(LearnRunTheme.shapes.iconTile)
                .background(colors.cautionSurface)
                .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange)
                .padding(horizontal = spacing.section)
                .testTag(tag),
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LearnRunCheckBox(checked = checked)
        Text(text = stringResource(text), style = LearnRunTheme.typography.label, color = colors.warningText)
    }
}

/** 프로필 위에 올리는 확인 시트. 뒤로 가기와 어둠막 누르기는 [onDismiss]로 닫는다. */
@Composable
internal fun AccountSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (visible) BackHandler(onBack = onDismiss)
    // 원본 시트는 화면 가장자리에서 조금 떠 있다.
    LearnRunSheet(
        visible = visible,
        onDismissRequest = onDismiss,
        showHandle = false,
        modifier = Modifier.padding(horizontal = LearnRunTheme.spacing.md).padding(bottom = LearnRunTheme.spacing.md),
        content = content,
    )
}

@Composable
private fun DeletionStepLabel(
    step: Int,
    modifier: Modifier = Modifier,
) {
    Text(
        text = stringResource(R.string.account_delete_step, step, DELETION_STEPS),
        style = LearnRunTheme.typography.labelSmall,
        color = LearnRunTheme.colors.cautionText,
        modifier = modifier,
    )
}

@Composable
internal fun SheetTitle(
    @StringRes title: Int,
    modifier: Modifier = Modifier,
) {
    Text(
        text = stringResource(title),
        style = LearnRunTheme.typography.headline,
        color = LearnRunTheme.colors.textPrimary,
        modifier = modifier.semantics { heading() },
    )
}

@Composable
internal fun SheetMessage(
    @StringRes message: Int,
) {
    Text(
        text = stringResource(message),
        style = LearnRunTheme.typography.bodySmall,
        color = LearnRunTheme.colors.textStrong,
        modifier = Modifier.padding(top = LearnRunTheme.spacing.sm),
    )
}

@Composable
internal fun SheetButtons(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = LearnRunTheme.spacing.xl),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
        content = content,
    )
}

@Composable
private fun ProblemDialog(
    problem: AccountProblem?,
    onDismiss: () -> Unit,
) {
    val message =
        when (problem ?: return) {
            AccountProblem.OFFLINE -> R.string.account_problem_offline
            AccountProblem.NICKNAME_UNCHECKED -> R.string.account_problem_nickname_unchecked
            AccountProblem.SERVER_UNAVAILABLE -> R.string.account_problem_server
            AccountProblem.UNKNOWN -> R.string.account_problem_unknown
        }
    LearnRunAlertDialog(
        title = stringResource(R.string.account_problem_title),
        message = stringResource(message),
        confirmText = stringResource(R.string.account_ok),
        onConfirm = onDismiss,
    )
}
