package com.learnrun.run

import com.fasterxml.jackson.databind.ObjectMapper
import com.learnrun.shared.error.ValidationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

/**
 * `GET /me/runs`(openapi RunPage). change_log의 RUN 변경을 changeSeq 순서로 읽는다.
 * cursor는 계정에 묶인 opaque 문자열이고 (마지막으로 넘긴 changeSeq, 조회 상한)을 담는다.
 * 상한은 cursor 없이 시작한 첫 페이지에서 정하고, 끝까지 받으면 nextCursor는 그 상한 뒤부터 다음 증분 조회를 시작한다.
 */
@Service
class RunQueryService(
    private val runs: RunEntityRepository,
    private val jdbc: JdbcTemplate,
    private val objectMapper: ObjectMapper,
) {
    @Transactional(readOnly = true)
    fun page(
        userId: UUID,
        cursor: String?,
        limit: Int,
    ): RunPage {
        if (limit !in 1..MAX_LIMIT) throw ValidationException("limit은 1부터 ${MAX_LIMIT}까지예요.", mapOf("parameter" to "limit"))
        val position = cursor?.let { decode(userId, it) } ?: RunCursor(after = 0, upper = null)
        val upper = position.upper ?: latestSeq(userId)
        // run마다 이 구간의 마지막 변경 순서로 한 번만 넣는다. 다음 페이지의 run은 모두 그보다 뒤에 바뀐 것이다.
        val rows =
            jdbc.query(
                """
                SELECT entity_id, MAX(change_seq) AS seq
                FROM change_log
                WHERE user_id = ? AND entity_type = 'RUN' AND change_seq > ? AND change_seq <= ?
                GROUP BY entity_id
                ORDER BY seq
                LIMIT ?
                """.trimIndent(),
                { rs, _ -> rs.getObject("entity_id", UUID::class.java) to rs.getLong("seq") },
                userId,
                position.after,
                upper,
                limit + 1,
            )
        val hasMore = rows.size > limit
        val pageRows = rows.take(limit)
        val entities = runs.findByUserIdAndIdIn(userId, pageRows.map { it.first }).associateBy { it.id }
        val items = pageRows.mapNotNull { (id, _) -> entities[id]?.let(::view) }
        val next = if (hasMore) RunCursor(after = pageRows.last().second, upper = upper) else RunCursor(after = upper, upper = null)
        return RunPage(items = items, nextCursor = encode(userId, next), hasMore = hasMore)
    }

    fun view(run: RunEntity): RunView =
        RunView(
            id = run.id,
            userId = run.userId,
            contractVersion = run.contractVersion,
            start = objectMapper.readValue(run.startSnapshot, RunStart::class.java),
            tracking = run.tracking?.let { objectMapper.readValue(it, Tracking::class.java) },
            report = run.report?.let { objectMapper.readValue(it, Report::class.java) },
            judgement = run.judgement?.let { objectMapper.readValue(it, Judgement::class.java) },
            sectionRevisions = SectionRevisions(run.startRevision, run.trackingRevision, run.reportRevision, run.judgementRevision),
            revision = run.revision,
            updatedAt = run.updatedAt,
        )

    private fun latestSeq(userId: UUID): Long =
        jdbc.queryForObject("SELECT COALESCE(MAX(change_seq), 0) FROM change_log WHERE user_id = ?", Long::class.java, userId)!!

    private data class RunCursor(
        val after: Long,
        val upper: Long?,
    )

    private fun encode(
        userId: UUID,
        c: RunCursor,
    ): String {
        val raw = listOf(CURSOR_VERSION, accountTag(userId), c.after.toString(), c.upper?.toString() ?: "").joinToString(".")
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.toByteArray(Charsets.UTF_8))
    }

    // 다른 계정의 cursor나 고친 cursor는 400이다.
    private fun decode(
        userId: UUID,
        cursor: String,
    ): RunCursor {
        val invalid = ValidationException("cursor 형식이 맞지 않아요.", mapOf("parameter" to "cursor"))
        val raw = runCatching { String(Base64.getUrlDecoder().decode(cursor), Charsets.UTF_8) }.getOrNull() ?: throw invalid
        val parts = raw.split(".")
        if (parts.size != 4 || parts[0] != CURSOR_VERSION || parts[1] != accountTag(userId)) throw invalid
        val after = parts[2].toLongOrNull()?.takeIf { it >= 0 } ?: throw invalid
        val upper = if (parts[3].isEmpty()) null else parts[3].toLongOrNull()?.takeIf { it >= after } ?: throw invalid
        return RunCursor(after, upper)
    }

    private fun accountTag(userId: UUID): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest("runs-cursor:$userId".toByteArray(Charsets.UTF_8))
            .take(8)
            .joinToString("") { "%02x".format(it) }

    companion object {
        const val MAX_LIMIT = 100
        private const val CURSOR_VERSION = "r1"
    }
}
