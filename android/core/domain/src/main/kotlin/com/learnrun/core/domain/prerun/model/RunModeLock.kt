package com.learnrun.core.domain.prerun.model

/** 달리기 방식을 선택할 수 없을 때 화면이 잠금 이유와 안내 문구를 결정하는 코드다. */
enum class RunModeLock {
    WATCH_NOT_CONNECTED,
    WATCH_PERMISSION,
    WATCH_DISCONNECTED,
    INTERVAL_NEEDS_PHONE,
    ASSESSMENT_NEEDS_PHONE,
}
