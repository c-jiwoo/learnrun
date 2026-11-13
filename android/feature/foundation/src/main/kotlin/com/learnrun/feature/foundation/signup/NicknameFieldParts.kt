package com.learnrun.feature.foundation.signup

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.input.InputFilters
import com.learnrun.core.domain.input.TextInputFilter
import com.learnrun.feature.foundation.R
import java.text.Normalizer

/**
 * 닉네임 칸 필터(019 FR-001·002). [InputFilters.nickname]이 글자를 버리거나 막았으면 [onRejected]로 알려 "한글·영문·숫자만" 안내를 띄운다.
 * NFC로 바뀌기만 한 값(분해형 한글)은 버린 것으로 보지 않는다.
 */
internal fun nicknameFilter(onRejected: () -> Unit): TextInputFilter =
    { old, new ->
        val composed = Normalizer.normalize(new, Normalizer.Form.NFC)
        // 길이(13번째 글자)로 막힌 것은 안내하지 않고, 허용하지 않는 글자가 섞였을 때만 알린다.
        if (composed.any { !InputFilters.isNicknameChar(it) }) onRejected()
        InputFilters.nickname(old, new)
    }

/** 닉네임 칸 아래 한 줄. 오류 → 글자 안내 → 중복 확인 → 저장됨 → 도움말 순서로 하나만 보인다. */
internal data class NicknameLine(
    val text: Int,
    val color: Color,
    val tag: String?,
)

@Composable
internal fun nicknameLine(
    error: NicknameError?,
    check: NicknameCheck?,
    charsetHint: Boolean,
    help: Int,
    errorTag: String? = null,
    statusTag: String? = null,
): NicknameLine {
    val colors = LearnRunTheme.colors
    return when {
        error != null -> NicknameLine(nicknameErrorText(error), colors.cautionText, errorTag)
        charsetHint -> NicknameLine(R.string.nickname_charset_hint, colors.cautionText, statusTag)
        check == NicknameCheck.TAKEN -> NicknameLine(R.string.nickname_error_taken, colors.cautionText, statusTag)
        check == NicknameCheck.CHECKING -> NicknameLine(R.string.nickname_checking, colors.textSecondary, statusTag)
        check == NicknameCheck.AVAILABLE -> NicknameLine(R.string.nickname_available, colors.successText, statusTag)
        else -> NicknameLine(help, colors.textSecondary, null)
    }
}

internal fun nicknameErrorText(error: NicknameError): Int =
    when (error) {
        NicknameError.LENGTH -> R.string.signup_nickname_error_length
        NicknameError.CHARSET -> R.string.nickname_error_charset
        NicknameError.TAKEN -> R.string.nickname_error_taken
    }

@Composable
internal fun NicknameLineText(
    line: NicknameLine,
    modifier: Modifier = Modifier,
) {
    Text(
        text = stringResource(line.text),
        style = LearnRunTheme.typography.caption,
        color = line.color,
        modifier = if (line.tag != null) modifier.testTag(line.tag) else modifier,
    )
}
