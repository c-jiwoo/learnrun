package com.learnrun.feature.fatigue

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.CheckInSummary
import com.learnrun.core.domain.fatigue.FatigueContext
import com.learnrun.core.domain.fatigue.FatigueEvaluationRepository
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.RunQuery
import com.learnrun.core.domain.port.RunRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * 출발 때 한 번 [FatigueContext]를 만든다(research 5절). 이번 체크인, 직전 종료 기록의 체감 강도,
 * 직전 스테이지 달리기(MAINTENANCE·CHALLENGE)의 통과 여부, 프로필 경험·생년을 읽는다. 달리는 중 다시 읽지 않는다.
 */
class FatigueContextLoader
    @Inject
    constructor(
        private val runs: RunRepository,
        private val profiles: ProfileRepository,
    ) {
        suspend fun load(runId: RunId): DomainResult<FatigueContext> {
            val run =
                runs.observe(runId).first()
                    ?: return DomainResult.Failure(DomainError.Conflict(FatigueEvaluationRepository.RUN_NOT_FOUND))
            val profile = profiles.observe().first()
            val previous =
                runs
                    .observePage(RunQuery(beforeStartedAt = run.startedAt, limit = PREVIOUS_LOOKUP_LIMIT))
                    .first()
                    .filter { it.id != run.id && !it.inProgress }
            return DomainResult.Success(
                FatigueContext(
                    runId = run.id,
                    runKind = run.kind,
                    mode = run.mode,
                    startedAt = run.startedAt,
                    experience = profile.experience,
                    birthYear = profile.birthYear,
                    checkIn = run.checkIn?.let { CheckInSummary(pain = it.pain, fatigue = it.fatigue) },
                    previousPerceivedExertion = previous.firstOrNull()?.report?.perceivedExertion,
                    previousStagePassed = previous.firstOrNull { it.kind in STAGE_KINDS }?.report?.passed,
                ),
            )
        }

        private companion object {
            // 최근 기록부터 본다. 직전 스테이지 달리기가 이 안에 없으면 민감 조건에서 뺀다.
            const val PREVIOUS_LOOKUP_LIMIT = 20
            val STAGE_KINDS = setOf(RunKind.MAINTENANCE, RunKind.CHALLENGE)
        }
    }
