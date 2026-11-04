package com.learnrun.core.domain.report.card

import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.lang.reflect.Modifier
import java.time.Instant
import java.time.ZoneId

// T068: 카드에는 스테이지·달린 시간·"목표 페이스를 지킨 시간 N%"·선택한 비교 문구만 얹는다(FR-029~FR-031, SC-008).
class CardContentBuilderTest {
    private val seoul = ZoneId.of("Asia/Seoul")
    private val userId = id("6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b")
    private val runId = id("0b5f8e1a-2c3d-4e4f-9a0b-1c2d3e4f5a6b")
    private val ladderId = id("2c3d4e5f-6a7b-4c8d-9e0f-1a2b3c4d5e6f")
    private val startedAt = Instant.parse("2026-10-21T22:00:00Z")

    private fun id(text: String): Id = Id.parse(text).getOrNull()!!

    @Test
    fun `스테이지·달린 시간·내림한 비율을 얹는다`() {
        val content = CardContentBuilder.build(stageRun(ratio = 0.889), comparisonText = null)

        assertEquals(CardContent(stageNumber = 4, elapsedMs = 1_800_000, inRangeRatioPercent = 88, comparisonText = null), content)
    }

    @Test
    fun `비율은 반올림하지 않고 내림한다`() {
        assertEquals(69, CardContentBuilder.build(stageRun(ratio = 0.696), null).inRangeRatioPercent)
        assertEquals(70, CardContentBuilder.build(stageRun(ratio = 0.70), null).inRangeRatioPercent)
        assertEquals(100, CardContentBuilder.build(stageRun(ratio = 1.0), null).inRangeRatioPercent)
        assertEquals(0, CardContentBuilder.build(stageRun(ratio = 0.0), null).inRangeRatioPercent)
    }

    @Test
    fun `비율이 null이면 그 줄을 뺀다`() {
        assertNull(CardContentBuilder.build(stageRun(ratio = null), null).inRangeRatioPercent)
    }

    @Test
    fun `리포트가 아직 없으면 비율 줄을 뺀다`() {
        assertNull(CardContentBuilder.build(stageRun(ratio = 0.9).copy(report = null), null).inRangeRatioPercent)
    }

    @Test
    fun `측정 달리기는 스테이지가 없다`() {
        val content = CardContentBuilder.build(assessmentRun(), null)

        assertNull(content.stageNumber)
        assertNull(content.inRangeRatioPercent)
        assertEquals(1_800_000, content.elapsedMs)
    }

    @Test
    fun `비교 문구는 사용자가 고른 것만 넣는다`() {
        val on = CardContentBuilder.build(stageRun(ratio = 0.9), comparisonText = "에펠탑 높이 12개만큼 달렸어요")
        val off = CardContentBuilder.build(stageRun(ratio = 0.9), comparisonText = null)
        val blank = CardContentBuilder.build(stageRun(ratio = 0.9), comparisonText = "  ")

        assertEquals("에펠탑 높이 12개만큼 달렸어요", on.comparisonText)
        assertNull(off.comparisonText)
        assertNull(blank.comparisonText)
    }

    @Test
    fun `좌표·경로·닉네임은 카드 내용에 들어가지 않는다`() {
        val content = CardContentBuilder.build(stageRun(ratio = 0.9), comparisonText = "에펠탑 높이 12개만큼 달렸어요")
        val text = content.toString()

        listOf("37.5665", "126.978", "latitude", "longitude", "route", userId.toString(), runId.toString()).forEach {
            assertFalse(text.contains(it), "카드 내용에 $it 가 있다: $text")
        }
    }

    @Test
    fun `카드 내용과 저장 값에는 정해진 필드만 있다`() {
        assertEquals(
            setOf("stageNumber", "elapsedMs", "inRangeRatioPercent", "comparisonText"),
            fieldNames(CardContent::class.java),
        )
        // 좌표·경로·닉네임·EXIF를 담을 칸 자체가 없다(data-model 3절).
        assertEquals(
            setOf("id", "runId", "userId", "kind", "content", "imagePath", "createdAt", "sharedAt"),
            fieldNames(RecordCard::class.java),
        )
    }

