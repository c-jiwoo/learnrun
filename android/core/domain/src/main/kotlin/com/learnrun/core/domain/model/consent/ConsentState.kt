package com.learnrun.core.domain.model.consent

import com.learnrun.core.domain.model.Id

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
         */
        fun from(
            records: List<ConsentRecord>,
            currentVersions: Map<ConsentKind, String>,
        ): ConsentState =
            ConsentState(
                ConsentKind.entries.associateWith { kind ->
                    val latest =
                        records
                            .filter { it.kind == kind }
                            // 시각이 같으면 목록에서 뒤에 있는(나중에 넣은) 행을 최신으로 본다.
                            .sortedWith(compareBy<ConsentRecord> { it.agreedAt }.thenBy { it.serverReceivedAt })
                            .lastOrNull()
                    val currentVersion = currentVersions[kind]
                    when {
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
    }
}

/** 달리기 시작 당시 유효 동의 참조. 미동의는 null이다. */
data class ConsentSnapshot(
    val aiConsentId: Id?,
    val trainingConsentId: Id?,
)
