package com.learnrun.feature.foundation.account

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunAlertDialog
import com.learnrun.core.designsystem.component.LearnRunAvatar
import com.learnrun.core.designsystem.component.LearnRunAvatarCameraBadge
import com.learnrun.core.designsystem.component.LearnRunCautionButton
import com.learnrun.core.designsystem.component.LearnRunCheckBox
import com.learnrun.core.designsystem.component.LearnRunChoiceChip
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunNumberWheelModalSheet
import com.learnrun.core.designsystem.component.LearnRunSettingsCard
import com.learnrun.core.designsystem.component.LearnRunSettingsPage
import com.learnrun.core.designsystem.component.LearnRunSettingsRow
import com.learnrun.core.designsystem.component.LearnRunSettingsRowTone
import com.learnrun.core.designsystem.component.LearnRunSheet
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.LearnRunToastHost
import com.learnrun.core.designsystem.component.diorama.SettingsKey
import com.learnrun.core.designsystem.component.diorama.SettingsKeyTone
import com.learnrun.core.designsystem.component.diorama.SettingsObject
import com.learnrun.core.designsystem.component.diorama.SettingsObjectKind
import com.learnrun.core.designsystem.component.rememberLearnRunToastState
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.input.TextInputFilter
import com.learnrun.core.domain.model.Sex
import com.learnrun.core.domain.model.User
import com.learnrun.core.domain.port.UnsyncedPolicy
import com.learnrun.feature.foundation.R
import com.learnrun.feature.foundation.signup.BodyWheel
import com.learnrun.feature.foundation.signup.NicknameCheck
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
    const val AVATAR = "account_avatar"
    const val AVATAR_PICK = "account_avatar_pick"
    const val AVATAR_DELETE = "account_avatar_delete"

    // 내 정보 줄. 누르면 그 칸 시트가 열린다.
    const val ROW_NICKNAME = "account_row_nickname"
    const val ROW_WEIGHT = "account_row_weight"
    const val ROW_HEIGHT = "account_row_height"
    const val ROW_SEX = "account_row_sex"

    const val NICKNAME_FIELD = "account_nickname_field"
    const val NICKNAME_SAVE = "account_nickname_save"
    const val NICKNAME_CANCEL = "account_nickname_cancel"
    const val NICKNAME_STATUS = "account_nickname_status"
    const val SEX_SAVE = "account_sex_save"
    const val SEX_CANCEL = "account_sex_cancel"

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
    const val RESET_CANCEL = "account_reset_cancel"
    const val RESET_ACKNOWLEDGE = "account_reset_acknowledge"
    const val RESET_CONFIRM = "account_reset_confirm"
}

// 계정 삭제 확인은 두 단계다(FR-004).
private const val DELETION_STEPS = 2

private val deletionFacts =
    listOf(R.string.account_delete_fact_data, R.string.account_delete_fact_login, R.string.account_delete_fact_purge)

