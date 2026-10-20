package com.learnrun.core.data.prerun

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.prerun.room.toEntity
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.prerun.PreRunDraftRepository
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.PreRunMode
import java.time.Duration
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
                    val completedAt = draft.checkInCompletedAt
                    if (completedAt != null && completedAt.plus(CHECK_IN_RETENTION).isBefore(clock.now())) {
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
                    val draft = dao.get(userId.toString())
                    if (draft != null && (draft.mode == PreRunMode.ASSESSMENT || draft.checkInCompletedAt == null)) {
                        dao.delete(userId.toString())
                    }
                    DomainResult.Success(Unit)
                }
            }

        override suspend fun complete(): DomainResult<Unit> =
            databases.write { db, userId ->
                db.preRunDraftDao().delete(userId.toString())
                DomainResult.Success(Unit)
            }

        private companion object {
            val CHECK_IN_RETENTION: Duration = Duration.ofMinutes(30)
        }
    }
