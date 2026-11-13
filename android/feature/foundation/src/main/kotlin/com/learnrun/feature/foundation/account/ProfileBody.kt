package com.learnrun.feature.foundation.account

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Sex
import com.learnrun.core.domain.port.Patch
import com.learnrun.feature.foundation.signup.BodyError
import com.learnrun.feature.foundation.signup.BodyNumber
import com.learnrun.feature.foundation.signup.HEIGHT_RANGE_CM
import com.learnrun.feature.foundation.signup.WEIGHT_RANGE_KG
import com.learnrun.feature.foundation.signup.formatBodyNumber
import com.learnrun.feature.foundation.signup.parseBodyNumber
import java.math.BigDecimal

/**
 * 프로필 개인 정보에서 바꾼 값. [heightCm]·[sex]는 [Patch.Keep]이면 그대로 두고, `Patch.Set(null)`은 지운다는 뜻이다.
 * [weightKg]는 새로 남길 체중 기록이고 null이면 남기지 않는다. 체중 기록은 지울 수 없어 비우는 값은 없다(019 FR-018).
 */
data class ProfileBodyChange(
    val heightCm: Patch<Double?> = Patch.Keep,
    val sex: Patch<Sex?> = Patch.Keep,
    val weightKg: Double? = null,
) {
    val isEmpty: Boolean get() = heightCm == Patch.Keep && sex == Patch.Keep && weightKg == null
}

/** 프로필 개인 정보 저장. app이 키·성별은 프로필 patch로, 체중은 011 체중 기록(진입 지점 PROFILE)으로 저장한다. */
fun interface ProfileBodyWriter {
    suspend fun save(change: ProfileBodyChange): DomainResult<Unit>
}

/** 프로필 개인 정보 입력 칸. 체중·키는 휠로 고른 값을 글자로 들고 있다가 저장할 때 검사한다. */
data class ProfileBodyForm(
    val heightCm: String = "",
    val sex: Sex? = null,
    val weightKg: String = "",
)

/**
 * 계정에 저장된 값으로 채운 입력 칸. 값이 없으면 비운다.
 * 체중은 Health Connect 값처럼 0.1kg보다 잘게 들어올 수 있어 휠과 같은 0.1kg 단위로 보인다.
 */
internal fun AccountSnapshot.bodyForm(): ProfileBodyForm =
    ProfileBodyForm(
        heightCm = heightCm?.let(::plainNumber).orEmpty(),
        sex = sex,
        weightKg = weightKg?.let(::formatBodyNumber).orEmpty(),
    )

/** 범위 밖이거나 숫자가 아닌 칸. 빈 칸은 오류가 아니다. */
internal fun ProfileBodyForm.errors(): Set<BodyError> =
    buildSet {
        if (parseBodyNumber(weightKg, WEIGHT_RANGE_KG) == BodyNumber.Invalid) add(BodyError.WEIGHT)
        if (parseBodyNumber(heightCm, HEIGHT_RANGE_CM) == BodyNumber.Invalid) add(BodyError.HEIGHT)
    }

/** 저장된 값과 다른 칸만 담는다. 오류가 없을 때만 부른다. 체중은 보이는 값(0.1kg)이 바뀌었을 때만 새 기록을 남긴다. */
internal fun ProfileBodyForm.changeFrom(account: AccountSnapshot): ProfileBodyChange {
    val height = (parseBodyNumber(heightCm, HEIGHT_RANGE_CM) as? BodyNumber.Value)?.value
    val weight = (parseBodyNumber(weightKg, WEIGHT_RANGE_KG) as? BodyNumber.Value)?.value
    val storedWeight = (parseBodyNumber(account.bodyForm().weightKg, WEIGHT_RANGE_KG) as? BodyNumber.Value)?.value
    return ProfileBodyChange(
        heightCm = if (height != account.heightCm) Patch.Set(height) else Patch.Keep,
        sex = if (sex != account.sex) Patch.Set(sex) else Patch.Keep,
        weightKg = weight?.takeIf { it != storedWeight },
    )
}

// 170.0 → "170", 170.5 → "170.5". 입력 칸과 비교할 때도 같은 모양을 쓴다.
private fun plainNumber(value: Double): String = BigDecimal(value.toString()).stripTrailingZeros().toPlainString()
