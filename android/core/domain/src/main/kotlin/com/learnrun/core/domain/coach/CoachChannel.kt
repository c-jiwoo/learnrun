package com.learnrun.core.domain.coach

// 문구가 나가는 곳. 한 발화 한 문장·20자 경고는 VOICE에만 건다(010 화면 출력은 1~2문장).
enum class CoachChannel {
    VOICE,
    NOTIFICATION,
    SCREEN,
}
