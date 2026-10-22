package com.learnrun.core.domain.watch

/**
 * 워치의 현재 런타임 상태(013 data-model 1절). 005 시작 화면과 설정 화면이 [WatchStatusProvider]로 구독한다.
 *
 * `UserProfile.watchConnected`는 사용자가 워치를 연결한 적이 있는지 저장한 이력이고, 이 값은 지금 쓸 수 있는지다.
 * 이력이 true여도 워치가 꺼져 있으면 [DISCONNECTED]이며, 005는 이력이 아니라 이 값으로 방식 선택을 잠근다.
 */
enum class WatchStatus {
    /** 지원 워치 앱과 측정 권한을 쓸 수 있다. `PHONE_WATCH`·`WATCH`는 이때만 고를 수 있다. */
    CONNECTED,

    /** 워치를 찾았지만 운동·심박 측정 권한이 없다. Health Connect 권한은 이 상태에 영향을 주지 않는다. */
    NO_PERMISSION,

    /** 등록된 워치와 지금 통신할 수 없다. */
    DISCONNECTED,

    /** 지원 워치가 페어링되지 않았다. */
    NOT_PAIRED,
    ;

    val canUseWatchModes: Boolean get() = this == CONNECTED
}
