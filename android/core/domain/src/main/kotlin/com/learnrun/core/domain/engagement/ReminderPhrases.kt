package com.learnrun.core.domain.engagement

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.PhraseSource
import com.learnrun.core.domain.port.PhraseRegistry
import com.learnrun.core.domain.stage.RunKindOfDay
import java.util.Locale
import kotlin.math.roundToLong

/**
 * 012 하루 한 번 달리기 알림 문구(FR-014·FR-016·FR-019, research R10). 고정 템플릿이고
 * [com.learnrun.core.domain.coach.CoachPhraseSources]가 코치 규칙 검사 대상으로 등록한다. 숫자는 자리표시자를 둔 원형을 등록한다.
 */
object ReminderPhrases : PhraseSource {
    const val TITLE_MAINTENANCE = "engagement.reminder.title.maintenance"
    const val TITLE_CHALLENGE = "engagement.reminder.title.challenge"
    const val TITLE_INTERVAL = "engagement.reminder.title.interval"
    const val LOOKBACK = "engagement.reminder.lookback"

    val NOTIFICATION: Map<String, String> =
        linkedMapOf(
            TITLE_MAINTENANCE to "오늘은 기록 유지 달리기 날이에요",
            TITLE_CHALLENGE to "오늘은 기록 도전 달리기 날이에요",
            TITLE_INTERVAL to "오늘은 인터벌 달리기 날이에요",
            LOOKBACK to "한 달 전 오늘은 {distance}km를 {minutes}분 달렸어요",
        )

    override fun registerTo(registry: PhraseRegistry) {
        NOTIFICATION.forEach { (key, text) -> registry.register(key, text, CoachChannel.NOTIFICATION) }
    }

    fun title(kind: RunKindOfDay): String =
        NOTIFICATION.getValue(
            when (kind) {
                RunKindOfDay.MAINTENANCE -> TITLE_MAINTENANCE
                RunKindOfDay.CHALLENGE -> TITLE_CHALLENGE
                RunKindOfDay.INTERVAL -> TITLE_INTERVAL
            },
        )

    /** 거리는 km 소수 한 자리, 시간은 분 단위 반올림이다. */
    fun lookback(
        distanceMeters: Double,
        movingMs: Long,
    ): String =
        NOTIFICATION
            .getValue(LOOKBACK)
            .replace("{distance}", String.format(Locale.US, "%.1f", distanceMeters / METERS_PER_KM))
            .replace("{minutes}", (movingMs / MS_PER_MINUTE.toDouble()).roundToLong().toString())

    private const val METERS_PER_KM = 1_000.0
    private const val MS_PER_MINUTE = 60_000L
}
