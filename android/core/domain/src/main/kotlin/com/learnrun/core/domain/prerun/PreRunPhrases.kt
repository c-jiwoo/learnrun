package com.learnrun.core.domain.prerun

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.PhraseSource
import com.learnrun.core.domain.port.PhraseRegistry

/**
 * 005 달리기 전 준비 화면의 안내 문구다.
 *
 * 화면은 이 키로 문구를 찾고, [com.learnrun.core.domain.coach.CoachPhraseSources]가
 * 공통 코치 규칙 검사 대상으로 등록한다. 음성 안내 여부는 이 타입이 결정하지 않는다.
 */
object PreRunPhrases : PhraseSource {
    const val PAIN_NOTICE = "prerun.pain_notice"
    const val STRONG_WIND_NOTICE = "prerun.strong_wind_notice"
    const val GPS_JUMP_NOTICE = "prerun.gps.jump_notice"
    const val GPS_SEARCHING = "prerun.gps.searching"
    const val GPS_READY = "prerun.gps.ready"
    const val GPS_SLOW = "prerun.gps.slow"
    const val WATCH_PERMISSION_LOCK = "prerun.mode.watch_permission_lock"
    const val WATCH_DISCONNECTED_LOCK = "prerun.mode.watch_disconnected_lock"
    const val ASSESSMENT_NEEDS_PHONE_LOCK = "prerun.mode.assessment_needs_phone_lock"
    const val CADENCE_POSITION_NOTICE = "prerun.cadence_position_notice"
    const val PHONE_POSITION_REQUIRED = "prerun.phone_position_required"
    const val WATCH_START = "prerun.watch_start"
    const val WATCH_START_WAIT = "prerun.watch_start_wait"
    const val WEATHER_UNAVAILABLE = "prerun.weather.unavailable"
    const val WEATHER_OFFLINE = "prerun.weather.offline"

    val SCREEN: Map<String, String> =
        linkedMapOf(
            PAIN_NOTICE to "아픈 데가 있으면 오늘은 가볍게 가요. 심해지면 멈추고 쉬어요",
            STRONG_WIND_NOTICE to "오늘은 바람이 강해요, 맞바람 구간은 편하게 가요",
            GPS_JUMP_NOTICE to "바로 출발하면 첫 100~200m 기록이 튈 수 있어요",
            GPS_SEARCHING to "위치를 잡는 중이에요. 잡히면 시작할 수 있어요",
            GPS_READY to "위치를 잡았어요",
            GPS_SLOW to "위치가 잘 안 잡혀요. 건물이나 나무가 없는 탁 트인 곳으로 옮겨 보세요",
            WATCH_PERMISSION_LOCK to "워치에서 측정 권한을 허용해 주세요",
            WATCH_DISCONNECTED_LOCK to "워치 연결이 끊겼어요",
            ASSESSMENT_NEEDS_PHONE_LOCK to "실력 측정은 휴대폰을 들고 달려야 해요",
            CADENCE_POSITION_NOTICE to "두는 곳에 따라 케이던스 값이 달라져요",
            PHONE_POSITION_REQUIRED to "휴대폰을 어디에 둘지 골라 주세요",
            WATCH_START to "워치에서 시작해 주세요",
            WATCH_START_WAIT to "워치 연결을 확인하고 있어요",
            WEATHER_UNAVAILABLE to "날씨를 못 가져왔어요",
            WEATHER_OFFLINE to "인터넷에 연결되면 날씨를 보여 드려요",
        )

    fun text(phraseKey: String): String = SCREEN.getValue(phraseKey)

    override fun registerTo(registry: PhraseRegistry) {
        SCREEN.forEach { (key, text) -> registry.register(key, text, CoachChannel.SCREEN) }
    }
}
