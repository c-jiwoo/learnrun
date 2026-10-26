package com.learnrun.core.fixtures.records

import app.cash.turbine.test
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.fixtures.fake.InMemoryRepositories
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FakeRecordsDependenciesTest {
    @Test
    fun `LATE_FEEDBACK observation never requests generation and hidden state has no text`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.LATE_FEEDBACK)
            val fake = fixture.dependencies().feedback
            val id =
                fixture.foundation.runs
                    .first()
                    .id
            fake.observe(id).test {
                assertTrue(awaitItem() is FeedbackView.Ready)
                fake.put(id, FeedbackView.Empty(FeedbackEmptyReason.HIDDEN))
                assertEquals(FeedbackView.Empty(FeedbackEmptyReason.HIDDEN), awaitItem())
                fake.put(id, FeedbackView.Waiting)
                assertEquals(FeedbackView.Waiting, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertTrue(fake.requests.isEmpty())
            assertTrue(fake.pollingRequests.isEmpty())
            assertEquals(0, fake.syncCalls)
        }

    @Test
    fun `LATE_RPE changes report only and rejects invalid input`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.LATE_RPE)
            val foundation = fixture.foundation
            val repositories =
                InMemoryRepositories(foundation.owner, RecordsScenarios.clock(), SeededIdGenerator(2), foundation.consentVersions)
            assertTrue(foundation.seedInto(repositories.asSampleRepositories()) is DomainResult.Success)
            val fake = FakeRecordsDependencies(fixture, repositories.run)
            val id = foundation.runs.single().id
            val before = repositories.run.observe(id).first()!!
            val stageBefore = repositories.stage.observe().first()
            val reservationsBefore = repositories.stage.observeReservations().first()
            assertTrue(fake.perceivedExertion.update(id, 3) is DomainResult.Success)
            val after = repositories.run.observe(id).first()!!
            assertEquals(before.copy(report = before.report!!.copy(perceivedExertion = 3)), after)
            assertEquals(stageBefore, repositories.stage.observe().first())
            assertEquals(reservationsBefore, repositories.stage.observeReservations().first())
            assertTrue(fake.perceivedExertion.update(id, 6) is DomainResult.Failure)
            assertEquals(after, repositories.run.observe(id).first())
        }

    @Test
    fun `cards prefer PHOTO keep AUTO and update the same observable state`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.ALBUM_KIND)
            val fake = fixture.dependencies().cards
            val id =
                fixture.foundation.runs
                    .first()
                    .id
            assertEquals(listOf(CardKind.PHOTO, CardKind.AUTO), fake.observe(id).first().map { it.kind })
            assertEquals(CardKind.PHOTO, fake.observeCards(listOf(id)).first()[id])
            val photo = fake.observe(id).first().first()
            fake.observe(id).test {
                awaitItem()
                assertTrue(fake.save(photo.copy(imagePath = "cards/replaced.png")) is DomainResult.Success)
                assertEquals("cards/replaced.png", awaitItem().first().imagePath)
                cancelAndIgnoreRemainingEvents()
            }
            assertTrue(fake.save(photo.copy(userId = fixture.otherUser.owner)) is DomainResult.Failure)
            assertTrue(
                fake
                    .observe(
                        fixture.otherUser.runs
                            .first()
                            .id,
                    ).first()
                    .isEmpty(),
            )
        }

    @Test
    fun `weekly merges preserve first frequency deduplicate IDs and reject another account`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.WEEK_4_OF_3)
            val fake = fixture.dependencies().weekly
            val before = fake.observeWeeklyGuide(RecordsScenarios.WEEK_START).first()!!
            assertTrue(
                fake.merge(
                    before.copy(weeklyFrequency = 4, slotKinds = before.slotKinds + before.slotKinds.first()),
                ) is DomainResult.Success,
            )
            assertEquals(before, fake.observeWeeklyGuide(RecordsScenarios.WEEK_START).first())
            assertTrue(fake.merge(before.copy(userId = fixture.otherUser.owner)) is DomainResult.Failure)
            assertTrue(fake.addRecognizedRuns(RecordsScenarios.WEEK_START.minusWeeks(8), emptySet()) is DomainResult.Failure)
        }

    @Test
    fun `reward reads and navigation requests do not mutate source runs`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.REWARD_HEADER)
            val fake = fixture.dependencies()
            val run = fixture.foundation.runs.last()
            assertEquals(RecordsRewardSummary(1_240, 3, 5), fake.rewards.observeSummary().first())
            assertEquals(fixture.xpEntries[run.id], fake.rewards.observeRunEntries(run.id).first())
            fake.navigation.openGraph(run.id)
            val reservation = fixture.foundation.ladderReservations.first()
            fake.navigation.resumeLadderSelection(reservation.id)
            assertEquals(
                listOf(
                    RecordsNavigationRequest.ReportGraphDestination(run.id),
                    RecordsNavigationRequest.LadderSelectionDestination(reservation.id),
                ),
                fake.navigation.requests,
            )
            assertEquals(run, fixture.foundation.runs.last())
        }
}
