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

    // 자동 종료를 끈 러닝의 목표 달성 안내(006 FR-025, 2026-11-17).
    const val GOAL_COMPLETED_CONTINUE = "goal.completed_continue"
    const val GOAL_HALF = "goal.half"
    const val CADENCE_UNAVAILABLE = "cadence.unavailable"
    const val HEADWIND = "wind.headwind"
    const val BATTERY_LOW = "battery.low"

    /** 버티기 쉬는 시간 제한 안내(FR-044). 남은 5초부터는 [countdown] 숫자를 같이 쓴다. */
    const val HOLD_REST_WARNING = "rest.warning"
    const val HOLD_REST_TIMEOUT = "rest.timeout"

    /** 마지막 10초 카운트다운 숫자(FR-043). 숫자만 읽어 1초 안에 끝낸다. */
    const val COUNTDOWN_FROM = 10

    fun countdown(number: Int): String = "goal.countdown.$number"

    /** 008이 처음 1km 안에 보내면 006이 [FIRST_KM_OVERLOAD]로 바꿔 재생하는 키(contracts/voice-guidance.md). */
    const val FATIGUE_OVERLOAD = "fatigue.overload"

    val VOICE: Map<String, String> =
        linkedMapOf(
            LOCATION_LOST to "위치를 확인할 수 없어 기록을 멈췄어요",
            FIRST_KM to "초반에는 조금 천천히 달리세요",
            FIRST_KM_OVERLOAD to "처음부터 너무 빨라요, 속도를 줄이세요",
            FAST to "속도를 조금 줄이세요",
            IN_RANGE to "좋아요, 지금 속도를 유지하세요",
            SWAY to "일정한 속도로 달리세요",
            SLOW_EXIT to "속도를 조금만 올리세요",
            BACK_IN_RANGE to "좋아요, 다시 알맞은 속도로 돌아왔어요",
            SPLIT_KM to "{km}킬로 달렸어요, {pace}앞으로 {remaining} 남았어요",
            GOAL_COMPLETED to "목표를 달성해서 러닝을 마칠게요",
            GOAL_COMPLETED_CONTINUE to "목표를 달성했어요, 끝낼 때까지 기록해요",
            GOAL_HALF to "절반을 달렸어요, 앞으로 {remaining} 남았어요",
            CADENCE_UNAVAILABLE to "이번에는 케이던스를 기록할 수 없어요",
            HEADWIND to "지금은 맞바람이 불어요",
            BATTERY_LOW to "배터리가 부족해요",
            HOLD_REST_WARNING to "30초 넘게 멈추면 러닝을 마쳐요",
            HOLD_REST_TIMEOUT to "오래 멈춰서 러닝을 마칠게요",
        ) + (COUNTDOWN_FROM downTo 1).associate { countdown(it) to it.toString() }

    /** 절반 안내 자리 값. 남은 양은 1km 구간 안내와 같은 표기다. */
    fun halfArgs(remaining: Remaining): Map<String, String> = mapOf("remaining" to remaining(remaining))

    fun text(phraseKey: String): String = VOICE.getValue(phraseKey)

    override fun registerTo(registry: PhraseRegistry) {
        VOICE.forEach { (key, text) -> registry.register(key, text, CoachChannel.VOICE) }
    }

    /**
     * 1km 구간 안내 자리 값. [paceSecPerKm]가 없으면(신호 불량 구간) 페이스 설명을 생략한다.
     * `pace` 값은 `페이스는 …, `처럼 뒤의 구분자와 공백을 포함한 선택 절이다.
     * 재생 직전 값을 갱신할 때도 이 함수를 사용하며, [pace]의 시간 표기를 직접 넣지 않는다.
     * 목표를 채운 뒤에는 부르는 쪽이 구간 안내를 만들지 않는다(FR-025).
     */
    fun splitArgs(
        km: Int,
        paceSecPerKm: Double?,
        remaining: Remaining,
    ): Map<String, String> =
        mapOf(
            "km" to km.toString(),
            "pace" to (paceSecPerKm?.let { "페이스는 ${pace(it)}, " } ?: ""),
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
