package com.learnrun.core.data.feedback

import com.learnrun.core.data.repository.TestAccount
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 018 T131·T133: 홈 배치 요약 카드 대상은 가장 최근 유효한 첫 측정 run이고, 끝난 기록 유지·기록 도전 run이 있는지 같이 읽는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FeedbackPlacementCandidateTest {
    private lateinit var account: TestAccount
    private lateinit var dao: FeedbackDao
    private val first = "dddddddd-dddd-4ddd-8ddd-000000000001"
    private val later = "dddddddd-dddd-4ddd-8ddd-000000000002"
    private val reassessment = "dddddddd-dddd-4ddd-8ddd-000000000003"

    @Before
    fun setUp() {
        account = TestAccount.open()
        dao = account.db.feedbackDao()
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `첫 측정이 없으면 대상이 없고 무효 첫 측정과 재측정은 대상이 아니다`() =
        runTest {
            assertNull(dao.observePlacementCandidate(account.userId.toString()).first())

            FeedbackTestRuns.insert(account, first, kind = "ASSESSMENT")
            FeedbackTestRuns.insertMeasurement(account, first, valid = false)
            FeedbackTestRuns.insert(account, reassessment, kind = "ASSESSMENT")
            FeedbackTestRuns.insertMeasurement(account, reassessment, valid = true, type = "REASSESSMENT")

            assertNull(dao.observePlacementCandidate(account.userId.toString()).first())
        }

    @Test
    fun `가장 최근 유효한 첫 측정을 고르고 기록 유지 run이 저장되면 표시한다`() =
        runTest {
            FeedbackTestRuns.insert(account, first, kind = "ASSESSMENT")
            FeedbackTestRuns.insertMeasurement(account, first, valid = true, measuredAt = 1792369200000)
            FeedbackTestRuns.insert(account, later, kind = "ASSESSMENT")
            FeedbackTestRuns.insertMeasurement(account, later, valid = true, measuredAt = 1792369300000)

            assertEquals(PlacementCandidateRow(later, false), dao.observePlacementCandidate(account.userId.toString()).first())

            FeedbackTestRuns.insert(account, "dddddddd-dddd-4ddd-8ddd-000000000009", kind = "MAINTENANCE")

            assertEquals(PlacementCandidateRow(later, true), dao.observePlacementCandidate(account.userId.toString()).first())
        }
}
