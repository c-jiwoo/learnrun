package com.learnrun.core.domain.prerun.model

/** 출발 전 위치 준비 상태다. 러닝 방식과 상관없이 위치는 휴대폰이 잰다. */
enum class GpsStatus {
    PERMISSION_REQUIRED,
    LOCATION_OFF,
    SEARCHING,
    SLOW,
    READY,
}
