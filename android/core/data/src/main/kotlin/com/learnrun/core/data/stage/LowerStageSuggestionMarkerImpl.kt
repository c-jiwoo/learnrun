package com.learnrun.core.data.stage

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.data.stage.remote.StageOutbox
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.stage.LowerStageSuggestionMarker
import com.learnrun.core.domain.stage.WeeklyPlanner
import java.time.LocalDate
import javax.inject.Inject

class LowerStageSuggestionMarkerImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val clock: Clock,
        private val stageOutbox: StageOutbox? = null,
    ) : LowerStageSuggestionMarker {
        private val planner = WeeklyPlanner()

        override suspend fun markShown(
            ladderId: Id,
            currentStageNumber: Int,
            weekStart: LocalDate,
        ): DomainResult<Unit> =
            databases.write { db, userId ->
                db.transact {
                    val success = DomainResult.Success(Unit)
                    if (databases.current.value?.let { it.database === db && it.userId == userId } != true) {
                        return@transact success
                    }
                    val owner = userId.toString()
                    val state = db.stageDao().getStage(owner)?.toDomain() ?: return@transact success
                    if (state.userId != userId || state.ladderId != ladderId || state.currentStageNumber != currentStageNumber) {
                        return@transact success
                    }
                    val guide = db.weeklyRunGuideDao().get(owner, weekStart)?.toDomain() ?: return@transact success
                    val now = clock.now()
                    val zone = clock.zoneId()
                    val evaluationClock =
                        object : Clock {
                            override fun now() = now

                            override fun zoneId() = zone
                        }
                    if (planner.shouldSuggestLowerStage(state, guide, evaluationClock) &&
                        databases.current.value?.let { it.database === db && it.userId == userId } == true
                    ) {
                        db.weeklyRunGuideDao().markLowerStageSuggested(owner, weekStart, now)
                        stageOutbox?.guide(db, userId, weekStart)
                    }
                    success
                }
            }
    }
