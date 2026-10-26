package com.learnrun.core.domain.friends

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.PhraseSource
import com.learnrun.core.domain.port.PhraseRegistry

/**
 * 014 친구 알림·첫 친구 질문 문구(research R13, contracts/fcm-messages.md). 서버는 문구 없이 `phraseKey`·닉네임·분만 보내고 앱이 이 원형에 값을
 * 채운다. [com.learnrun.core.domain.coach.CoachPhraseSources]가 `checkCoachPhrases` 검사 대상으로 등록한다.
 * 친구의 상태·성적을 평가하는 표현("멋져요", "대단해요")을 쓰지 않는다(spec FR-017).
 */
object FriendPhrases : PhraseSource {
    const val RUN_FINISHED_TODAY = "friend.run_finished.today"
    const val RUN_FINISHED = "friend.run_finished"
    const val REQUEST_RECEIVED = "friend.request_received"
    const val REQUEST_ACCEPTED = "friend.request_accepted"
    const val SHARE_PROMPT = "friend.share_prompt"

    private const val NICKNAME = "{nickname}"
    private const val MINUTES = "{minutes}"

    val NOTIFICATION: Map<String, String> =
        linkedMapOf(
            RUN_FINISHED_TODAY to "${NICKNAME}님이 오늘 ${MINUTES}분 달리기를 끝냈어요",
            RUN_FINISHED to "${NICKNAME}님이 ${MINUTES}분 달리기를 끝냈어요",
            REQUEST_RECEIVED to "${NICKNAME}님이 친구 요청을 보냈어요",
            REQUEST_ACCEPTED to "${NICKNAME}님과 친구가 됐어요",
        )

    val SCREEN: Map<String, String> =
        linkedMapOf(
            SHARE_PROMPT to "달리기를 끝내면 친구에게 알릴까요?",
        )

    override fun registerTo(registry: PhraseRegistry) {
        NOTIFICATION.forEach { (key, text) -> registry.register(key, text, CoachChannel.NOTIFICATION) }
        SCREEN.forEach { (key, text) -> registry.register(key, text, CoachChannel.SCREEN) }
    }

    /**
     * 알림 원형에 값을 채운다. 모르는 key거나 달리기 문구에 [minutes]가 없으면 null이고, 호출한 쪽은 알림을 띄우지 않는다
     * (fcm-messages.md "앱 수신 처리" 1번).
     */
    fun notificationText(
        phraseKey: String,
        nickname: String,
        minutes: Int?,
    ): String? {
        val template = NOTIFICATION[phraseKey] ?: return null
        if (MINUTES in template && minutes == null) return null
        return template.replace(NICKNAME, nickname).replace(MINUTES, minutes?.toString().orEmpty())
    }

    fun screenText(phraseKey: String): String = SCREEN.getValue(phraseKey)
}
