package com.learnrun.run

import com.fasterxml.jackson.databind.node.ObjectNode
import com.learnrun.run.RunSamples.dropFields
import com.learnrun.run.RunSamples.node
import com.learnrun.shared.error.ConflictException
import com.learnrun.shared.error.ValidationException
import com.learnrun.shared.event.RunSection
import com.learnrun.support.TestObjectMapper
import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** T108: 1.1.0 run payload 형식·불변 규칙. DB 없이 validator만 본다. */
class RunPayloadValidatorTest {
    private val mapper = TestObjectMapper.instance
    private val validator = RunPayloadValidator(mapper)

    @Test
    fun `segments 시각 역전은 400이다`() {
        val reversed = RunSamples.segment(0, TrackSegmentKind.SIGNAL_LOST, 300, 200)

        val e = rejected(RunSection.TRACKING, RunSamples.tracking(segments = listOf(reversed)))

        assertViolation(e, "segments[0]")
    }

    @Test
    fun `같은 kind segment가 겹치면 400이고 다른 kind끼리는 겹쳐도 된다`() {
        val overlap =
            listOf(
                RunSamples.segment(0, TrackSegmentKind.SIGNAL_LOST, 100, 200),
                RunSamples.segment(1, TrackSegmentKind.SIGNAL_LOST, 150, 250),
            )
        assertViolation(rejected(RunSection.TRACKING, RunSamples.tracking(segments = overlap)), "overlap")

        val mixed =
            listOf(
                RunSamples.segment(0, TrackSegmentKind.SIGNAL_LOST, 100, 200),
                RunSamples.segment(1, TrackSegmentKind.HEADWIND, 150, 250),
            )
        val parsed = accepted(RunSection.TRACKING, RunSamples.tracking(segments = mixed))
        assertEquals(2, (parsed as TrackingPayload).value.segments.size)
    }

    @Test
    fun `segment seq 중복은 400이다`() {
        val dup =
            listOf(
                RunSamples.segment(0, TrackSegmentKind.SIGNAL_LOST, 100, 200),
                RunSamples.segment(0, TrackSegmentKind.APP_GAP, 300, 400),
            )
        assertViolation(rejected(RunSection.TRACKING, RunSamples.tracking(segments = dup)), "seq")
    }

    @Test
    fun `종료된 run에 열린 segment가 있으면 400이고 진행 중 run에서는 받는다`() {
        val open = listOf(RunSamples.segment(0, TrackSegmentKind.SIGNAL_LOST, 100, null))

        assertViolation(rejected(RunSection.TRACKING, RunSamples.tracking(segments = open)), "segments[0].endedAt")
        accepted(RunSection.TRACKING, RunSamples.tracking(endedAt = null, completed = null, segments = open))
    }

    @Test
    fun `NaN과 시각 역전, 표본 seq 중복, 이동 시간 초과는 400이다`() {
        val base = RunSamples.tracking()
        assertViolation(rejected(RunSection.TRACKING, base.copy(distanceMeters = Double.NaN)), "distanceMeters")
        assertViolation(rejected(RunSection.TRACKING, base.copy(movingMs = base.elapsedMs + 1)), "movingMs")
        val dupPoints = base.routePoints.map { it.copy(seq = 0) }
        assertViolation(rejected(RunSection.TRACKING, base.copy(routePoints = dupPoints)), "routePoints")
        val reversedPoints = listOf(base.routePoints[0].copy(at = base.routePoints[1].at.plusSeconds(1)), base.routePoints[1])
        assertViolation(rejected(RunSection.TRACKING, base.copy(routePoints = reversedPoints)), "routePoints")
        val reversedPause = listOf(Pause(RunSamples.startedAt.plusSeconds(20), RunSamples.startedAt.plusSeconds(10), PauseKind.MANUAL))
        assertViolation(rejected(RunSection.TRACKING, base.copy(pauses = reversedPause)), "pauses[0]")
    }

    @Test
    fun `종료된 run의 열린 pause는 endedAt으로 닫는다`() {
        val open = listOf(Pause(RunSamples.startedAt.plusSeconds(20), null, PauseKind.MANUAL))

        val parsed = accepted(RunSection.TRACKING, RunSamples.tracking().copy(pauses = open)) as TrackingPayload

        assertEquals(RunSamples.endedAt, parsed.value.pauses[0].endedAt)
    }

