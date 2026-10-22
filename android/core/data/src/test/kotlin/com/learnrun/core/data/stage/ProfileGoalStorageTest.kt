package com.learnrun.core.data.stage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProfileGoalStorageTest {
    @Test
    fun knownNullGoalAndLegacyUnknownRemainDistinctAfterReopening() =
        runTest {
            val context: Context = ApplicationProvider.getApplicationContext()
            val user = Id(UUID.randomUUID())
            val provider = UserDatabaseProvider(context)
            val now = Instant.parse("2026-10-19T00:00:00Z")
            val clock = FixedClock(now, ZoneId.of("Asia/Seoul"))
            try {
                val database = provider.open(user)
                val snapshots =
                    listOf(
                        null,
                        AppliedProfileGoal.from(Axis.DURATION, null),
                        AppliedProfileGoal.from(Axis.DURATION, Goal(Axis.DURATION, durationMs = 3600000)),
                    )
                val ladders =
                    snapshots.map { snapshot ->
                        LadderCalculator()
                            .create(
                                LadderSource.GOAL_CHANGE,
                                Axis.DURATION,
                                null,
                                Goal(Axis.DURATION, durationMs = 1200000),
                                PaceRange(345.0, 375.0),
                                9,
                                LadderBasis(user, basisRunId = Id(UUID.randomUUID()), profileChangeId = Id(UUID.randomUUID())),
                                clock,
                                snapshot,
                            ).also { database.stageLadderDao().insert(it.toEntity()) }
                    }
                val history =
                    LadderReplacementHistory(
                        Id(UUID.randomUUID()),
                        user,
                        Id(UUID.randomUUID()),
                        ladders.last().id,
                        LadderReplacementReason.GOAL_CHANGE,
                        ladders.last().basisRunId,
                        null,
                        now,
                        now,
                        LocalDate.parse("2026-10-19"),
                        8,
                        9,
                        Axis.DURATION,
                        ladders.last().firstStageGoal,
                        profileChangeId = ladders.last().profileChangeId,
                    )
                database.stageDao().insertHistory(listOf(history.toEntity()))
                provider.lock()
                val reopened = provider.open(user)
                for (ladder in ladders) assertEquals(ladder, reopened.stageLadderDao().get(ladder.id.toString())?.toDomain())
                assertNull(reopened.stageLadderDao().get(ladders.first().id.toString())?.appliedProfileGoal)
                assertEquals(
                    history,
                    reopened
                        .stageDao()
                        .observeHistory(user.toString())
                        .first()
                        .single()
                        .toDomain(),
                )
            } finally {
                provider.delete(user)
            }
        }
}
