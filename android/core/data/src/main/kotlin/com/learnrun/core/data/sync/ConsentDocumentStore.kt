package com.learnrun.core.data.sync

import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.consent.ConsentDocument
import com.learnrun.core.domain.model.consent.ConsentKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * `GET /consent-documents`로 받은 현재 문구(T124). 계정과 상관없는 공개 문구라 계정 DB가 아닌 메모리에 둔다.
 * 새 버전은 서버에서만 발효되므로 앱을 실행할 때마다 다시 받는다(FR-015). 못 받으면 이전 값을 그대로 둔다.
 * 옛 문구라 지운 동의의 재동의 표시([reconsent])도 문구 버전과 같이 효력 계산에 쓰여 여기서 같이 들고 있는다.
 */
@Singleton
class ConsentDocumentStore
    @Inject
    constructor(
        private val api: FoundationApi,
        val reconsent: ReconsentMarks = ReconsentMarks(),
    ) {
        private val state = MutableStateFlow<List<ConsentDocument>>(emptyList())

        val documents: StateFlow<List<ConsentDocument>> = state.asStateFlow()

        fun currentVersions(): Map<ConsentKind, String> = state.value.associate { it.kind to it.textVersion }

        suspend fun refresh(): DomainResult<List<ConsentDocument>> {
            val response =
                try {
                    api.getConsentDocuments()
                } catch (_: IOException) {
                    return DomainResult.Failure(DomainError.Offline)
                }
            val body = response.body()
            if (!response.isSuccessful || body == null) return DomainResult.Failure(DomainError.Unavailable())
            // 모르는 종류(나중 spec이 더한 항목)는 건너뛴다.
            val documents =
                body.mapNotNull { dto ->
                    val kind = ConsentKind.entries.firstOrNull { it.name == dto.kind } ?: return@mapNotNull null
                    ConsentDocument(kind, dto.textVersion, dto.effectiveAt, dto.requiredForSignup, dto.text)
                }
            state.value = documents
            return DomainResult.Success(documents)
        }
    }
