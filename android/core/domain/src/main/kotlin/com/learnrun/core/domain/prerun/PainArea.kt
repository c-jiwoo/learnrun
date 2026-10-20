package com.learnrun.core.domain.prerun

/** 001 CheckIn.painAreas에 저장하는 코드. 선언 순서는 체크인 화면의 표시 순서다. */
enum class PainArea {
    KNEE,
    ANKLE,
    SOLE,
    SHIN,
    CALF,
    THIGH,
    LOWER_BACK,
    OTHER,
    ;

    companion object {
        val displayOrder: List<PainArea> = entries.toList()
    }
}
