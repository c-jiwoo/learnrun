package com.learnrun.feature.foundation.signup

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.NicknameViolation
import com.learnrun.core.domain.model.User
import com.learnrun.core.domain.port.NicknameAvailability
import com.learnrun.core.domain.port.NicknameChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 닉네임 칸 아래에 보여 줄 중복 확인 상태(019 FR-003). null이면 아무것도 보이지 않는다. */
enum class NicknameCheck {
    CHECKING,
    AVAILABLE,
    TAKEN,
}

/**
 * 닉네임 입력을 멈추고 [DEBOUNCE_MS]가 지나면 서버에 중복을 묻는다(019 FR-003). 가입과 프로필이 같이 쓴다.
 * 규칙(2~12자, 한글·영문·숫자)에 맞지 않는 값은 묻지 않고, [skip]이 true인 값(프로필의 지금 닉네임)도 묻지 않는다.
 * 네트워크가 안 되면 확인 결과 없이 둔다. 저장 때 서버가 다시 확인한다.
 */
internal class NicknameAvailabilityTracker(
    private val scope: CoroutineScope,
    private val checker: NicknameChecker,
    private val onCheck: (NicknameCheck?) -> Unit,
) {
    private var job: Job? = null

    fun onChange(
        raw: String,
        skip: (String) -> Boolean = { false },
    ) {
        job?.cancel()
        onCheck(null)
        val nickname = User.normalizeNickname(raw)
        if (User.nicknameViolation(nickname) != null || skip(nickname)) return
        job =
            scope.launch {
                delay(DEBOUNCE_MS)
                onCheck(NicknameCheck.CHECKING)
                onCheck(check(nickname))
            }
    }

    /** 저장 직전 확인. 입력 중 확인은 멈추고 바로 묻는다. 확인하지 못하면 null이다. */
    suspend fun confirm(nickname: String): NicknameAvailability? {
        job?.cancel()
        return when (val result = checker.check(nickname)) {
            is DomainResult.Success -> result.value
            is DomainResult.Failure -> null
        }
    }

    fun cancel() {
        job?.cancel()
    }

    private suspend fun check(nickname: String): NicknameCheck? =
        when (val result = checker.check(nickname)) {
            is DomainResult.Success -> {
                when (result.value) {
                    NicknameAvailability.AVAILABLE -> NicknameCheck.AVAILABLE
                    NicknameAvailability.TAKEN -> NicknameCheck.TAKEN
                    NicknameAvailability.INVALID -> null
                }
            }

            is DomainResult.Failure -> {
                null
            }
        }

    companion object {
        /** 입력을 멈춘 뒤 확인까지 기다리는 시간(019 FR-003 초안 값 0.5초). */
        const val DEBOUNCE_MS = 500L

        /** "한글·영문·숫자만" 안내를 보여 두는 시간. */
        const val CHARSET_HINT_MS = 2_000L
    }
}

internal fun NicknameViolation.toNicknameError(): NicknameError =
    when (this) {
        NicknameViolation.LENGTH -> NicknameError.LENGTH
        NicknameViolation.CHARSET -> NicknameError.CHARSET
    }

/**
 * 입력하는 동안 칸 아래에 바로 띄울 오류(S15P31E104-681). 길이(2~12자)만 본다.
 * 글자 규칙은 칸 필터가 막고 안내를 따로 띄우며, 한글을 조합하는 중에는 홑자모("러ㄴ")가 잠깐 생겨 매번 깜빡이므로 저장·다음을 누를 때만 본다.
 */
internal fun liveNicknameError(raw: String): NicknameError? =
    if (User.nicknameViolation(raw) == NicknameViolation.LENGTH) NicknameError.LENGTH else null
