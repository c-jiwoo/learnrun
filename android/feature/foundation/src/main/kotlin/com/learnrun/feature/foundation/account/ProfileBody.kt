package com.learnrun.feature.foundation.account

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Sex
import com.learnrun.core.domain.port.Patch
import com.learnrun.feature.foundation.signup.BodyError
import com.learnrun.feature.foundation.signup.BodyNumber
import com.learnrun.feature.foundation.signup.HEIGHT_RANGE_CM
import com.learnrun.feature.foundation.signup.parseBodyNumber
import java.math.BigDecimal

/**
 * 프로필 개인 정보에서 바꾼 값. [heightCm]·[sex]는 [Patch.Keep]이면 그대로 두고, `Patch.Set(null)`은 지운다는 뜻이다.
 * 체중은 기록 > 칼로리·체중에서만 넣으므로 여기서 받지 않는다(2026-11-06).
 */
data class ProfileBodyChange(
    val heightCm: Patch<Double?> = Patch.Keep,
    val sex: Patch<Sex?> = Patch.Keep,
) {
    val isEmpty: Boolean get() = heightCm == Patch.Keep && sex == Patch.Keep
}

/** 프로필 개인 정보 저장. app이 키·성별을 프로필 patch로 저장한다. */
fun interface ProfileBodyWriter {
    suspend fun save(change: ProfileBodyChange): DomainResult<Unit>
}

/** 프로필 개인 정보 입력 칸. 키는 가입 때와 같이 글자로 받고 저장할 때 검사한다. */
data class ProfileBodyForm(
    val heightCm: String = "",
    val sex: Sex? = null,
)

/** 계정에 저장된 값으로 채운 입력 칸. 값이 없으면 비운다. */
internal fun AccountSnapshot.bodyForm(): ProfileBodyForm = ProfileBodyForm(heightCm = heightCm?.let(::plainNumber).orEmpty(), sex = sex)

/** 범위 밖이거나 숫자가 아닌 칸. 빈 칸은 오류가 아니다. */
internal fun ProfileBodyForm.errors(): Set<BodyError> =
    buildSet { if (parseBodyNumber(heightCm, HEIGHT_RANGE_CM) == BodyNumber.Invalid) add(BodyError.HEIGHT) }

/** 저장된 값과 다른 칸만 담는다. 오류가 없을 때만 부른다. */
internal fun ProfileBodyForm.changeFrom(account: AccountSnapshot): ProfileBodyChange {
    val height = (parseBodyNumber(heightCm, HEIGHT_RANGE_CM) as? BodyNumber.Value)?.value
    return ProfileBodyChange(
        heightCm = if (height != account.heightCm) Patch.Set(height) else Patch.Keep,
        sex = if (sex != account.sex) Patch.Set(sex) else Patch.Keep,
    )
}

// 170.0 → "170", 170.5 → "170.5". 입력 칸과 비교할 때도 같은 모양을 쓴다.
private fun plainNumber(value: Double): String = BigDecimal(value.toString()).stripTrailingZeros().toPlainString()
