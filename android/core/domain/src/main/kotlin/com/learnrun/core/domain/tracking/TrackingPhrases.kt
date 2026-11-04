package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.PhraseSource
import com.learnrun.core.domain.port.PhraseRegistry
import kotlin.math.ceil
import kotlin.math.roundToLong

/**
 * 006 음성 문구(data-model 3절). 음성 큐가 phrase key로 찾아 재생하고 checkCoachPhrases가 코치 규칙으로 검사한다.
 * 1km 구간 안내는 `{km}`·`{pace}`·`{remaining}` 자리에 [splitArgs] 값을 넣는다. 자리를 채운 문장도 해요체 한 문장이다.
 */
object TrackingPhrases : PhraseSource {
    const val LOCATION_LOST = "tracking.location_lost"
    const val FIRST_KM = "pace.first_km"
    const val FIRST_KM_OVERLOAD = "pace.first_km_overload"
    const val FAST = "pace.fast"
    const val IN_RANGE = "pace.in_range"
    const val SWAY = "pace.sway"
    const val SLOW_EXIT = "pace.slow_exit"
    const val BACK_IN_RANGE = "pace.back_in_range"
    const val SPLIT_KM = "split.km"
    const val GOAL_COMPLETED = "goal.completed"
    const val CADENCE_UNAVAILABLE = "cadence.unavailable"
    const val HEADWIND = "wind.headwind"
    const val BATTERY_LOW = "battery.low"

    /** 008이 처음 1km 안에 보내면 006이 [FIRST_KM_OVERLOAD]로 바꿔 재생하는 키(contracts/voice-guidance.md). */
    const val FATIGUE_OVERLOAD = "fatigue.overload"

    val VOICE: Map<String, String> =
        linkedMapOf(
            LOCATION_LOST to "위치를 잃어 기록을 멈췄어요",
            FIRST_KM to "처음 1km는 참아요",
            FIRST_KM_OVERLOAD to "처음부터 너무 빨라요, 늦춰요",
            FAST to "조금 빨라요",
            IN_RANGE to "목표 페이스예요",
            SWAY to "페이스를 고르게 가요",
            SLOW_EXIT to "목표 페이스로 돌아가요",
            BACK_IN_RANGE to "다시 목표 페이스예요",
            SPLIT_KM to "{km}킬로 {pace}, {remaining} 남았어요",
            GOAL_COMPLETED to "목표를 채웠어요",
            CADENCE_UNAVAILABLE to "케이던스는 기록되지 않아요",
            HEADWIND to "맞바람 구간이에요",
            BATTERY_LOW to "배터리가 얼마 남지 않았어요",
        )

    fun text(phraseKey: String): String = VOICE.getValue(phraseKey)

    override fun registerTo(registry: PhraseRegistry) {
        VOICE.forEach { (key, text) -> registry.register(key, text, CoachChannel.VOICE) }
    }

    /**
     * 1km 구간 안내 자리 값. [paceSecPerKm]가 없으면(신호 불량 구간) 페이스 자리는 "기록 없이"로 둔다.
     * 목표를 채운 뒤에는 부르는 쪽이 구간 안내를 만들지 않는다(FR-025).
     */
    fun splitArgs(
        km: Int,
        paceSecPerKm: Double?,
        remaining: Remaining,
    ): Map<String, String> =
        mapOf(
            "km" to km.toString(),
            "pace" to (paceSecPerKm?.let { pace(it) } ?: "기록 없이"),
            "remaining" to remaining(remaining),
        )

    /** 7분 10초. 초는 반올림한다. */
    fun pace(secPerKm: Double): String {
        val total = secPerKm.roundToLong()
        val minutes = total / 60
        val seconds = total % 60
        return if (seconds == 0L) "${minutes}분" else "${minutes}분 ${seconds}초"
    }

    /** 남은 시간은 분 단위 올림(1분 미만은 초), 남은 거리는 0.1km 단위(1km 미만은 10m 단위 미터). */
    fun remaining(value: Remaining): String =
        when (value) {
            is Remaining.Time -> {
                val seconds = ceil(value.ms / 1_000.0).toLong()
                if (seconds < 60) "${seconds}초" else "${ceil(seconds / 60.0).toLong()}분"
            }

            is Remaining.Distance -> {
                if (value.meters < 1_000) {
                    "${(ceil(value.meters / 10) * 10).toLong()}미터"
                } else {
                    val tenths = ceil(value.meters / 100).toLong()
                    if (tenths % 10 == 0L) "${tenths / 10}킬로" else "${tenths / 10}.${tenths % 10}킬로"
                }
            }
        }
}
