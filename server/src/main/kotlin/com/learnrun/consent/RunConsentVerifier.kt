package com.learnrun.consent

import com.learnrun.run.RunStart
import com.learnrun.run.RunStartVerifier
import com.learnrun.shared.error.BusinessRuleException
import com.learnrun.shared.error.ErrorCodes
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * run start를 처음 저장하기 직전에 시작 snapshot의 동의 참조를 서버 이력으로 다시 본다(T123, research 7절).
 * - 같은 계정의 다른 종류 동의를 가리키면 정상 앱이 만들 수 없는 참조라 422로 거절한다.
 * - 서버가 모르는 id(ack 전 로컬 id·다른 계정 id), 시작보다 늦은 동의, 시작 때 이미 철회·구버전인 동의는
 *   run을 그대로 저장한다. 기록을 잃지 않게 하고, 전송은 [ConsentPolicyService]가 매번 이력으로 다시 막는다.
 * snapshot 값은 바꾸지 않는다(시작 조건 불변, data-model 6절).
 */
@Component
class RunConsentVerifier(
    private val policy: ConsentPolicyService,
) : RunStartVerifier {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun verify(
        userId: UUID,
        runId: UUID,
        start: RunStart,
    ) {
        ConsentKind.entries.forEach { kind ->
            val consentId = start.consentId(kind) ?: return@forEach
            when (val denial = policy.startDenial(userId, kind, consentId, start.startedAt)) {
                null -> {
                    Unit
                }

                ConsentDenial.KIND_MISMATCH -> {
                    throw BusinessRuleException(
                        ErrorCodes.CONSENT_REFERENCE_INVALID,
                        "달리기 시작 기록의 동의 참조가 맞지 않아요.",
                        mapOf("field" to field(kind), "reason" to denial.code),
                    )
                }

                else -> {
                    log.info("run {} 시작 동의 참조 {}: {}", runId, field(kind), denial.code)
                }
            }
        }
    }

    private fun field(kind: ConsentKind) =
        when (kind) {
            ConsentKind.AI_FEEDBACK -> "aiConsentId"
            ConsentKind.TRAINING -> "trainingConsentId"
        }
}