/**
 * 설정 > 프로필(FR-002·FR-004·FR-030, 디자인 177~180). 머리에 큰 아바타와 닉네임을 두고, "내 정보"(닉네임·체중·키·성별)와
 * "계정"(로그아웃·기록 초기화·탈퇴) 목록을 쌓는다.
 * 내 정보 줄을 누르면 그 칸만 바꾸는 시트가 열리고, 시트에서 저장하면 바로 저장한 뒤 시트를 닫고 토스트로 알린다.
 * 로그아웃·기록 초기화·계정 삭제 확인도 이 화면 위 시트로 올린다. 시트는 모두 손잡이를 아래로 끌어 닫을 수 있다.
 * 기록 초기화를 마치면 [onDataReset]을 한 번 부른다. app이 온보딩 첫 화면으로 보낸다.
 * 줄의 값은 [AccountViewModel]이 받은 계정 값이다. 값이 없으면 "입력해 주세요"를 흐리게 보인다.
 * 체중은 2026-11-06에 기록 탭으로 옮겼다가 019 FR-018로 다시 둔다. 저장하면 011 체중 기록에 한 건이 남는다.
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
    val toast = rememberLearnRunToastState()
    val noticeText = state.notice?.let { stringResource(it.text) }
    LaunchedEffect(state.notice) {
        if (noticeText != null) {
            toast.show(noticeText)
            viewModel.onNoticeShown()
        }
    }
    LearnRunSettingsPage(
        title = stringResource(R.string.profile_title),
        onBack = onBack,
        backContentDescription = stringResource(R.string.profile_back),
        modifier = modifier,
        overlay = {
            NicknameSheet(state, viewModel)
            SexSheet(state, viewModel)
            AvatarSheet(state, viewModel)
            LogoutSheets(state, viewModel)
            DataResetSheets(state, viewModel)
            DeletionSheets(state, viewModel)
            LearnRunToastHost(
                state = toast,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = LearnRunTheme.spacing.xxl),
            )
        },
    ) {
        ProfileHeader(
            nickname = state.account.nickname.orEmpty(),
            image = state.avatar,
            enabled = !state.avatarBusy,
            onClick = viewModel::openAvatarMenu,
        )
        InfoSection(state, viewModel)
        AccountSection(state, viewModel)
    }
    BodyWheelSheets(state, viewModel)
    ProblemDialog(state.problem.takeIf { state.logoutDialog == null }, onDismiss = viewModel::dismissProblem)
    AvatarProblemDialog(state.avatarProblem, onDismiss = viewModel::dismissAvatarProblem)
}

private val ProfileNotice.text: Int
    get() =
        when (this) {
            ProfileNotice.NICKNAME_SAVED -> R.string.account_nickname_saved
            ProfileNotice.WEIGHT_SAVED -> R.string.profile_notice_weight
            ProfileNotice.HEIGHT_SAVED -> R.string.profile_notice_height
            ProfileNotice.HEIGHT_CLEARED -> R.string.profile_notice_height_cleared
            ProfileNotice.SEX_SAVED -> R.string.profile_notice_sex
            ProfileNotice.AVATAR_CHANGED -> R.string.profile_notice_avatar_changed
            ProfileNotice.AVATAR_DELETED -> R.string.profile_notice_avatar_deleted
        }

/**
 * 머리. 큰 아바타 오른쪽 아래에 카메라 배지를 겹치고, 아래에 저장된 닉네임을 쓴다.
 * 프로필 사진이 있으면 사진을 보이고, 누르면 사진 고르기·지우기 시트를 연다(019 FR-019).
 */
@Composable
private fun ProfileHeader(
    nickname: String,
    image: AvatarImage?,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            val bitmap = remember(image) { image?.let { BitmapFactory.decodeByteArray(it.bytes, 0, it.bytes.size)?.asImageBitmap() } }
            LearnRunAvatar(
                initial = nickname.take(1),
                image = bitmap,
                onClick = onClick.takeIf { enabled },
                onClickLabel = stringResource(R.string.profile_avatar_change),
                large = true,
                modifier = Modifier.testTag(AccountTestTags.AVATAR),
            )
            // 배지는 아바타 원 밖으로 조금 나오게 둔다. 누르는 동작은 아바타 쪽에 있다.
            LearnRunAvatarCameraBadge(Modifier.align(Alignment.BottomEnd).offset(x = spacing.xxs, y = spacing.xxs))
        }
        Text(
            text = nickname,
            style = LearnRunTheme.typography.headline,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.padding(top = spacing.md),
        )
    }
}

/** 목록 묶음 제목과 카드. */
@Composable
private fun ProfileSection(
    @StringRes title: Int,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        Text(
            text = stringResource(title),
            style = LearnRunTheme.typography.headlineSmall,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.padding(horizontal = LearnRunTheme.spacing.sm).semantics { heading() },
        )
        LearnRunSettingsCard(content = content)
    }
}