    @Test
    fun `splitPaceCv는 0부터 1까지다`() {
        assertViolation(rejected(RunSection.REPORT, RunSamples.report(splitPaceCv = 1.2)), "splitPaceCv")
        assertViolation(rejected(RunSection.REPORT, RunSamples.report(splitPaceCv = -0.1)), "splitPaceCv")
        accepted(RunSection.REPORT, RunSamples.report(splitPaceCv = 0.0))
        accepted(RunSection.REPORT, RunSamples.report(splitPaceCv = 1.0))
        accepted(RunSection.REPORT, RunSamples.report(splitPaceCv = null))
    }

    @Test
    fun `trackingEndReason과 excludedReason은 고정 코드만 받는다`() {
        val badEnd = node(mapper, RunSamples.tracking()).put("trackingEndReason", "CRASHED")
        assertViolation(rejectedNode(RunSection.TRACKING, badEnd), "trackingEndReason")

        val interval =
            Interval(
                index = 0,
                kind = IntervalKind.FAST,
                plannedMs = 60_000,
                targetPace = RunSamples.pace,
                targetHeartRateMin = null,
                targetHeartRateMax = null,
                adjusted = false,
                originalTargetPace = null,
                startedAt = RunSamples.startedAt,
                endedAt = RunSamples.startedAt.plusSeconds(60),
                movingMs = 60_000,
                averagePaceSecPerKm = 380.0,
                inRangeTimeRatio = 0.7,
                inHeartRateRangeRatio = null,
                excluded = true,
                excludedReason = IntervalExcludedReason.SIGNAL_LOST,
            )
        accepted(RunSection.TRACKING, RunSamples.tracking().copy(intervals = listOf(interval)))

        val badReason = node(mapper, RunSamples.tracking().copy(intervals = listOf(interval)))
        (badReason["intervals"][0] as ObjectNode).put("excludedReason", "RAIN")
        assertViolation(rejectedNode(RunSection.TRACKING, badReason), "intervals[0].excludedReason")

        val notExcluded = interval.copy(excluded = false)
        assertViolation(rejected(RunSection.TRACKING, RunSamples.tracking().copy(intervals = listOf(notExcluded))), "excludedReason")
    }

    @Test
    fun `completed와 goalCompletedAt은 확정 뒤 바꿀 수 없다`() {
        val before = RunSamples.tracking(completed = true)

        val flipped =
            assertFailsWith<ConflictException> {
                validator.checkTrackingChange(before, before.copy(completed = false), emptySet())
            }
        assertEquals("COMPLETED_IMMUTABLE", flipped.details["reason"])
        val moved =
            assertFailsWith<ConflictException> {
                validator.checkTrackingChange(before, before.copy(goalCompletedAt = before.goalCompletedAt!!.plusSeconds(1)), emptySet())
            }
        assertEquals("COMPLETED_IMMUTABLE", moved.details["reason"])

        // 아직 null이면 채울 수 있다(진행 중 run).
        val running = RunSamples.tracking(endedAt = null, completed = null)
        assertIs<TrackingChange.Replaced>(validator.checkTrackingChange(running, running.copy(completed = true), emptySet()))
    }

    @Test
    fun `종료된 run의 tracking은 보충 묶음 하나만 한 번 바꿀 수 있다`() {
        val before = RunSamples.tracking()
        val gap = before.copy(gapSplits = listOf(RunSamples.split(0, 350_000)))
        val fatigue = before.copy(fatigueSignals = listOf(RunSamples.fatigueSignal()), fatigueEvaluation = RunSamples.fatigueEvaluation())

        assertEquals(TrackingChange.Supplemented(SupplementGroup.GAP), validator.checkTrackingChange(before, gap, emptySet()))
        assertEquals(TrackingChange.Supplemented(SupplementGroup.FATIGUE), validator.checkTrackingChange(before, fatigue, emptySet()))
        assertEquals(TrackingChange.Unchanged, validator.checkTrackingChange(before, before.copy(), emptySet()))

        val again = assertFailsWith<ConflictException> { validator.checkTrackingChange(before, gap, setOf(SupplementGroup.GAP)) }
        assertEquals("SUPPLEMENT_ALREADY_APPLIED", again.details["reason"])
        val outside =
            assertFailsWith<ConflictException> { validator.checkTrackingChange(before, before.copy(distanceMeters = 5100.0), emptySet()) }
        assertEquals("TRACKING_FINALIZED", outside.details["reason"])
        val mixed =
            assertFailsWith<ConflictException> {
                validator.checkTrackingChange(before, gap.copy(fatigueSignals = fatigue.fatigueSignals), emptySet())
            }
        assertEquals("TRACKING_FINALIZED", mixed.details["reason"])
    }

