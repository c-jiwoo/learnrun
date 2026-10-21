package com.learnrun.core.data.stage

import androidx.room.withTransaction
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.stage.NextRunKindReader
import com.learnrun.core.domain.stage.RunKindOfDay
import com.learnrun.core.domain.stage.WeeklyPlanner
import com.learnrun.core.domain.stage.model.RunSlotKind
import java.time.LocalDate
import javax.inject.Inject

class NextRunKindReaderImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
    ) : NextRunKindReader {
        private val planner = WeeklyPlanner()

        override suspend fun nextDefaultKind(today: LocalDate): RunKindOfDay? {
            val opened = databases.current.value ?: return null
            val db = opened.database
            val userId = opened.userId.toString()
            return db.withTransaction {
                val stage = db.stageDao().getStage(userId) ?: return@withTransaction null
                val guide =
                    db.weeklyRunGuideDao().get(userId, RunCalendar.belongingWeekOf(today)) ?: return@withTransaction null
                when (planner.nextDefaultKind(guide.guide.weeklyFrequency, guide.completedRuns)) {
                    RunSlotKind.MAINTENANCE -> {
                        RunKindOfDay.MAINTENANCE
                    }

                    RunSlotKind.CHALLENGE -> {
                        if (stage.challengeGoal == null) RunKindOfDay.MAINTENANCE else RunKindOfDay.CHALLENGE
                    }

                    RunSlotKind.INTERVAL -> {
                        RunKindOfDay.INTERVAL
                    }
                }
            }
        }
    }