/** 내 정보(닉네임·개인 정보, 001 FR-005a와 같은 칸). 줄을 누르면 그 칸 시트가 열린다. */
@Composable
private fun InfoSection(
    state: AccountUiState,
    viewModel: AccountViewModel,
) {
    val account = state.account
    ProfileSection(R.string.profile_section_info) {
        InfoRow(
            title = R.string.signup_nickname_label,
            value = account.nickname,
            divider = false,
            tag = AccountTestTags.ROW_NICKNAME,
            onClick = { viewModel.openProfileSheet(ProfileSheet.NICKNAME) },
        )
        InfoRow(
            title = R.string.profile_weight,
            value = bodyValue(account.weightKg, R.string.profile_weight_unit),
            tag = AccountTestTags.ROW_WEIGHT,
            onClick = { viewModel.openProfileSheet(ProfileSheet.WEIGHT) },
        )
        InfoRow(
            title = R.string.profile_height,
            value = bodyValue(account.heightCm, R.string.profile_height_unit),
            tag = AccountTestTags.ROW_HEIGHT,
            onClick = { viewModel.openProfileSheet(ProfileSheet.HEIGHT) },
        )
        InfoRow(
            title = R.string.signup_body_sex,
            value = account.sex?.let { sex -> stringResource(SEX_OPTIONS.first { it.first == sex }.second) },
            tag = AccountTestTags.ROW_SEX,
            onClick = { viewModel.openProfileSheet(ProfileSheet.SEX) },
        )
    }
}

/** 키·체중 줄 값. 휠과 같은 0.1 단위로 반올림하고, 소수점 아래가 0이면 떼어 172 cm처럼 보인다. 값이 없으면 null이다. */
@Composable
private fun bodyValue(
    value: Double?,
    @StringRes unit: Int,
): String? {
    val number = value?.let { formatBodyNumber(it).removeSuffix(".0") } ?: return null
    return stringResource(R.string.profile_body_value, number, stringResource(unit))
}

/** 내 정보 한 줄. 값이 없으면 "입력해 주세요"를 흐리게 보인다. */
@Composable
private fun InfoRow(
    @StringRes title: Int,
    value: String?,
    tag: String,
    onClick: () -> Unit,
    divider: Boolean = true,
) {
    val colors = LearnRunTheme.colors
    LearnRunSettingsRow(
        title = stringResource(title),
        value = value ?: stringResource(R.string.profile_value_unset),
        valueColor = if (value != null) colors.textStrong else colors.textDisabled,
        divider = divider,
        onClick = onClick,
        pressedFill = true,
        modifier = Modifier.testTag(tag),
    )
}

/** 계정 묶음. 로그아웃·기록 초기화·탈퇴는 확인 시트를 여는 동작이라 꺾쇠 없이 둔다. */
@Composable
private fun AccountSection(
    state: AccountUiState,
    viewModel: AccountViewModel,
) {
    val colors = LearnRunTheme.colors
    ProfileSection(R.string.profile_section_account) {
        ActionRow(
            text = R.string.account_logout_button,
            icon = DesignR.drawable.ic_lucide_log_out,
            color = colors.textPrimary,
            iconTint = colors.textSecondary,
            pressedTone = LearnRunSettingsRowTone.DEFAULT,
            divider = false,
            enabled = !state.busy,
            onClick = viewModel::requestLogout,
            tag = AccountTestTags.LOGOUT,
        )
        ActionRow(
            text = R.string.account_reset_button,
            icon = DesignR.drawable.ic_lucide_rotate_ccw,
            color = colors.textPrimary,
            iconTint = colors.cautionText,
            pressedTone = LearnRunSettingsRowTone.CAUTION,
            enabled = !state.busy,
            onClick = viewModel::startDataReset,
            tag = AccountTestTags.RESET,
        )
        ActionRow(
            text = R.string.account_delete_button,
            icon = DesignR.drawable.ic_lucide_trash,
            color = colors.cautionText,
            iconTint = colors.cautionText,
            pressedTone = LearnRunSettingsRowTone.CAUTION,
            enabled = !state.busy,
            onClick = viewModel::startDeletion,
            tag = AccountTestTags.DELETE,
        )
    }
}

