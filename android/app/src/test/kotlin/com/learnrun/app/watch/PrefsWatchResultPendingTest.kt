package com.learnrun.app.watch

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.domain.model.Id
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

/** 워치 결과 대기의 저장 형식(S15P31E104-415). 새 항목은 "계정/runId", 계정을 같이 두기 전 항목은 "runId"다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class PrefsWatchResultPendingTest {
    private val prefs =
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences(
            "watch-results-test",
            Context.MODE_PRIVATE,
        )
    private val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000415"))
    private val other = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000416"))
    private val runA = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d0000a001"))
    private val runB = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d0000b001"))
    private val legacy = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d0000c001"))

    @Before
    fun setUp() {
        prefs.edit().clear().commit()
    }

    @Test
    fun `이전 형식 항목도 계정 없이 읽고 새 항목은 계정과 함께 저장한다`() {
        // 업데이트 전 앱이 남긴 값과 읽을 수 없는 값.
        prefs.edit().putStringSet("pending", setOf(legacy.toString(), "broken/value/x", "not-a-uuid")).commit()
        val pending = PrefsWatchResultPending(prefs)

        pending.add(runA, owner)
        pending.add(runB, null)

        assertEquals(
            setOf(PendingWatchResult(legacy, null), PendingWatchResult(runA, owner), PendingWatchResult(runB, null)),
            pending.all().toSet(),
        )
        // 다시 만들어도 같은 값을 읽는다.
        assertEquals(pending.all().toSet(), PrefsWatchResultPending(prefs).all().toSet())
    }

    @Test
    fun `같은 기록을 다시 넣으면 계정을 바꾸고 하나만 남긴다`() {
        val pending = PrefsWatchResultPending(prefs)
        pending.add(runA, null)

        pending.add(runA, owner)

        assertEquals(listOf(PendingWatchResult(runA, owner)), pending.all())
    }

    @Test
    fun `기록을 지우면 형식과 관계없이 지우고 계정을 지우면 그 계정 항목만 지운다`() {
        prefs.edit().putStringSet("pending", setOf(legacy.toString())).commit()
        val pending = PrefsWatchResultPending(prefs)
        pending.add(runA, owner)
        pending.add(runB, other)

        pending.remove(legacy)
        pending.removeOwner(owner)

        assertEquals(listOf(PendingWatchResult(runB, other)), pending.all())
    }
}