    @Test
    fun `1_0_0 painArea만 있는 체크인은 한 항목짜리 painAreas로 읽는다`() {
        val payload = node(mapper, RunSamples.start()).dropFields("autoPause")
        (payload["checkIn"] as ObjectNode).put("painArea", "KNEE").remove("painAreas")

        val parsed = accepted(RunSection.START, payload, "1.0.0") as StartPayload

        assertEquals(listOf("KNEE"), parsed.value.checkIn!!.painAreas)
        assertNull(parsed.value.autoPause)
        assertEquals(setOf("autoPause"), RunPayloadValidator.START_1_1_0 - parsed.present)
    }

    @Test
    fun `1_0_0 tracking·report는 1_1_0 필드 없이 받고 null·빈 목록으로 읽는다`() {
        val tracking = node(mapper, RunSamples.tracking()).dropFields(*RunSamples.TRACKING_1_1_0)
        val report = node(mapper, RunSamples.report()).dropFields(*RunSamples.REPORT_1_1_0).put("splitPaceVariationSecPerKm", 12.5)

        val t = (accepted(RunSection.TRACKING, tracking, "1.0.0") as TrackingPayload).value
        val r = (accepted(RunSection.REPORT, report, "1.0.0") as ReportPayload).value

        assertTrue(t.segments.isEmpty())
        assertNull(t.completed)
        assertNull(t.fatigueEvaluation)
        assertNull(r.splitPaceCv)
        assertEquals(12.5, r.splitPaceVariationSecPerKm)
    }

    @Test
    fun `Key Entities에 없는 필드와 required 필드 누락은 400이고 경로를 알려 준다`() {
        val extra = node(mapper, RunSamples.tracking()).put("stars", 3)
        assertViolation(rejectedNode(RunSection.TRACKING, extra), "stars")

        val nestedExtra = node(mapper, RunSamples.tracking())
        (nestedExtra["routePoints"][0] as ObjectNode).put("speed", 3.0)
        assertViolation(rejectedNode(RunSection.TRACKING, nestedExtra), "routePoints[0].speed")

        // endedAt은 null을 허용하지만 키는 있어야 한다.
        val missing = node(mapper, RunSamples.tracking()).dropFields("endedAt")
        assertViolation(rejectedNode(RunSection.TRACKING, missing), "endedAt")
        val missingNested = node(mapper, RunSamples.tracking())
        (missingNested["routePoints"][1] as ObjectNode).remove("altitudeMeters")
        assertViolation(rejectedNode(RunSection.TRACKING, missingNested), "routePoints[1].altitudeMeters")
    }

    @Test
    fun `시작 조건은 시간대 날짜·소속 주·RECORD 목표 거리·도전 목표를 맞춰야 한다`() {
        val start = RunSamples.start()
        assertViolation(rejected(RunSection.START, start.copy(localDate = start.localDate.minusDays(1))), "localDate")
        assertViolation(rejected(RunSection.START, start.copy(belongingWeek = start.belongingWeek.plusDays(7))), "belongingWeek")
        assertViolation(rejected(RunSection.START, start.copy(targetDistanceMeters = null)), "targetDistanceMeters")
        assertViolation(
            rejected(RunSection.START, RunSamples.start(kind = com.learnrun.stage.RunKind.CHALLENGE).copy(challengeGoal = null)),
            "challengeGoal",
        )
        assertViolation(rejected(RunSection.START, start.copy(weightKg = Double.POSITIVE_INFINITY)), "weightKg")
    }

