package com.learnrun.core.domain.model.consent

import java.time.Instant

/** 지금 발효 중인 동의 문구(openapi ConsentDocument, 서버 consent_documents). 재동의 화면이 본문을 보여 준다. */
data class ConsentDocument(
    val kind: ConsentKind,
    val textVersion: String,
    val effectiveAt: Instant,
    val requiredForSignup: Boolean,
    val text: String,
)
