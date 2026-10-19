package com.learnrun.core.domain.model.consent

import com.learnrun.core.domain.model.Id
import java.time.Instant

enum class ConsentStatus {
    GRANTED,
    WITHDRAWN,
    NOT_GRANTED,
    RECONSENT_REQUIRED,
}

/** 종류별 현재 효력. GRANTED일 때만 [consentId]가 외부 전송 근거가 된다. */
data class EffectiveConsent(
    val kind: ConsentKind,
    val status: ConsentStatus,
    val consentId: Id?,
    // 철회했지만 서버에 아직 반영되지 않아 동기화 대기를 보여 줘야 한다.
    val awaitingSync: Boolean,
)

/** 동의 효력(openapi ConsentView.effective). */
data class ConsentState(
    val effective: Map<ConsentKind, EffectiveConsent>,
) {
    fun of(kind: ConsentKind): EffectiveConsent = effective[kind] ?: EffectiveConsent(kind, ConsentStatus.NOT_GRANTED, null, false)

    fun isGranted(kind: ConsentKind): Boolean = of(kind).status == ConsentStatus.GRANTED

    /** 달리기 시작 때 복사하는 동의 참조. 이후 동의를 바꿔도 이 값은 바뀌지 않는다. */
    fun snapshot(): ConsentSnapshot =
        ConsentSnapshot(
            aiConsentId = of(ConsentKind.AI_FEEDBACK).takeIf { it.status == ConsentStatus.GRANTED }?.consentId,
            trainingConsentId = of(ConsentKind.TRAINING).takeIf { it.status == ConsentStatus.GRANTED }?.consentId,
        )

    companion object {
        /**
         * 이력과 현재 문구 버전으로 효력을 계산한다(data-model 14절).
         * 종류별 가장 최근 동의 행을 기준으로, 철회됐으면 WITHDRAWN, 현재 버전이 아니면 RECONSENT_REQUIRED다.
         * [currentVersions]에 없는 종류는 버전 비교를 하지 않는다.
         * [reconsentSince]는 옛 문구라 서버가 거절해 지운 동의의 기기 동의 시각이다. 그 뒤 동의 행이 없으면
         * 동의 id 없이 RECONSENT_REQUIRED로 보고 현재 문구로 다시 묻는다.
         */
        fun from(
            records: List<ConsentRecord>,
            currentVersions: Map<ConsentKind, String>,
            reconsentSince: Map<ConsentKind, Instant> = emptyMap(),
        ): ConsentState =
            ConsentState(
                ConsentKind.entries.associateWith { kind ->
                    val latest = records.filter { it.kind == kind }.maxWithOrNull(LATEST_FIRST)
                    val currentVersion = currentVersions[kind]
                    val dropped = reconsentSince[kind]
                    when {
                        dropped != null && (latest == null || (latest.withdrawn && latest.agreedAt < dropped)) -> {
                            EffectiveConsent(kind, ConsentStatus.RECONSENT_REQUIRED, null, false)
                        }

                        latest == null -> {
                            EffectiveConsent(kind, ConsentStatus.NOT_GRANTED, null, false)
                        }

                        latest.withdrawn -> {
                            EffectiveConsent(kind, ConsentStatus.WITHDRAWN, latest.id, latest.withdrawalAwaitingSync)
                        }

                        currentVersion != null && latest.textVersion != currentVersion -> {
                            EffectiveConsent(kind, ConsentStatus.RECONSENT_REQUIRED, latest.id, false)
                        }

                        else -> {
                            EffectiveConsent(kind, ConsentStatus.GRANTED, latest.id, false)
                        }
                    }
                },
            )

        // 서버 ConsentPolicyService와 같은 순서다. 시각이 같으면 id 문자열이 큰 행을 최신으로 본다.
        private val LATEST_FIRST: Comparator<ConsentRecord> =
            compareBy<ConsentRecord>({ it.agreedAt }, { it.serverReceivedAt }, { it.id.toString() })
    }
}

/** 달리기 시작 당시 유효 동의 참조. 미동의는 null이다. */
data class ConsentSnapshot(
    val aiConsentId: Id?,
    val trainingConsentId: Id?,
)
