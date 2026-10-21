package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSample
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.UUID

// T066: 메트로놈 목표 케이던스(FR-026, research 12절).
class MetronomeTargetTest {
    private var serial = 0

    /** [day]일 전 기록. 표본 SPM을 넣고 그 기록의 중앙값을 [spms]로 정한다. */
    private fun record(
        day: Long,
        spms: List<Double>,
        kind: RunKind = RunKind.MAINTENANCE,
        source: CadenceSource = CadenceSource.PHONE,
        valid: Boolean? = true,
    ): RunRecord {
        val id = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-%012d".format(++serial)))
        val start = TrackingStarts.maintenance25Min(runId = id)
        val startedAt = TrackReplaySource.DEFAULT_START.minusSeconds(day * 86_400)
        return RunRecord(
            id = id,
            userId = Id(UUID.fromString("11111111-1111-4111-8111-000000000006")),
            kind = kind,
            goalSnapshot = if (kind == RunKind.ASSESSMENT) TrackingStarts.firstAssessment().goalSnapshot!! else start.goalSnapshot!!,
            mode = if (source == CadenceSource.PHONE) RunMode.PHONE else RunMode.PHONE_WATCH,
            startedAt = startedAt,
            start = start.startSnapshot!!.copy(runId = id),
            phonePosition = PhonePosition.POCKET,
            checkIn = null,
            tracking =
                Tracking.empty().copy(
                    endedAt = startedAt.plusSeconds(1_800),
                    cadenceSamples = spms.mapIndexed { i, spm -> CadenceSample(i, startedAt.plusSeconds(i * 5L), spm, source) },
                    cadenceValid = valid,
                ),
            report = null,
            judgement = Judgement.initial(),
            syncState = SyncState.SYNCED,
        )
    }

    @Test
    fun `첫 측정과 최근 5회 같은 출처 유효 기록의 중앙값의 중앙값이다`() {
        val history =
            listOf(
                record(30, listOf(150.0, 152.0, 154.0), kind = RunKind.ASSESSMENT),
                record(5, listOf(160.0, 162.0, 164.0)),
                record(4, listOf(164.0, 166.0, 168.0)),
                record(3, listOf(168.0, 170.0, 172.0)),
                record(2, listOf(170.0, 172.0, 174.0)),
                record(1, listOf(172.0, 174.0, 176.0)),
                // 6번째로 오래된 기록은 최근 5회에 들지 않는다.
                record(10, listOf(200.0, 200.0, 200.0)),
            )

        val result = MetronomeTarget.compute(history, RunMode.PHONE)

        // 기록별 중앙값 152, 162, 166, 170, 172, 174 → 중앙값 168
        assertEquals(MetronomeTarget.Result(168, MetronomeTargetSource.RECENT), result)
    }

    @Test
    fun `기록이 없으면 170이다`() {
        assertEquals(MetronomeTarget.Result(170, MetronomeTargetSource.DEFAULT), MetronomeTarget.compute(emptyList(), RunMode.PHONE))
    }

    @Test
    fun `출처가 다른 기록이나 케이던스 무효 기록만 있으면 170이다`() {
        val history = listOf(record(1, listOf(180.0), source = CadenceSource.WATCH), record(2, listOf(150.0), valid = false))

        assertEquals(MetronomeTarget.Result(170, MetronomeTargetSource.DEFAULT), MetronomeTarget.compute(history, RunMode.PHONE))
    }

    @Test
    fun `120~220 밖이면 자른다`() {
        assertEquals(220, MetronomeTarget.compute(listOf(record(1, listOf(240.0))), RunMode.PHONE).spm)
        assertEquals(120, MetronomeTarget.compute(listOf(record(1, listOf(100.0))), RunMode.PHONE).spm)
    }
}
