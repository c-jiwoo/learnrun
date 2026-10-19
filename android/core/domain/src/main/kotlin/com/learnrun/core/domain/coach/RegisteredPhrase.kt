package com.learnrun.core.domain.coach

data class RegisteredPhrase(
    val phraseKey: String,
    val text: String,
    val channel: CoachChannel,
)
