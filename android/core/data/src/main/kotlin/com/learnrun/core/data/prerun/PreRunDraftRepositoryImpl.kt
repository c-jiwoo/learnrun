package com.learnrun.core.data.prerun

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.prerun.room.toEntity
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.prerun.PreRunConfig
import com.learnrun.core.domain.prerun.PreRunDraftRepository
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.PreRunMode
import java.time.Instant
import javax.inject.Inject

/** Room에 계정별 준비 초안 한 행을 저장하고 30분 만료·화면 이탈 정리를 적용한다. */
class PreRunDraftRepositoryImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val clock: Clock,
    ) : PreRunDraftRepository {
        override suspend fun get(): DomainResult<PreRunDraft?> =
            databases.write { db, userId ->
                db.transact {
                    val dao = db.preRunDraftDao()
                    val stored = dao.get(userId.toString()) ?: return@transact DomainResult.Success(null)
                    val draft = stored.toDomain()
                    // 체크인 전 초안(화면을 떠나며 안내 기록만 남긴 초안 포함)은 마지막 저장 뒤 30분이 지나면 버린다.
                    val keptFrom = draft.checkInCompletedAt ?: draft.updatedAt
                    if (keptFrom.plusMillis(PreRunConfig.DRAFT_RETENTION_MS).isBefore(clock.now())) {
                        dao.delete(userId.toString())
                        DomainResult.Success(null)
                    } else {
                        DomainResult.Success(draft)
                    }
                }
            }

        override suspend fun save(draft: PreRunDraft): DomainResult<Unit> =
            databases.write { db, userId ->
                if (draft.userId != userId) {
                    return@write DomainResult.Failure(DomainError.Validation(ValidationCodes.MISMATCH, "userId"))
                }
                db.preRunDraftDao().upsert(draft.copy(updatedAt = clock.now()).toEntity())
                DomainResult.Success(Unit)
            }

        override suspend fun discardOnExit(): DomainResult<Unit> =
            databases.write { db, userId ->
                db.transact {
                    val dao = db.preRunDraftDao()
                    val draft = dao.get(userId.toString())?.toDomain()
                    if (draft != null && (draft.mode == PreRunMode.ASSESSMENT || draft.checkInCompletedAt == null)) {
                        if (draft.windNoticeShownAt == null && draft.gpsJumpNoticeShownAt == null) {
                            dao.delete(userId.toString())
                        } else {
                            // 답과 선택은 버리고 강풍·GPS 안내를 보인 기록만 남긴다. 재진입해도 같은 준비에서 안내를 다시 띄우지 않는다(SC-005).
                            dao.upsert(draft.withNoticesOnly(clock.now()).toEntity())
                        }
                    }
                    DomainResult.Success(Unit)
                }
            }

        override suspend fun complete(): DomainResult<Unit> =
            databases.write { db, userId ->
                db.preRunDraftDao().delete(userId.toString())
                DomainResult.Success(Unit)
            }
    }

private fun PreRunDraft.withNoticesOnly(now: Instant): PreRunDraft =
    copy(
        selectionKind = null,
        selectionLowerStage = null,
        selectionChallengeTarget = null,
        pain = null,
        painAreas = emptySet(),
        fatigue = null,
        checkInCompletedAt = null,
        runMode = null,
        phonePosition = null,
        painNoticeShownAt = null,
        updatedAt = now,
    )
