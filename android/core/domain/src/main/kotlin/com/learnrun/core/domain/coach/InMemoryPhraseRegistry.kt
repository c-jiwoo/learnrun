package com.learnrun.core.domain.coach

import com.learnrun.core.domain.port.PhraseRegistry

class InMemoryPhraseRegistry : PhraseRegistry {
    private val phrases = LinkedHashMap<String, RegisteredPhrase>()

    @Synchronized
    override fun register(
        phraseKey: String,
        text: String,
        channel: CoachChannel,
    ) {
        require(phraseKey.isNotBlank()) { "phraseKey가 비어 있다" }
        require(text.isNotBlank()) { "$phraseKey 문구가 비어 있다" }
        require(phraseKey !in phrases) { "$phraseKey 는 이미 등록된 phrase key다" }
        phrases[phraseKey] = RegisteredPhrase(phraseKey, text, channel)
    }

    @Synchronized
    override fun find(phraseKey: String): RegisteredPhrase? = phrases[phraseKey]

    @Synchronized
    override fun all(): List<RegisteredPhrase> = phrases.values.toList()
}
