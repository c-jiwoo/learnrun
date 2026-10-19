package com.learnrun.core.domain.coach

import com.learnrun.core.domain.port.PhraseRegistry

// spec별 문구 묶음. 예: object TrackingPhrases : PhraseSource { override fun registerTo(registry) { registry.register(...) } }
fun interface PhraseSource {
    fun registerTo(registry: PhraseRegistry)
}
