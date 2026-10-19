package com.learnrun.core.domain.port

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.RegisteredPhrase

// 각 spec(006·007·008·010·012 등)이 코치 문구를 등록하는 곳. checkCoachPhrases가 등록된 문구 전부를 검사한다.
interface PhraseRegistry {
    // 같은 phraseKey를 다시 등록하면 IllegalArgumentException을 던진다.
    fun register(
        phraseKey: String,
        text: String,
        channel: CoachChannel,
    )

    fun find(phraseKey: String): RegisteredPhrase?

    fun all(): List<RegisteredPhrase>
}
