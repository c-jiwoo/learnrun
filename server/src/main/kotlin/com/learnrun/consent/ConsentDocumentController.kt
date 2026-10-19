package com.learnrun.consent

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Clock
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

data class ConsentDocument(
    val kind: ConsentKind,
    val textVersion: String,
    val effectiveAt: Instant,
    val requiredForSignup: Boolean,
    val text: String,
)

/** 종류별로 지금 발효 중인 문구(발효 시각이 가장 늦은 행)를 고른다. 가입 동의 단계가 이 버전을 쓴다. */
@Service
class ConsentDocumentService(
    private val jdbc: JdbcTemplate,
    private val clock: Clock,
) {
    @Transactional(readOnly = true)
    fun current(): List<ConsentDocument> = at(clock.instant())

    /** [at] 시각에 발효 중이던 문구. 시작 snapshot의 동의가 그때 현재 버전이었는지 볼 때 쓴다. */
    @Transactional(readOnly = true)
    fun at(at: Instant): List<ConsentDocument> =
        jdbc.query(
            """
            SELECT DISTINCT ON (kind) kind, text_version, effective_at, required_for_signup, body
            FROM consent_documents
            WHERE effective_at <= ?
            ORDER BY kind, effective_at DESC, text_version DESC
            """.trimIndent(),
            { rs, _ ->
                ConsentDocument(
                    kind = ConsentKind.valueOf(rs.getString("kind")),
                    textVersion = rs.getString("text_version"),
                    effectiveAt = rs.getObject("effective_at", OffsetDateTime::class.java).toInstant(),
                    requiredForSignup = rs.getBoolean("required_for_signup"),
                    text = rs.getString("body"),
                )
            },
            at.atOffset(ZoneOffset.UTC),
        )

    fun currentVersion(kind: ConsentKind): ConsentDocument? = current().firstOrNull { it.kind == kind }

    fun versionAt(
        kind: ConsentKind,
        at: Instant,
    ): ConsentDocument? = at(at).firstOrNull { it.kind == kind }
}

@RestController
@RequestMapping("/api/v1")
class ConsentDocumentController(
    private val service: ConsentDocumentService,
) {
    @GetMapping("/consent-documents")
    fun currentDocuments(): List<ConsentDocument> = service.current()
}
