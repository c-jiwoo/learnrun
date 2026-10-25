package com.learnrun.core.domain.prerun

import com.learnrun.core.domain.prerun.model.PreRunMode

/** 달리기 전 체크인의 필수 입력과 통증 부위 불변식을 검사한다. */
object PreRunValidator {
    const val CHECK_IN_EXPIRED = "CHECK_IN_EXPIRED"

    /**
     * 다음 준비 단계로 진행할 수 있는지 반환한다.
     *
     * 측정 모드는 체크인을 사용하지 않는다. 스테이지 모드의 피로도는 1~5만 유효하며,
     * 통증 부위는 통증이 있어도 선택 사항이다.
     */
    fun isCheckInComplete(
        mode: PreRunMode,
        pain: Boolean?,
        fatigue: Int?,
    ): Boolean =
        when (mode) {
            PreRunMode.ASSESSMENT -> true
            PreRunMode.STAGE -> pain != null && fatigue in 1..5
        }

    /** 통증이 있지 않으면 이전에 선택했던 부위를 제거한다. */
    fun normalizedPainAreas(
        pain: Boolean?,
        painAreas: Set<PainArea>,
    ): Set<PainArea> = if (pain == true) painAreas else emptySet()
}