    private fun fieldNames(type: Class<*>): Set<String> =
        type.declaredFields
            .filterNot { Modifier.isStatic(it.modifiers) }
            .map { it.name }
            .toSet()

    private fun stageRun(ratio: Double?): RunRecord {
        val base = assessmentRun()
        return base.copy(
            kind = RunKind.MAINTENANCE,
            goalSnapshot =
                GoalSnapshot(
                    kind = GoalSnapshotKind.STAGE,
                    goal = Goal(Axis.DURATION, durationMs = 1_200_000),
                    ladderId = ladderId,
                    stageNumber = 4,
                    assessmentConfiguration = null,
                    safetyLimitMs = null,
                ),
            start =
                base.start.copy(
                    ladderId = ladderId,
                    currentStageNumber = 5,
                    selectedStageNumber = 4,
                    targetPace = PaceRange(390.0, 450.0),
                ),
            report = report(ratio),
        )
    }

    private fun assessmentRun(): RunRecord {
        val placement = RunCalendar.placementOf(startedAt, seoul)
        return RunRecord(
            id = runId,
            userId = userId,
            kind = RunKind.ASSESSMENT,
            goalSnapshot =
                GoalSnapshot(
                    kind = GoalSnapshotKind.ASSESSMENT,
                    goal = null,
                    ladderId = null,
                    stageNumber = null,
                    assessmentConfiguration = AssessmentConfiguration.COMFORTABLE,
                    safetyLimitMs = 2_400_000,
                ),
            mode = RunMode.PHONE,
            startedAt = startedAt,
            start =
                RunStartSnapshot(
                    runId = runId,
                    axis = Axis.DURATION,
                    targetDistanceMeters = null,
                    ladderId = null,
                    currentStageNumber = null,
                    selectedStageNumber = null,
                    challengeStageNumber = null,
                    challengeGoal = null,
                    targetPace = null,
                    zoneId = seoul,
                    localDate = placement.localDate,
                    belongingWeek = placement.belongingWeek,
                    weightKg = 65.0,
                    weightSource = WeightSource.DEFAULT,
                    aiConsentId = null,
                    trainingConsentId = null,
                    autoPause = true,
                ),
            phonePosition = PhonePosition.POCKET,
            checkIn = null,
            tracking = tracking(),
            report = null,
            judgement = Judgement.initial(),
            syncState = SyncState.PENDING,
        )
    }

    // 경로 점을 넣어 두고 카드에 새지 않는지 본다.
    private fun tracking(): Tracking =
        Tracking
            .empty()
            .copy(
                endedAt = startedAt.plusSeconds(1_800),
                elapsedMs = 1_800_000,
                movingMs = 1_700_000,
                distanceMeters = 4_200.0,
                averagePaceSecPerKm = 404.7,
                routePoints =
                    listOf(
                        RoutePoint(0, startedAt, 37.5665, 126.978, 30.0, 5.0),
                        RoutePoint(1, startedAt.plusSeconds(60), 37.5671, 126.9791, 31.0, 5.0),
                    ),
                trackingEndReason = TrackingEndReason.USER,
            )

    @Suppress("DEPRECATION")
    private fun report(ratio: Double?): Report =
        Report(
            perceivedExertion = null,
            inRangeTimeRatio = ratio,
            splitPaceVariationSecPerKm = null,
            splitPaceCv = null,
            passed = ratio?.let { it >= 0.7 },
            calories = null,
            targetDistanceMeasurement = null,
            recommendation = null,
            ruleVersion = "report-1.0.0",
            improvement = null,
            gapSource = null,
            elevationProfile = null,
        )
}