/** 계정 카드 안 아이콘이 붙은 동작 줄(로그아웃·기록 초기화·탈퇴). */
@Composable
private fun ActionRow(
    @StringRes text: Int,
    @DrawableRes icon: Int,
    color: Color,
    iconTint: Color,
    pressedTone: LearnRunSettingsRowTone,
    enabled: Boolean,
    onClick: () -> Unit,
    tag: String,
    divider: Boolean = true,
) {
    LearnRunSettingsRow(
        title = stringResource(text),
        titleColor = color,
        divider = divider,
        enabled = enabled,
        onClick = onClick,
        pressedFill = true,
        pressedTone = pressedTone,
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
 * 닉네임 시트. 열 때 저장된 닉네임으로 칸을 채우고, 닫으면 고치던 값은 버린다.
 * 글자 필터·중복 확인 안내는 가입과 같고(019 FR-001~003), "저장"은 저장된 닉네임과 다르고 쓸 수 있다고 확인된 값일 때만 켜진다.
 */
@Composable
private fun NicknameSheet(
    state: AccountUiState,
    viewModel: AccountViewModel,
) {
    val spacing = LearnRunTheme.spacing
    AccountSheet(visible = state.profileSheet == ProfileSheet.NICKNAME, onDismiss = viewModel::dismissProfileSheet) {
        SheetTitle(R.string.signup_nickname_label)
        val errorText = state.nicknameError?.let { stringResource(nicknameErrorText(it)) }
        val filter = remember(viewModel) { nicknameFilter(viewModel::onNicknameCharsRejected) }
        val savable = state.nicknameSavable && !state.busy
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
            onDone = { if (savable) viewModel.saveNickname() },
            modifier =
                Modifier
                    .padding(top = spacing.lg)
                    .testTag(AccountTestTags.NICKNAME_FIELD)
                    .semantics { if (errorText != null) error(errorText) },
        )
        val line =
            nicknameLine(
                error = state.nicknameError,
                check = state.nicknameCheck,
                charsetHint = state.nicknameCharsetHint,
                help = R.string.account_nickname_help,
                statusTag = AccountTestTags.NICKNAME_STATUS,
            )
        NicknameLineText(line, Modifier.padding(top = spacing.sm))
        SheetButtons {
            LearnRunKeycapButton(
                text = stringResource(R.string.account_nickname_save),
                onClick = viewModel::saveNickname,
                enabled = savable,
                modifier = Modifier.testTag(AccountTestTags.NICKNAME_SAVE),
            )
            LearnRunKeycapButton(
                text = stringResource(R.string.account_cancel),
                onClick = viewModel::dismissProfileSheet,
                style = LearnRunKeycapStyle.SECONDARY,
                modifier = Modifier.testTag(AccountTestTags.NICKNAME_CANCEL),
            )
        }
    }
}

/**
 * 체중·키 휠 시트(019 FR-004). 가입과 같은 휠이고, "확인"을 누르면 고른 값을 바로 저장한다.
 * 키는 값이 있을 때 "지우기"로 지울 수 있다(001 FR-005a). 체중 기록은 지울 수 없어(019 FR-018) 체중 시트에는 두지 않는다.
 */
@Composable
private fun BodyWheelSheets(
    state: AccountUiState,
    viewModel: AccountViewModel,
) {
    val wheel =
        when (state.profileSheet) {
            ProfileSheet.WEIGHT -> BodyWheel.WEIGHT
            ProfileSheet.HEIGHT -> BodyWheel.HEIGHT
            else -> return
        }
    val current = if (wheel == BodyWheel.WEIGHT) state.body.weightKg else state.body.heightCm
    LearnRunNumberWheelModalSheet(
        title = stringResource(wheel.title),
        value = current.toDoubleOrNull() ?: wheel.start,
        min = wheel.min,
        max = wheel.max,
        unit = stringResource(wheel.unit),
        onConfirm = { value ->
            val text = formatBodyNumber(value)
            if (wheel == BodyWheel.WEIGHT) viewModel.saveWeight(text) else viewModel.saveHeight(text)
        },
        onDismissRequest = viewModel::dismissProfileSheet,
        onClear =
            if (wheel == BodyWheel.HEIGHT && state.account.heightCm != null) {
                { viewModel.saveHeight("") }
            } else {
                null
            },
    )
}

/** 성별 시트. 셋 중 하나를 고르고, 저장된 값과 다를 때만 "저장"이 켜진다. 성별을 넣지 않은 계정은 아무것도 골라지지 않은 채로 연다. */
@Composable
private fun SexSheet(
    state: AccountUiState,
    viewModel: AccountViewModel,
) {
    val spacing = LearnRunTheme.spacing
    AccountSheet(visible = state.profileSheet == ProfileSheet.SEX, onDismiss = viewModel::dismissProfileSheet) {
        SheetTitle(R.string.signup_body_sex)
        Row(
            modifier = Modifier.padding(top = spacing.lg).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            SEX_OPTIONS.forEach { (sex, label) ->
                LearnRunChoiceChip(
                    text = stringResource(label),
                    selected = state.body.sex == sex,
                    onClick = { viewModel.onSexChange(sex) },
                    modifier = Modifier.weight(1f).testTag(AccountTestTags.sex(sex)),
                )
            }
        }
        SheetButtons {
            LearnRunKeycapButton(
                text = stringResource(R.string.profile_body_save),
                onClick = viewModel::saveBody,
                enabled = state.body.sex != state.account.sex && !state.busy,
                modifier = Modifier.testTag(AccountTestTags.SEX_SAVE),
            )
            LearnRunKeycapButton(
                text = stringResource(R.string.account_cancel),
                onClick = viewModel::dismissProfileSheet,
                style = LearnRunKeycapStyle.SECONDARY,
                modifier = Modifier.testTag(AccountTestTags.SEX_CANCEL),
            )
        }
    }
}

private val SEX_OPTIONS =
    listOf(
        Sex.MALE to R.string.signup_body_sex_male,
        Sex.FEMALE to R.string.signup_body_sex_female,
        Sex.UNSPECIFIED to R.string.signup_body_sex_unspecified,
    )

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
                        text =
                            stringResource(
                                if (state.logoutInProgress == null) R.string.account_logout_button else R.string.account_logout_uploading,
                            ),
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
                    state,
                    viewModel,
                )
            }

            // 다시 시도도 실패하면 같은 시트가 남으므로 이유를 문구로 나눠 보여 준다(S15P31E104-682).
            LogoutDialog.UPLOAD_FAILED -> {
                LogoutChoice(
                    R.string.account_logout_upload_failed_title,
                    uploadFailedMessage(state.problem),
                    R.string.signup_retry,
                    state,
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

@StringRes
private fun uploadFailedMessage(problem: AccountProblem?): Int =
    when (problem) {
        AccountProblem.OFFLINE -> R.string.account_logout_upload_failed_message
        AccountProblem.SERVER_UNAVAILABLE -> R.string.account_logout_upload_failed_server
        else -> R.string.account_logout_upload_failed_other
    }

/** 올리고 로그아웃(또는 다시 시도)·기기에 두고 로그아웃·취소. 보내는 동안은 키를 모두 막고 누른 키에 "올리는 중"을 보여 준다. */
@Composable
private fun LogoutChoice(
    @StringRes title: Int,
    @StringRes message: Int,
    @StringRes uploadText: Int,
    state: AccountUiState,
    viewModel: AccountViewModel,
) {
    val uploading = state.logoutInProgress == UnsyncedPolicy.UPLOAD_FIRST
    LogoutKey()
    SheetTitle(title, Modifier.padding(top = LearnRunTheme.spacing.lg))
    SheetMessage(message)
    SheetButtons {
        LearnRunKeycapButton(
            text = stringResource(if (uploading) R.string.account_logout_uploading else uploadText),
            onClick = { viewModel.logout(UnsyncedPolicy.UPLOAD_FIRST) },
            enabled = !state.busy,
            modifier = Modifier.testTag(AccountTestTags.UPLOAD_FIRST),
        )
        LearnRunKeycapButton(
            text = stringResource(R.string.account_logout_keep_local),
            onClick = { viewModel.logout(UnsyncedPolicy.KEEP_LOCAL) },
            style = LearnRunKeycapStyle.SECONDARY,
            enabled = !state.busy,
            modifier = Modifier.testTag(AccountTestTags.KEEP_LOCAL),
        )
        LearnRunKeycapButton(
            text = stringResource(R.string.account_cancel),
            onClick = viewModel::dismissLogout,
            style = LearnRunKeycapStyle.SECONDARY,
            enabled = !state.busy,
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

/** 프로필 위에 올리는 시트. 뒤로 가기, 어둠막 누르기, 손잡이를 아래로 끌기는 [onDismiss]로 닫는다. 키보드가 뜨면 그 위로 올라간다. */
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
        modifier = Modifier.imePadding().padding(horizontal = LearnRunTheme.spacing.md).padding(bottom = LearnRunTheme.spacing.md),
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
