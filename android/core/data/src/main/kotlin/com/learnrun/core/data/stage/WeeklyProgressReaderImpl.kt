package com.learnrun.core.data.stage

import androidx.room.withTransaction
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toId
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.stage.RunRef
import com.learnrun.core.domain.stage.WeekCalendar
import com.learnrun.core.domain.stage.WeeklyProgress
import com.learnrun.core.domain.stage.WeeklyProgressReader
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject

class WeeklyProgressReaderImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val clock: Clock,
    ) : WeeklyProgressReader {
        override fun observeThisWeek(): Flow<WeeklyProgress?> =
            databases
                .observeAccount(locked = flowOf(null)) { db, userId ->
                    db.invalidationTracker
                        .createFlow("stage_states", "weekly_run_guides", "weekly_run_guide_runs")
                        .map {
                            db.withTransaction {
                                if (db.stageDao().getStage(userId.toString()) == null) return@withTransaction null
                                // guide가 바뀔 때마다 현재 시간대와 주를 다시 읽는다. 자정 tick은 T030에서 연결한다.
                                val week = WeekCalendar.weekOf(clock.now(), clock.zoneId())
                                db.weeklyRunGuideDao().get(userId.toString(), week)?.let { stored ->
                                    WeeklyProgress(stored.guide.weekStart, stored.completedRuns, stored.guide.weeklyFrequency)
                                }
                            }
                        }
                }.distinctUntilChanged()

        override suspend fun completedRuns(week: LocalDate): List<RunRef> {
            val opened = databases.current.value ?: return emptyList()
            val db = opened.database
            val userId = opened.userId.toString()
            return db.withTransaction {
                val guide = db.weeklyRunGuideDao().get(userId, RunCalendar.belongingWeekOf(week))
                guide?.recognizedRunIds?.map { runId ->
                    val run = db.runDao().getRun(runId)?.takeIf { it.userId == userId }
                    RunRef(runId.toId(), run?.startedAt)
                } ?: emptyList()
            }
        }

        override suspend fun frequencyAt(week: LocalDate): Int? {
            val opened = databases.current.value ?: return null
            return opened.database
                .weeklyRunGuideDao()
                .get(opened.userId.toString(), RunCalendar.belongingWeekOf(week))
                ?.guide
                ?.weeklyFrequency
        }

        override suspend fun firstCountingWeek(): LocalDate? {
            val opened = databases.current.value ?: return null
            val db = opened.database
            val userId = opened.userId.toString()
            return db.withTransaction {
                if (db.stageDao().getStage(userId) == null) return@withTransaction null
                db.query("SELECT MIN(week_start) FROM weekly_run_guides WHERE user_id = ?", arrayOf(userId)).use { rows ->
                    if (rows.moveToFirst() && !rows.isNull(0)) LocalDate.parse(rows.getString(0)) else null
                }
            }
        }
    }
