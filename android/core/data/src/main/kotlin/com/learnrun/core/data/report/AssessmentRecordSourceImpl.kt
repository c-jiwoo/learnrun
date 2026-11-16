package com.learnrun.core.data.report

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.report.AssessmentRecord
import com.learnrun.core.domain.report.AssessmentRecordSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject

/** 측정 결과와 그 측정의 추천 기록을 같은 계정 DB에서 관찰한다. 추천 기록이 여럿이면 마지막 행을 쓴다. */
class AssessmentRecordSourceImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
    ) : AssessmentRecordSource {
        override fun observe(runId: RunId): Flow<AssessmentRecord> =
            databases
                .observeAccount(flowOf(AssessmentRecord(null, null))) { db, userId ->
                    val owner = userId.toString()
                    combine(
                        db.stageDao().observeMeasurements(owner),
                        db.stageDao().observeReservations(owner),
                    ) { measurements, reservations ->
                        val measurement = measurements.firstOrNull { it.runId == runId.toString() }
                        val reservation = measurement?.let { m -> reservations.lastOrNull { it.measurementId == m.id } }
                        AssessmentRecord(measurement?.toDomain(), reservation?.toDomain())
                    }
                }.distinctUntilChanged()
    }
