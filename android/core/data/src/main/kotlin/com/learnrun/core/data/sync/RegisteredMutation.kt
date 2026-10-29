package com.learnrun.core.data.sync

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.domain.model.Id
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds
import retrofit2.Response

/**
 * 다른 spec이 001 outbox 전송 순서에 끼워 넣는 mutation 종류(T152). 첫 사용처는 002 온보딩 진행 상태(profile 바로 뒤)다.
 * - Hilt `@Binds @IntoSet`으로 `RegisteredMutation<*>`에 등록한다.
 * - 행은 [OutboxWriter.registered]로 넣는다. outbox `kind`는 [OutboxKind.REGISTERED], `section`은 [type]이다.
 * - [after] 종류 바로 뒤에 보낸다. 같은 종류 뒤에 여럿이 붙으면 [type] 이름 순서다. RUN 뒤는 run batch 전체를 보낸 뒤다.
 * - 401 갱신·실패 분류(RETRY·CONFLICT·REJECTED)·backoff·뒤 순서 멈춤은 001 종류와 같이 [SyncCoordinatorImpl]이 한다.
 */
abstract class RegisteredMutation<T : Any> {
    /** outbox `section`에 넣는 종류 이름. 등록한 종류끼리 겹치면 안 된다. */
    abstract val type: String

    abstract val after: SyncOrderAnchor

    /** 선행 데이터가 아직 서버에 없으면 PENDING 그대로 두고 다음 동기화 때 다시 판단한다. */
    open suspend fun isReady(
        db: LearnRunDatabase,
        userId: Id,
        row: OutboxEntity,
    ): Boolean = true

    /**
     * 행을 요청으로 바꾼다. payload를 못 읽으면 IllegalArgumentException(SerializationException 포함)을 던진다.
     * 그 행만 REJECTED로 격리한다. baseRevision처럼 보낼 때 정하는 값은 여기서 db를 읽어 정한다.
     */
    abstract suspend fun prepare(
        db: LearnRunDatabase,
        userId: Id,
        row: OutboxEntity,
    ): suspend () -> Response<T>

    /** 성공 응답을 반영한다. outbox 행은 이미 지웠고, 같은 트랜잭션 안에서 부른다. */
    abstract suspend fun ack(
        db: LearnRunDatabase,
        userId: Id,
        row: OutboxEntity,
        body: T,
    )
}

/** 등록한 종류를 어느 종류 바로 뒤에 보낼지. */
sealed interface SyncOrderAnchor {
    /** 001 종류(동의·profile·기반 상태·run batch) 뒤. */
    data class Kind(
        val kind: OutboxKind,
    ) : SyncOrderAnchor

    /** 다른 등록 종류 뒤. */
    data class Registered(
        val type: String,
    ) : SyncOrderAnchor
}

/** 등록한 종류가 없어도 빈 Set을 주입한다. */
@Module
@InstallIn(SingletonComponent::class)
abstract class RegisteredMutationModule {
    @Multibinds
    abstract fun registeredMutations(): Set<RegisteredMutation<*>>
}
