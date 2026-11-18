package com.learnrun.app.simulator.storage

import com.learnrun.core.data.db.entity.ConsentRecordEntity
import com.learnrun.core.domain.model.consent.ConsentKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

/** T131: 반영 모드 가상 시작 하한은 철회하지 않은 AI·학습 동의 가운데 가장 늦은 동의 시각이다. */
class LatestConsentTest {
    private val base = Instant.parse("2026-11-11T05:00:00Z")

    private fun record(
        id: String,
        kind: ConsentKind,
        agreedAt: Instant,
        withdrawnAt: Instant? = null,
    ) = ConsentRecordEntity(id, "user", kind, "v1", agreedAt, withdrawnAt, null, agreedAt)

    @Test
    fun picksLatestActiveConsentAndSkipsWithdrawn() {
        val records =
            listOf(
                record("a", ConsentKind.AI_FEEDBACK, base),
                record("t", ConsentKind.TRAINING, base.plusSeconds(60)),
                record("w", ConsentKind.AI_FEEDBACK, base.plusSeconds(120), withdrawnAt = base.plusSeconds(130)),
            )
        assertEquals(base.plusSeconds(60), latestActiveConsentAt(records))
    }

    @Test
    fun noActiveConsentIsNull() {
        assertNull(latestActiveConsentAt(emptyList()))
        assertNull(latestActiveConsentAt(listOf(record("w", ConsentKind.AI_FEEDBACK, base, withdrawnAt = base.plusSeconds(1)))))
    }
}
