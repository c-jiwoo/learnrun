package com.learnrun.shared.sync

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import com.learnrun.shared.error.ConflictException
import com.learnrun.shared.error.ErrorCodes
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import java.security.MessageDigest
import java.time.Clock
import java.time.ZoneOffset
import java.util.UUID

data class LedgerResult<T>(
    val response: T,
    // 같은 mutationId·body 재전송이면 true. 이때는 변경·이벤트 발행을 다시 하지 않는다.
    val duplicate: Boolean,
)

/**
 * sync_mutations 멱등 처리(data-model 16절).
 * - (userId, mutationId)가 처음이면 [apply]를 실행하고 응답(ack)을 같은 트랜잭션에 저장한다.
 * - 같은 mutationId·같은 body면 저장한 응답을 그대로 돌려준다.
 * - 같은 mutationId인데 body나 endpoint(scope)가 다르면 409 MUTATION_CONFLICT.
 * [apply]가 예외로 끝나면 트랜잭션과 함께 기록도 남지 않는다.
 */
@Service
class MutationLedger(
    private val jdbc: JdbcTemplate,
    objectMapper: ObjectMapper,
    private val changeLog: ChangeLogService,
    private val clock: Clock,
) {
    private val mapper: ObjectMapper = objectMapper.copy().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true)

    fun <T : Any> execute(
        userId: UUID,
        mutationId: UUID,
        scope: String,
        payload: Any,
        responseType: Class<T>,
        apply: () -> T,
    ): LedgerResult<T> {
        requireTransaction()
        changeLog.lockAccount(userId)
        val hash = payloadHash(payload)
        val stored = find(userId, mutationId)
        if (stored != null) {
            if (stored.scope != scope || stored.payloadHash != hash) {
                throw ConflictException(
                    ErrorCodes.MUTATION_CONFLICT,
                    "같은 mutationId로 다른 요청이 이미 처리됐어요.",
                    mapOf("mutationId" to mutationId.toString()),
                )
            }
            return LedgerResult(mapper.readValue(stored.responseBody, responseType), duplicate = true)
        }
        val response = apply()
        jdbc.update(
            """
            INSERT INTO sync_mutations (user_id, mutation_id, scope, payload_hash, response_status, response_body, created_at)
            VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?)
            """.trimIndent(),
            userId,
            mutationId,
            scope,
            hash,
            200,
            mapper.writeValueAsString(response),
            clock.instant().atOffset(ZoneOffset.UTC),
        )
        return LedgerResult(response, duplicate = false)
    }

    fun payloadHash(payload: Any): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(payload))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun find(
        userId: UUID,
        mutationId: UUID,
    ): StoredMutation? =
        jdbc
            .query(
                "SELECT scope, payload_hash, response_body FROM sync_mutations WHERE user_id = ? AND mutation_id = ?",
                { rs, _ -> StoredMutation(rs.getString("scope"), rs.getString("payload_hash"), rs.getString("response_body")) },
                userId,
                mutationId,
            ).firstOrNull()

    private data class StoredMutation(
        val scope: String,
        val payloadHash: String,
        val responseBody: String,
    )
}
