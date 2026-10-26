package com.learnrun.core.data.engagement

import androidx.room.withTransaction
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.engagement.room.StreakStateEntity
import com.learnrun.core.data.engagement.room.StreakWeekEntity
import com.learnrun.core.data.stage.RunFinalizedHook
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.engagement.StreakCalculator
import com.learnrun.core.domain.engagement.StreakInput
import com.learnrun.core.domain.engagement.StreakResult
import com.learnrun.core.domain.engagement.StreakWeek
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.stage.WeeklyProgressReader
import java.time.LocalDate
import javax.inject.Inject

/**
 * 연속 기록 판정을 돌려 `streak_weeks`·`streak_state`를 갱신한다(research R3·R4, T039).
 * 004 판정 확정 트랜잭션 안에서 [RunFinalizedHook]으로 불려 결과 화면을 닫고 홈·011로 갈 때 이미 늘어난 값이 Room에 있다(FR-007).
 * 앱 시작·날짜 변경·복원 때도 같은 계산을 다시 돌린다. 같은 입력이면 같은 결과라 여러 번 불려도 된다(FR-012).
 */
class StreakEvaluator
    @Inject
    constructor(
        private val reader: WeeklyProgressReader,
        private val clock: Clock,
        private val arrivals: RunArrivalRecorder = RunArrivalRecorder(),
    ) : RunFinalizedHook {
        override suspend fun onFinalized(
            db: LearnRunDatabase,
            run: RunRecord,
            measurement: MeasurementResult?,
        ) {
            evaluate(db, run.userId)
        }

        suspend fun evaluate(
            db: LearnRunDatabase,
            userId: Id,
        ): StreakResult =
            db.withTransaction {
                val dao = db.streakDao()
                val uid = userId.toString()
                val stored = dao.weeks(uid).map { it.toDomain() }
                val state = dao.state(uid)
                val now = clock.now()
                val zone = clock.zoneId()
                val thisWeek = RunCalendar.belongingWeekOf(RunCalendar.localDateOf(now, zone))
                val first = listOfNotNull(reader.firstCountingWeek(), stored.minOfOrNull { it.weekStart }).minOrNull()

                val completed = mutableMapOf<LocalDate, List<Id>>()
                val frequency = mutableMapOf<LocalDate, Int>()
                var week = first
                while (week != null && !week.isAfter(thisWeek)) {
                    completed[week] = reader.completedRuns(week).map { it.runId }
                    reader.frequencyAt(week)?.let { frequency[week!!] = it }
                    week = week.plusWeeks(1)
                }
                val arrived = arrivals.arrivals(db, completed.values.flatten().toSet(), now)

                val result =
                    StreakCalculator.evaluate(
                        StreakInput(stored, completed, frequency, arrived, first, state?.bestStreak ?: 0, now, zone),
                    )
                if (result.changed.isNotEmpty()) dao.upsertWeeks(result.changed.map { it.toEntity(uid) })
                dao.upsertState(
                    StreakStateEntity(
                        userId = uid,
                        currentStreak = result.current,
                        bestStreak = result.best,
                        lastEvaluatedWeek = result.lastEvaluatedWeek,
                        lastSuccessWeek = result.lastSuccessWeek,
                        thisWeekStart = thisWeek,
                        // 화면의 이번 주 완료 수는 004 값 그대로다(FR-006).
                        thisWeekCompleted = completed[thisWeek]?.size ?: 0,
                        thisWeekFrequency = result.weeks.firstOrNull { it.weekStart == thisWeek }?.weeklyFrequency ?: frequency[thisWeek],
                        goalCardShownWeek = state?.goalCardShownWeek,
                        computedAt = now,
                        bestPending = (state?.bestPending ?: false) || result.best > (state?.bestStreak ?: 0),
                    ),
                )
                result
            }
    }

internal fun StreakWeekEntity.toDomain() =
    StreakWeek(weekStart, weeklyFrequency, completedCount, success, state, zoneId, closesAt, evaluatedAt, syncState)

internal fun StreakWeek.toEntity(
    userId: String,
    revision: Long? = null,
) = StreakWeekEntity(userId, weekStart, weeklyFrequency, completedCount, success, state, zoneId, closesAt, evaluatedAt, syncState, revision)
