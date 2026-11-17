package com.learnrun.feature.report

import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.feature.report.ResultFixtures.ready
import com.learnrun.feature.report.ResultFixtures.record
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

/** 기록 종류 카드의 "업로드 전" 배지 조건(S15P31E104-656). 011 기록 상세와 같이 syncState가 SYNCED가 아니면 보인다. */
class NotUploadedBadgeTest {
    @Test
    fun `서버에 반영되지 않은 기록은 업로드 전이고 반영된 기록은 아니다`() {
        SyncState.entries.forEach { sync ->
            val state = ready(record().copy(syncState = sync)) as ResultUiState.Ready

            assertEquals(sync != SyncState.SYNCED, state.notUploaded, "$sync")
        }
    }

    @Test
    fun `실력 측정 기록 상세도 같은 기준으로 업로드 전을 보인다`() {
        val pending = ready(record(kind = RunKind.ASSESSMENT).copy(syncState = SyncState.PENDING)) as ResultUiState.Assessment
        val synced = ready(record(kind = RunKind.ASSESSMENT)) as ResultUiState.Assessment

        assertEquals(true, pending.detail?.notUploaded)
        assertFalse(synced.detail!!.notUploaded)
    }
}
