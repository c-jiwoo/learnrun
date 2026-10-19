package com.learnrun.core.data.repository

import android.database.sqlite.SQLiteException
import androidx.room.withTransaction
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest

// repository·sync가 열린 계정 DB에만 읽고 쓰게 하는 도구(data-model 16절 계정별 격리).

/** 열린 계정 DB로 [block]을 실행한다. 잠겨 있으면 Unauthenticated, Room 쓰기 실패는 Unavailable이다. */
internal suspend fun <T> UserDatabaseProvider.write(block: suspend (LearnRunDatabase, Id) -> DomainResult<T>): DomainResult<T> {
    val opened = current.value ?: return DomainResult.Failure(DomainError.Unauthenticated)
    return try {
        block(opened.database, opened.userId)
    } catch (_: SQLiteException) {
        DomainResult.Failure(DomainError.Unavailable())
    }
}

/** 계정이 바뀌면 새 DB를 다시 관찰한다. 잠겨 있으면 [locked]를 내보낸다. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun <T> UserDatabaseProvider.observeAccount(
    locked: Flow<T> = emptyFlow(),
    block: (LearnRunDatabase, Id) -> Flow<T>,
): Flow<T> = current.flatMapLatest { opened -> if (opened == null) locked else block(opened.database, opened.userId) }

/** [block]이 Failure를 돌려주면 그때까지 쓴 내용을 모두 되돌린다. */
internal suspend fun <T> LearnRunDatabase.transact(block: suspend () -> DomainResult<T>): DomainResult<T> =
    try {
        withTransaction {
            when (val result = block()) {
                is DomainResult.Success -> result
                is DomainResult.Failure -> throw Rollback(result)
            }
        }
    } catch (rollback: Rollback) {
        rollback.failure
    }

private class Rollback(
    val failure: DomainResult.Failure,
) : RuntimeException(null, null, false, false)
