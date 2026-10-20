package com.learnrun.core.domain.prerun.model

/** 출발 전 위치 준비 상태다. 워치만 달릴 때는 휴대폰 위치를 요청하지 않고 [NOT_USED]를 쓴다. */
enum class GpsStatus {
    PERMISSION_REQUIRED,
    LOCATION_OFF,
    SEARCHING,
    SLOW,
    READY,
    NOT_USED,
}
