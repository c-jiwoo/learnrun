package com.learnrun.core.data.stage

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.stage.JourneyGoalProfileSync
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.logging.Logger

/**
 * 002 T187: 2026-11-09 이전 규칙으로 만든 늘리기·줄이기 여정이 있는데 프로필 최종 목표가 비어 있으면 여정 목표로 한 번 채운다.
 * 규칙은 [JourneyGoalProfileSync]에 있고, 저장은 002 [ProfileRepository.patch]라 PATCH outbox로 서버에 보낸다.
 * 004 여정 전환은 프로필 최종 목표가 사다리 journeyGoal과 같으면 같은 여정으로 보므로 이 맞춤으로 여정이 바뀌지 않는다.
 * 계정 DB가 열리거나 프로필·스테이지 상태가 바뀔 때마다 [reconcile]하며, 이미 채웠으면 아무것도 쓰지 않는다.
 */
class JourneyGoalProfileReconciler(
    private val databases: UserDatabaseProvider,
    private val profiles: ProfileRepository,
    private val scope: CoroutineScope,
) {
    /** app이 시작할 때 한 번 건다. */
    fun install() {
        scope.launch {
            databases
                .observeAccount { db, userId ->
                    combine(
                        db.userProfileDao().observe(userId.toString()),
                        db.stageDao().observeStage(userId.toString()),
                    ) { profile, stage ->
                        Triple(profile?.axis, profile?.goal, stage?.ladderId)
                    }
                }.distinctUntilChanged()
                .collect {
                    try {
                        (reconcile() as? DomainResult.Failure)?.let { logger.warning("여정 목표 프로필 맞춤 실패: ${it.error}") }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logger.warning("여정 목표 프로필 맞춤 실패: ${e.javaClass.simpleName}")
                    }
                }
        }
    }

    /** 맞췄으면 true, 맞출 것이 없으면 false다. 읽기와 프로필 저장을 한 트랜잭션에 묶는다. */
    suspend fun reconcile(): DomainResult<Boolean> =
        databases.write { db, userId ->
            db.transact {
                val owner = userId.toString()
                val profile = db.userProfileDao().get(owner)?.toDomain() ?: return@transact DomainResult.Success(false)
                val ladder =
                    db.stageDao().getStage(owner)?.toDomain()?.let { state ->
                        db.stageLadderDao().get(state.ladderId.toString())?.toDomain()
                    }
                val patch = JourneyGoalProfileSync.patchFor(profile, ladder) ?: return@transact DomainResult.Success(false)
                profiles.patch(patch).map { true }
            }
        }

    private companion object {
        val logger: Logger = Logger.getLogger(JourneyGoalProfileReconciler::class.java.name)
    }
}