    @Test
    fun `intervalSummary·fatigueEvaluation·improvement·elevationProfile 형식을 본다`() {
        val badEvaluation = RunSamples.fatigueEvaluation().copy(evaluated = false, notEvaluatedReason = null)
        assertViolation(rejected(RunSection.TRACKING, RunSamples.tracking(fatigueEvaluation = badEvaluation)), "notEvaluatedReason")

        val summary =
            IntervalSummary(
                variant = IntervalVariant.DEFAULT,
                source = IntervalSource.PLACEMENT,
                stageTargetPace = RunSamples.pace,
                maxHeartRate = null,
                maxHeartRateEstimated = null,
                plannedWorkSegments = 6,
                finishedWorkSegments = 6,
                completed = false,
                fastAverageRatio = 1.4,
                recoveryAverageRatio = null,
                judgeable = true,
                passed = false,
                adjustmentCount = 0,
                adjustments = emptyList(),
                finishSuggestedAt = null,
                ruleVersion = "007-1",
            )
        val e = rejected(RunSection.TRACKING, RunSamples.tracking().copy(intervalSummary = summary))
        assertViolation(e, "fastAverageRatio")
        // tracking.completed=true인데 요약은 false
        assertViolation(e, "intervalSummary.completed")

        val badImprovement = RunSamples.report().copy(improvement = Improvement(ImprovementKind.FAST, "k", mapOf("x" to Double.NaN)))
        assertViolation(rejected(RunSection.REPORT, badImprovement), "improvement.numbers")
        val tooMany =
            ElevationProfile(
                "copernicus-glo30",
                (0..4000).map { ElevationPoint(it * 10.0, 30.0) },
                RunSamples.endedAt,
            )
        assertViolation(rejected(RunSection.REPORT, RunSamples.report().copy(elevationProfile = tooMany)), "elevationProfile.points")
    }

    @Test
    fun `판정은 PENDING만 finalizedAt이 null이고 확정 뒤 덮어쓸 수 없다`() {
        val pendingWithTime = RunSamples.judgement(JudgementStatus.PENDING).copy(finalizedAt = RunSamples.endedAt)
        assertViolation(rejected(RunSection.JUDGEMENT, pendingWithTime), "finalizedAt")

        val passed = RunSamples.judgement(JudgementStatus.PASSED)
        val overwrite =
            assertFailsWith<ConflictException> {
                validator.checkJudgementChange(com.learnrun.stage.RunKind.MAINTENANCE, passed, RunSamples.judgement(JudgementStatus.FAILED))
            }
        assertEquals("JUDGEMENT_FINALIZED", overwrite.details["reason"])
    }

    @Test
    fun `배치는 지원하는 contractVersion과 1~100개 항목만 받는다`() {
        val item = RunMutation(UUID.randomUUID(), UUID.randomUUID(), RunSection.JUDGEMENT, 0, node(mapper, RunSamples.judgement()))
        assertFailsWith<ValidationException> { validator.validate(RunBatch("2.0.0", listOf(item))) }
        assertFailsWith<ValidationException> { validator.validate(RunBatch("1.1.0", emptyList())) }
        assertFailsWith<ValidationException> {
            validator.validate(
                RunBatch("1.1.0", List(101) { item.copy(mutationId = UUID.randomUUID()) }),
            )
        }
        assertEquals(1, validator.validate(RunBatch("1.0.0", listOf(item))).size)
    }

    private fun accepted(
        section: RunSection,
        payload: Any,
        version: String = "1.1.0",
    ): RunPayload {
        val node = if (payload is ObjectNode) payload else node(mapper, payload)
        return validator
            .validate(
                RunBatch(version, listOf(RunMutation(UUID.randomUUID(), UUID.randomUUID(), section, 0, node))),
            ).single()
            .payload
    }

    private fun rejected(
        section: RunSection,
        payload: Any,
    ): ValidationException = rejectedNode(section, node(mapper, payload))

    private fun rejectedNode(
        section: RunSection,
        payload: ObjectNode,
    ): ValidationException =
        assertFailsWith<ValidationException> {
            validator.validate(RunBatch("1.1.0", listOf(RunMutation(UUID.randomUUID(), UUID.randomUUID(), section, 0, payload))))
        }

    private fun assertViolation(
        e: ValidationException,
        fragment: String,
    ) {
        val text = e.details.values.joinToString(" ")
        assertTrue(fragment in text, "'$fragment' 위반이 없다: $text")
    }
}
