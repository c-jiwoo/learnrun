package com.learnrun.core.fixtures.stage

import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.DefaultReassessmentLevelRule
import com.learnrun.core.domain.stage.JudgementRule
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.NextGoalInput
import com.learnrun.core.domain.stage.NextJourneyRule
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.domain.stage.ReassessmentJourneyRule
import com.learnrun.core.domain.stage.ReassessmentLevel
import com.learnrun.core.domain.stage.ResultLevelRule
import com.learnrun.core.domain.stage.SelectionPolicy
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.WeekCalendar
import com.learnrun.core.domain.stage.WeeklyPlanner
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.domain.stage.model.ReplacementPreparationContext
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.model.WeeklyPreparationContext
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.fixtures.DEFAULT_PACE_NOISE_RATIO
import com.learnrun.core.fixtures.JourneySpec
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleFactory
import com.learnrun.core.fixtures.SampleVersions
import com.learnrun.core.fixtures.StageSetup
import com.learnrun.core.fixtures.TrackSpec
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.stageBundle
import com.learnrun.core.fixtures.tracking.FakeRunEngine
import com.learnrun.core.fixtures.tracking.ReplayClock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** 004 샘플 등록 지점. 기존 측정·동의 표본에 실제 사다리 규칙과 주간 안내를 더한다. */
internal object StageSampleScenarios {
    /**
     * 시간 고정 30분 늘리기 여정(최종 5km) 5단계에서 기록 유지 하나와 6단계 도전 통과("30분 동안 4.35km")를 마친 뒤 프로필을
     * 거리 고정 5km로 바꿨다(US6-9). 다음 조회에서 지금 여정을 끝내고, 5km를 쉬지 않고 달린 기록이 없으므로 통과 기록의 VDOT 환산
     * 34:43 ÷ 0.9로 새 줄이기 여정 1단계 38:35를 만든다(FR-042). 이번 주 안내와 기존 기록은 그대로 둔다.
     */
    fun goalChangeImmediate(f: SampleFactory): SampleBundle {
        val saved = savedSetup(f)
        // 5km를 쉬지 않고 달린 기록이 없어야 하므로 기록 유지는 목표 거리의 1.1배까지만 달린다.
        val maintenance = completedRun(f, saved, RunKind.MAINTENANCE, f.now.minusSeconds(7_200), distanceFactor = 1.1)
        check(maintenance.tracking.distanceMeters < GOAL_CHANGE_DISTANCE) { "Goal change sample ran the new fixed distance" }
        val draft = completedRun(f, saved, RunKind.CHALLENGE, f.now.minusSeconds(3_600))
        // 정수 속도 구간으로 30분·4350m를 재현한다. 새 여정 1단계는 이 기록에서 여정 전환 규칙이 계산한다.
        val engine = FakeRunEngine(draft.start, draft.kind, clock = ReplayClock(draft.startedAt, f.zone))
        engine.begin()
        engine.speedMps = 2.5
        engine.advanceSeconds(1_500)
        engine.speedMps = 2.0
        engine.advanceSeconds(300)
        val measured = engine.finish().tracking
        val fixedMs = requireNotNull(draft.goalSnapshot.goal?.durationMs)
        val reachedAt = draft.startedAt.plusMillis(fixedMs)
        val tracking =
            measured.copy(
                averagePaceSecPerKm = measured.movingMs / measured.distanceMeters,
                maxContinuousMovingMs = measured.movingMs,
                durationGoalAchieved = measured.movingMs >= fixedMs,
                goalCompletedAt = reachedAt,
                completed = measured.movingMs >= fixedMs,
            )
        val report = requireNotNull(draft.report)
        val calculatedAt = requireNotNull(tracking.endedAt).plusSeconds(5)
        val challenge =
            draft.copy(
                tracking = tracking,
                report =
                    report.copy(
                        passed = true,
                        calories =
                            report.calories?.copy(
                                movingMs = tracking.movingMs,
                                paceSecPerKm = tracking.averagePaceSecPerKm,
                                caloriesKcal = draft.start.weightKg * tracking.distanceMeters / 1_000,
                                calculatedAt = calculatedAt,
                            ),
                        fixedTimeDistanceMeasurement =
                            requireNotNull(report.fixedTimeDistanceMeasurement).copy(
                                distanceMeters = tracking.distanceMeters,
                                reachedAt = reachedAt,
                                calculatedAt = calculatedAt,
                            ),
                    ),
            )
        val judged = judge(f, saved, listOf(maintenance, challenge))
        val profile =
            saved.setup.profile.copy(
                axis = Axis.DISTANCE,
                goal = Goal(Axis.DISTANCE, distanceMeters = GOAL_CHANGE_DISTANCE),
                targetDistanceMeters = null,
            )
        val currentWeek = WeekCalendar.weekOf(f.now, f.zone)
        val decision =
            StageRuleEngineImpl().prepare(
                judged.state,
                listOf(saved.setup.reservation),
                FixedClock(f.now, f.zone),
                WeeklyPreparationContext(
                    weeklyFrequency = requireNotNull(profile.weeklyFrequency),
                    guide = judged.guides.single { it.weekStart == currentWeek },
                    replacement =
                        ReplacementPreparationContext(
                            profile = profile,
                            ladder = saved.ladder,
                            goalChanges = emptyList(),
                            runs = listOf(saved.setup.assessment.run) + judged.runs,
                            measurements = listOf(saved.setup.assessment.measurement),
                        ),
                ),
            )
        check(decision.replacementFailure == null) { "Goal change sample failed: ${decision.replacementFailure}" }
        val previous = requireNotNull(saved.setup.journey)
        val ending = requireNotNull(decision.endedJourney)
        check(ending.journeyId == previous.id) { "Goal change sample ended another journey" }
        return f
            .stageBundle(
                setup = saved.setup,
                stageRuns = judged.runs,
                state = requireNotNull(decision.stageState),
                reservations = decision.reservations,
                replacements = listOfNotNull(decision.replacement),
                profile = profile,
                journeys = listOf(previous.copy(endedAt = ending.endedAt, endReason = ending.reason), requireNotNull(decision.newJourney)),
            ).copy(stageLadders = listOf(saved.ladder, requireNotNull(decision.newLadder)), weeklyRunGuides = judged.guides)
    }

    fun lowerSelection(f: SampleFactory): SampleBundle {
        val saved = savedSetup(f, currentStage = 6)
        val run =
            completedRun(
                f,
                saved,
                RunKind.MAINTENANCE,
                f.now.minusSeconds(3_600),
                stage = StageSelection.Lower(5),
            )
        val judged = judge(f, saved, listOf(run))
        return bundle(f, saved, judged.runs, state = judged.state, weeklyGuides = judged.guides)
    }

    fun secondRunChallengePass(f: SampleFactory): SampleBundle {
        val saved = savedSetup(f)
        val maintenance = completedRun(f, saved, RunKind.MAINTENANCE, f.now.minusSeconds(7_200))
        val challenge = completedRun(f, saved, RunKind.CHALLENGE, f.now.minusSeconds(3_600))
        val judged = judge(f, saved, listOf(maintenance, challenge))
        return bundle(
            f,
            saved,
            judged.runs,
            state = judged.state,
            weeklyGuides = judged.guides,
        )
    }

    /** 10km 줄이기 여정(4km/26분 측정 → 1단계 75:59) 5단계에서 도전을 마쳤고 report가 아직 없다(판정 중). */
    fun reducePending(f: SampleFactory): SampleBundle {
        val saved = savedSetup(f, profileGoal = Goal(Axis.DISTANCE, distanceMeters = 10_000.0), measured = 4_000.0 to 1_560_000L)
        // 10km를 70분 넘게 달리므로 지금보다 충분히 앞에 시작한다.
        val run = completedRun(f, saved, RunKind.CHALLENGE, f.now.minusSeconds(14_400)).copy(report = null)
        return bundle(f, saved, listOf(run))
    }

    /**
     * 최종 목표 없는 30분 늘리기 여정(1단계 3.97km, 2단계 4.09km) 1단계에서 2단계에 도전해 쉬지 않고 30분을 채웠지만
     * 고정 시간 안 거리 4.05km로 목표에 못 미쳤다(US2-11). 완료로 인정하고 실패로 판정하며 판정 중이 아니다(FR-037).
     */
    fun extendCompleteNotPassed(f: SampleFactory): SampleBundle =
        fixedTimeChallenge(f, fixedTimeDistanceMeters = 4_050.0, inRangeTimeRatio = 0.75)

    /**
     * 최종 목표 없는 30분 늘리기 여정 1단계에서 2단계(4.09km)에 도전해 고정 시간 안 거리 4.25km로 통과했다(US2-12).
     * 현재 2단계가 되고 결과 수준 안내는 "3단계(4.22km)도 깰 수 있어요"다(FR-038).
     */
    fun resultLevelHigher(f: SampleFactory): SampleBundle = fixedTimeChallenge(f, fixedTimeDistanceMeters = 4_250.0, inRangeTimeRatio = 0.8)

    private fun fixedTimeChallenge(
        f: SampleFactory,
        fixedTimeDistanceMeters: Double,
        inRangeTimeRatio: Double,
    ): SampleBundle {
        val saved = savedSetup(f, profileGoal = Goal(Axis.DURATION, durationMs = JOURNEY_FIXED_MS), currentStage = 1)
        val run = fixedTimeRun(f, saved, f.now.minusSeconds(3_600), fixedTimeDistanceMeters, inRangeTimeRatio)
        val judged = judge(f, saved, listOf(run))
        val judgedRun = judged.runs.single()
        // 009가 report를 확정할 때 붙이는 결과 수준 안내를 판정 뒤 상태로 계산해 둔다.
        val guidance = ResultLevelRule().evaluate(saved.ladder, judged.state, judgedRun, paceCriteriaMet = inRangeTimeRatio >= 0.7)
        val withGuidance =
            guidance.toLevelGuidance()?.let { level ->
                val judgedReport = requireNotNull(judgedRun.report)
                val recommendation = requireNotNull(judgedReport.recommendation)
                judgedRun.copy(
                    report =
                        judgedReport.copy(
                            // levelGuidance는 CHALLENGE 추천에만 붙는다(001 Recommendation 검증).
                            recommendation = recommendation.copy(kind = RecommendationKind.CHALLENGE, levelGuidance = level),
                        ),
                )
            } ?: judgedRun
        return bundle(f, saved, listOf(withGuidance), state = judged.state, weeklyGuides = judged.guides)
    }

    /**
     * 늘리기 여정 도전 하나. 고정 시간 안 거리가 [fixedTimeDistanceMeters] 근처가 되는 페이스로 달리고, 표본 궤적의 km별 흔들림은
     * 측정값에서 지워 spec 예시 값 그대로 둔다. 통과는 그 값이 목표 거리 이상인지로 다시 정한다.
     */
    private fun fixedTimeRun(
        f: SampleFactory,
        saved: SavedSetup,
        startedAt: Instant,
        fixedTimeDistanceMeters: Double,
        inRangeTimeRatio: Double,
    ): RunRecord {
        val fixedMs = requireNotNull(saved.ladder.fixedDurationMs)
        val draft = completedRun(f, saved, RunKind.CHALLENGE, startedAt, paceSecPerKm = fixedMs / fixedTimeDistanceMeters)
        val report = requireNotNull(draft.report)
        val measurement = requireNotNull(report.fixedTimeDistanceMeasurement)
        val goalDistance = requireNotNull(draft.goalSnapshot.goal?.distanceMeters)
        return draft.copy(
            report =
                report.copy(
                    passed = fixedTimeDistanceMeters >= goalDistance,
                    inRangeTimeRatio = inRangeTimeRatio,
                    fixedTimeDistanceMeasurement = measurement.copy(distanceMeters = fixedTimeDistanceMeters),
                ),
        )
    }

    /**
     * 30분 늘리기 여정 5단계에서 시작한 도전이 끝나기 전에 여정 중간 재측정의 새 여정을 받아들였고(FR-041), 그 뒤 이전 여정 도전의
     * 통과 판정이 도착했다. 완료로는 세지만 새 여정에는 승급을 적용하지 않는다(promotionApplied = false).
     * [streakWeeks]가 0보다 크면 그만큼 앞선 주마다 이전 여정으로 인정 run 3개를 더한다(012 quickstart 14, 여정이 바뀐 주가 낀 연속 기록).
     */
    fun lateOldJourneyPass(
        f: SampleFactory,
        streakWeeks: Int = 0,
    ): SampleBundle {
        val old = savedSetup(f)
        val previous = requireNotNull(old.setup.journey)
        val history = pastWeekRuns(f, old, (1..streakWeeks).associate { it.toLong() to 3 })
        val late = completedRun(f, old, RunKind.CHALLENGE, f.now.minusSeconds(21_600))
        // 30분 예상 거리가 지금 여정 1단계(3.97km)보다 짧은 재측정이라 측정 기준 새 여정을 제안한다.
        val measured =
            f.assessment(
                type = MeasurementType.REASSESSMENT,
                axis = old.ladder.axis,
                startedAt = f.now.minusSeconds(14_400),
                valid = true,
                distanceMeters = REASSESSMENT_DISTANCE,
                consent = old.setup.consentSnapshot,
                stageRuleVersion = SampleVersions.STAGE_RULE,
            )
        val measurement =
            measured.measurement.copy(
                distanceMeters = REASSESSMENT_DISTANCE,
                sustainedMs = REASSESSMENT_SUSTAINED_MS,
                comfortablePaceSecPerKm = REASSESSMENT_SUSTAINED_MS / REASSESSMENT_DISTANCE,
            )
        val acceptedAt = f.now.minusSeconds(7_200)
        val proposal =
            when (val level = DefaultReassessmentLevelRule().evaluate(old.ladder, old.setup.state, measurement)) {
                is ReassessmentLevel.BelowFirstStage -> level.proposal
                is ReassessmentLevel.AtStage -> error("Reassessment sample must fall below the first stage: $level")
            }
        val offered =
            old.setup.reservation.copy(
                id = f.newId(),
                measurementId = measurement.id,
                choice = null,
                recommendedFirstGoal = proposal.firstStageGoal,
                selectedFirstGoal = null,
                recommendedPace = proposal.firstPaceRange,
                reason = "SAMPLE_REASSESSMENT",
                selectedAt = null,
                boundary = ReservationBoundary.INITIAL_SELECTION,
                status = LadderReservationStatus.AWAITING_SELECTION,
                appliedLadderId = null,
                startStageNumber = null,
                appliedAt = null,
                appliedWeek = null,
                appliedJourneyId = null,
                journeyKind = proposal.kind,
            )
        val accepted =
            ReassessmentJourneyRule().accept(
                state = old.setup.state,
                ladder = old.ladder,
                reservation = offered,
                measurement = measurement,
                journeyGoal = null,
                clock = FixedClock(acceptedAt, f.zone),
            )
        val ladder = accepted.ladder
        val saved =
            SavedSetup(
                old.setup.copy(
                    state = accepted.state,
                    goalFor = { n -> requireNotNull(LadderCalculator().stepAt(ladder, n)).maintenanceGoal },
                    journey = accepted.journey,
                ),
                ladder,
            )
        val after = completedRun(f, saved, RunKind.MAINTENANCE, acceptedAt)
        val judged =
            // 지난 주 기록 유지는 완료 여부만 보므로 새 여정 문맥으로 같이 판정해도 결과가 같다.
            judge(f, saved, history + listOf(after, late)) { run ->
                if (run.id == late.id) f.now.minusSeconds(60) else run.endedAt!!.plusSeconds(2)
            }
        val ending = requireNotNull(accepted.ending)
        return f
            .stageBundle(
                setup = old.setup,
                stageRuns = judged.runs,
                state = judged.state,
                extraRuns = listOf(measured.run),
                extraMeasurements = listOf(measurement),
                reservations = listOf(old.setup.reservation, accepted.reservation),
                replacements = listOf(accepted.history),
                journeys = listOf(previous.copy(endedAt = ending.endedAt, endReason = ending.reason), accepted.journey),
            ).copy(
                stageLadders = listOf(old.ladder, ladder),
                weeklyRunGuides = judged.guides,
                runArrivals = if (streakWeeks > 0) arrivedOnFinish(judged.runs) else emptyMap(),
            )
    }

    /** quickstart 10: 3주 전부터 3·3·2회, 이번 주 0회. */
    fun streakBroken332(f: SampleFactory): SampleBundle = streak(f, pastWeeks = mapOf(3L to 3, 2L to 3, 1L to 2), thisWeek = 0)

    /** quickstart 11·12·18·20·23: 4주 연속 3/3(지난주 세 번째는 일요일 밤 시작), 이번 주 2/3. */
    fun streakFourWeeksThisWeekTwo(f: SampleFactory): SampleBundle =
        streak(f, pastWeeks = (1L..4L).associateWith { 3 }, thisWeek = 2, sundayNightLast = true)

    /** quickstart 11a·12a·13: 4주 연속 뒤 이번 주 세 번째(도전 미통과·완료 인정)로 3/3. */
    fun streakFifthWeekDone(f: SampleFactory): SampleBundle =
        streak(f, pastWeeks = (1L..4L).associateWith { 3 }, thisWeek = 3, failedChallengeLast = true)

    /** quickstart 19: 5·4주 전 3/3 뒤 3주 동안 기록 없음. */
    fun streakGapThreeWeeks(f: SampleFactory): SampleBundle = streak(f, pastWeeks = mapOf(5L to 3, 4L to 3), thisWeek = 0)

    /**
     * 012 연속 기록 샘플(quickstart 10~23). [pastWeeks]는 이번 주에서 몇 주 전인지 → 그 주 인정 run 수, [thisWeek]는 이번 주 인정 run 수다.
     * 지난 주들의 run은 기록 유지로 화·목·토 07:00에, 이번 주 run은 지금 직전에 한 시간 간격으로 둔다.
     * 012는 run이 그 주 마감 전에 이 기기에 들어왔을 때만 세므로, 모든 run이 끝난 시각에 들어온 것으로 남긴다.
     *
     * @param sundayNightLast 한 주 전의 마지막 run을 일요일 23:50에 시작해 월요일에 끝낸다(quickstart 18)
     * @param failedChallengeLast 이번 주 마지막 run을 목표 시간은 채웠지만 통과하지 못한 도전으로 둔다(quickstart 13)
     */
    private fun streak(
        f: SampleFactory,
        pastWeeks: Map<Long, Int>,
        thisWeek: Int,
        sundayNightLast: Boolean = false,
        failedChallengeLast: Boolean = false,
    ): SampleBundle {
        val currentWeek = WeekCalendar.weekOf(f.now, f.zone)
        val saved = savedSetup(f, assessmentWeek = currentWeek.minusWeeks((pastWeeks.keys.maxOrNull() ?: 1L)))
        val past = pastWeekRuns(f, saved, pastWeeks, sundayNightLast)
        val current =
            (0 until thisWeek).map { index ->
                val startedAt = f.now.minusSeconds(3_600L * (thisWeek - index))
                if (failedChallengeLast && index == thisWeek - 1) {
                    val run = completedRun(f, saved, RunKind.CHALLENGE, startedAt)
                    // 목표 시간은 채웠지만 목표 페이스 구간 비율이 모자라 미통과다. 004는 완료로 인정한다.
                    run.copy(report = requireNotNull(run.report).copy(passed = false, inRangeTimeRatio = 0.42))
                } else {
                    completedRun(f, saved, RunKind.MAINTENANCE, startedAt)
                }
            }
        val judged = judge(f, saved, past + current)
        return bundle(f, saved, judged.runs, state = judged.state, weeklyGuides = judged.guides)
            .copy(runArrivals = arrivedOnFinish(judged.runs))
    }

    /** [weeks]: 이번 주에서 몇 주 전 → 그 주 기록 유지 run 수(최대 3). */
    private fun pastWeekRuns(
        f: SampleFactory,
        saved: SavedSetup,
        weeks: Map<Long, Int>,
        sundayNightLast: Boolean = false,
    ): List<RunRecord> {
        val currentWeek = WeekCalendar.weekOf(f.now, f.zone)
        return weeks.entries.sortedByDescending { it.key }.flatMap { (weeksAgo, count) ->
            require(count in 0..PAST_RUN_DAYS.size) { "한 주에 기록 유지 run은 ${PAST_RUN_DAYS.size}개까지 둔다" }
            val monday = currentWeek.minusWeeks(weeksAgo)
            (0 until count).map { index ->
                val startedAt =
                    if (sundayNightLast && weeksAgo == 1L && index == count - 1) {
                        f.at(monday.plusDays(6), 23, 50)
                    } else {
                        f.at(monday.plusDays(PAST_RUN_DAYS[index]), 7)
                    }
                completedRun(f, saved, RunKind.MAINTENANCE, startedAt)
            }
        }
    }

    private fun arrivedOnFinish(runs: List<RunRecord>): Map<Id, Instant> = runs.associate { it.id to requireNotNull(it.endedAt) }

    // 화·목·토.
    private val PAST_RUN_DAYS = listOf(1L, 3L, 5L)

    // 늘리기 여정 표본의 고정 시간(30분).
    private const val JOURNEY_FIXED_MS = 30L * 60_000

    // 다음 여정 샘플. 마지막 단계(5km)를 고정 시간 안 5.08km로 깨고 최종 목표 6km로 다음 목표를 정한다.
    private const val NEXT_JOURNEY_CLEARED_DISTANCE = 5_080.0
    private const val NEXT_JOURNEY_FINAL_DISTANCE = 6_000.0

    // 긴 휴식 샘플의 첫 측정은 마지막 완료 러닝(20일 전)보다 앞선 주에 둔다.
    private const val LONG_BREAK_ASSESSMENT_WEEKS = 6L

    // 목표 변경 샘플의 새 고정 거리. 이 거리를 쉬지 않고 달린 기록이 없어야 1단계에 0.9를 적용한다.
    private const val GOAL_CHANGE_DISTANCE = 5_000.0

    // 재측정 샘플. 2.5km/20분이면 30분 예상 거리가 지금 여정 1단계 3.97km보다 짧다.
    private const val REASSESSMENT_DISTANCE = 2_500.0
    private const val REASSESSMENT_SUSTAINED_MS = 1_200_000L

    // 여정 표본 run의 페이스를 범위 중심보다 이만큼 빠르게 둔다(초/km). 범위 폭 ±15초 안이다.
    private const val JOURNEY_PACE_MARGIN_SEC_PER_KM = 5.0

    // 여정 표본 km 페이스 흔들림(±1%)과 그 위 여유(0.5%). 흔들림 최대치에서도 목표를 넘긴다.
    private const val JOURNEY_PACE_NOISE_RATIO = 0.01
    private const val JOURNEY_PACE_GUARD_RATIO = 0.005

    /**
     * 30분 늘리기 여정(최종 5km) 마지막 바로 아래 단계에서 기록 유지 하나를 마치고 마지막 단계 도전을 통과했다(2/3).
     * 도전 대상이 없어 "다음 목표 정하기"를 기다리고, 세 번째 기본 배치인 도전 차례는 기록 유지로 시작한다(FR-039, FR-044).
     */
    fun journeyComplete(f: SampleFactory): SampleBundle {
        val saved = savedSetup(f, currentStage = null, stagesBeforeLast = 1)
        val maintenance = completedRun(f, saved, RunKind.MAINTENANCE, f.now.minusSeconds(7_200))
        val challenge = completedRun(f, saved, RunKind.CHALLENGE, f.now.minusSeconds(3_600))
        val judged = judge(f, saved, listOf(maintenance, challenge))
        return bundle(f, saved, judged.runs, state = judged.state, weeklyGuides = judged.guides)
    }

    /**
     * 30분 늘리기 여정(최종 5km) 마지막 19단계(5km)를 고정 시간 안 거리 5.08km로 깨고, 같은 30분에 최종 목표 6km로 다음 목표를
     * 정했다(US6-6). 2번째 여정 1단계는 0.9 없이 "30분 동안 5.08km"이고 단계 번호는 1부터 다시 쓴다(FR-039).
     * 1번째 여정은 NEXT_JOURNEY로 끝나고 그 여정의 기록·판정은 그대로 남는다.
     */
    fun nextJourney(f: SampleFactory): SampleBundle {
        val saved = savedSetup(f, currentStage = null, stagesBeforeLast = 1)
        val cleared = fixedTimeRun(f, saved, f.now.minusSeconds(7_200), NEXT_JOURNEY_CLEARED_DISTANCE, inRangeTimeRatio = 0.8)
        val judged = judge(f, saved, listOf(cleared))
        val clearedRun = judged.runs.single()
        val previous = requireNotNull(saved.setup.journey)
        val fixed = Goal(Axis.DURATION, durationMs = JOURNEY_FIXED_MS)
        val started =
            NextJourneyRule().start(
                state = judged.state,
                ladder = saved.ladder,
                previousJourney = previous,
                basis = NextJourneyRule.Basis(clearedRun, saved.setup.assessment.measurement, saved.setup.assessment.run),
                input = NextGoalInput(Axis.DURATION, fixed, fixed.copy(distanceMeters = NEXT_JOURNEY_FINAL_DISTANCE)),
                journeyGoal = null,
                profile = saved.setup.profile,
                clock = FixedClock(f.now.minusSeconds(600), f.zone),
            )
        // 최종 목표를 바꿨으니 002 프로필에도 같이 저장한다(FR-039).
        val profile =
            started.profileGoal?.let {
                saved.setup.profile.copy(
                    axis = it.axis,
                    goal = it.goal,
                    targetDistanceMeters = it.targetDistanceMeters,
                )
            }
                ?: saved.setup.profile
        val ending = requireNotNull(started.ending)
        return f
            .stageBundle(
                setup = saved.setup,
                stageRuns = judged.runs,
                state = started.state,
                replacements = listOf(started.history),
                profile = profile,
                journeys = listOf(previous.copy(endedAt = ending.endedAt, endReason = ending.reason), started.journey),
            ).copy(stageLadders = listOf(saved.ladder, started.ladder), weeklyRunGuides = judged.guides)
    }

    /**
     * 30분 늘리기 여정 마지막 단계를 20일 전에 깨고 다음 목표를 정하지 않았다. 그 뒤 10일 전 기록 유지 하나는 30분을 못 채우고
     * 중단해 마지막 러닝 기준에서 빠진다. 다음 목표 대기이고 마지막 완료 러닝에서 14일을 넘겨 실력 재기를 먼저 안내한다(FR-040).
     */
    fun nextGoalLongBreak(f: SampleFactory): SampleBundle {
        val currentWeek = WeekCalendar.weekOf(f.now, f.zone)
        val saved =
            savedSetup(f, currentStage = null, stagesBeforeLast = 1, assessmentWeek = currentWeek.minusWeeks(LONG_BREAK_ASSESSMENT_WEEKS))
        val cleared = completedRun(f, saved, RunKind.CHALLENGE, f.now.minus(Duration.ofDays(20)))
        val awaiting = saved.copy(setup = saved.setup.copy(state = judge(f, saved, listOf(cleared)).state))
        val stopped = completedRun(f, awaiting, RunKind.MAINTENANCE, f.now.minus(Duration.ofDays(10)), distanceFactor = 0.3)
        check(stopped.tracking.completed == false) { "Long break sample must stop before the fixed time" }
        val judged = judge(f, saved, listOf(cleared, stopped))
        return bundle(f, saved, judged.runs, state = judged.state, weeklyGuides = judged.guides)
    }

    /**
     * 쉬지 않고 달린 시간 3분(300m, 걷기 기준보다 느린 측정)이고 시간 고정 30분이다(US6-4). 버티기 1단계는 3분 × 0.9 = 2분 42초이고,
     * 30단계로 30분에 닿지 못해 중간 목표 후보 중 기본 선택(가장 큰 값)을 여정 목표로 둔다(FR-010, FR-036). 2026-11-09부터 처음 달려요
     * 최장 연속 구간 입력은 없다(004 T169).
     */
    fun firstJourneyIntermediate(f: SampleFactory): SampleBundle =
        bundle(
            f,
            savedSetup(
                f,
                profileGoal = Goal(Axis.DURATION, durationMs = JOURNEY_FIXED_MS),
                measured = 300.0 to 180_000L,
                currentStage = 1,
            ),
        )

    /** 3km/20분 측정, 30분 고정·최종 5km → 늘리기 1단계 3.97km, 19단계(stage-interfaces §8). */
    fun firstJourneyExtend(f: SampleFactory): SampleBundle =
        bundle(f, savedSetup(f, profileGoal = Goal(Axis.DURATION, durationMs = 30L * 60_000, distanceMeters = 5_000.0), currentStage = 1))

    /** 4km/26분 측정, 10km 고정 → 줄이기 1단계 75:59, 2단계 73:31. */
    fun firstJourneyReduce(f: SampleFactory): SampleBundle =
        bundle(
            f,
            savedSetup(f, profileGoal = Goal(Axis.DISTANCE, distanceMeters = 10_000.0), measured = 4_000.0 to 1_560_000L, currentStage = 1),
        )

    /** 1.1km/10분 측정, 30분 고정 → 1단계 페이스가 걷기 기준보다 느려 버티기 9분 → 30분, 2단계 9분 37초. */
    fun firstJourneyHold(f: SampleFactory): SampleBundle =
        bundle(
            f,
            savedSetup(f, profileGoal = Goal(Axis.DURATION, durationMs = 30L * 60_000), measured = 1_100.0 to 600_000L, currentStage = 1),
        )

    private data class SavedSetup(
        val setup: StageSetup,
        val ladder: StageLadder,
    )

    private data class JudgedSamples(
        val state: StageState,
        val runs: List<RunRecord>,
        val guides: List<WeeklyRunGuide>,
    )

    /** 시계가 월요일 새벽이어도 이전 주에 시작한 표본은 저장된 소속 주에 남긴다. */
    private fun judge(
        f: SampleFactory,
        saved: SavedSetup,
        runs: List<RunRecord>,
        finalizedAt: (RunRecord) -> Instant = { it.endedAt!!.plusSeconds(2) },
    ): JudgedSamples {
        var state = saved.setup.state
        val currentGuide = guide(f, saved.ladder.axis)
        val guides = linkedMapOf(currentGuide.weekStart to currentGuide)
        val judged =
            runs.map { run ->
                val week = run.start.belongingWeek
                val weeklyGuide =
                    guides.getOrPut(week) {
                        val createdAt = week.atStartOfDay(f.zone).toInstant()
                        currentGuide.copy(weekStart = week, createdAt = createdAt, updatedAt = createdAt)
                    }
                val decision = JudgementRule().apply(state, run, JudgementContext(saved.ladder, weeklyGuide, finalizedAt(run)))
                state = decision.stageState ?: state
                decision.weeklyGuide?.let { guides[week] = it }
                run.copy(judgement = decision.judgement)
            }
        return JudgedSamples(state, judged, guides.values.sortedBy { it.weekStart })
    }

    /**
     * stage-2.0.0 첫 여정 표본. 측정값([measured] = 쉬지 않고 달린 거리·시간)으로 `JourneyRules.firstJourney`를 부르고,
     * 그 결과를 담은 예약으로 `createInitialLadder`가 만든 사다리·001 Journey를 그대로 쓴다. [currentStage]가 null이면 마지막 단계에서
     * [stagesBeforeLast]만큼 아래 단계다.
     * 측정 run 궤적은 001 표본 그대로 두고 측정 결과의 거리·시간만 spec 예시 값으로 맞춘다.
     */
    private fun savedSetup(
        f: SampleFactory,
        profileGoal: Goal = Goal(Axis.DURATION, durationMs = 30L * 60_000, distanceMeters = 5_000.0),
        measured: Pair<Double, Long> = 3_000.0 to 1_200_000L,
        currentStage: Int? = 5,
        assessmentWeek: LocalDate = f.lastMonday.minusWeeks(1),
        stagesBeforeLast: Int = 0,
    ): SavedSetup {
        val axis = profileGoal.axis
        val placeholder =
            JourneySpec(
                kind = if (axis == Axis.DURATION) JourneyKind.EXTEND else JourneyKind.REDUCE,
                fixedGoal =
                    if (axis == Axis.DURATION) {
                        Goal(Axis.DURATION, durationMs = profileGoal.durationMs)
                    } else {
                        Goal(Axis.DISTANCE, distanceMeters = profileGoal.distanceMeters)
                    },
                stageCount = Journey.MAX_STAGE_COUNT,
            )
        val base = f.stageSetup(currentStage = 1, assessmentWeek = assessmentWeek, journeySpec = placeholder, goal = profileGoal)
        val (distance, sustainedMs) = measured
        val measurement =
            base.assessment.measurement.copy(
                distanceMeters = distance,
                sustainedMs = sustainedMs,
                comfortablePaceSecPerKm = sustainedMs / distance,
            )
        val preview = DefaultJourneyRules().firstJourney(measurement, requireNotNull(ProfileStageTarget.of(base.profile)))
        val reservation =
            base.reservation.copy(
                recommendedFirstGoal = preview.firstStageGoal,
                selectedFirstGoal = preview.firstStageGoal,
                recommendedPace = preview.firstPaceRange,
                journeyKind = preview.kind,
            )
        val appliedAt = requireNotNull(reservation.appliedAt)
        val initial =
            StageRuleEngineImpl().createInitialLadder(
                reservation,
                LadderChoice.DEFAULT,
                requireNotNull(base.profile.weeklyFrequency),
                FixedClock(appliedAt, f.zone),
                // 30단계로 여정 목표에 못 닿으면 003 측정 결과 화면의 기본 선택(가장 큰 중간 목표)으로 만든다.
                journeyGoal = preview.defaultIntermediate,
            )
        val ladder = initial.ladder
        val journey = requireNotNull(initial.journey)
        val calculator = LadderCalculator()
        val stage = currentStage ?: (ladder.maxStageNumber - stagesBeforeLast)
        val step = requireNotNull(calculator.stepAt(ladder, stage))
        return SavedSetup(
            base.copy(
                assessment =
                    base.assessment.copy(
                        measurement = measurement,
                    ),
                reservation = reservation.copy(appliedLadderId = ladder.id, appliedJourneyId = journey.id),
                state =
                    base.state.copy(
                        currentStageNumber = stage,
                        reachedAt = if (stage == 1) appliedAt else f.at(f.lastMonday.minusDays(2), 8),
                        ladderId = ladder.id,
                        firstStageGoal = ladder.firstStageGoal,
                        maintenanceGoal = step.maintenanceGoal,
                        challengeGoal = step.challengeGoal,
                        targetPace = step.paceRange,
                        belongingWeek = WeekCalendar.weekOf(f.now, f.zone),
                        journeyId = journey.id,
                        journeyKind = journey.kind,
                    ),
                goalFor = { n -> requireNotNull(calculator.stepAt(ladder, n)).maintenanceGoal },
                journey = journey,
            ),
            ladder,
        )
    }

    /** 001의 표본 궤적을 재사용하고 시작 목표·페이스·연속 완료 근거를 저장된 사다리에 맞춘다. */
    private fun completedRun(
        f: SampleFactory,
        saved: SavedSetup,
        kind: RunKind,
        startedAt: Instant,
        stage: StageSelection = StageSelection.Current,
        paceSecPerKm: Double? = null,
        distanceFactor: Double = 1.2,
    ): RunRecord {
        val target =
            requireNotNull(
                SelectionPolicy()
                    .resolve(saved.setup.state, saved.ladder, RunSelection(RunSlotKind.valueOf(kind.name), stage), saved.setup.profile)
                    .getOrNull(),
            )
        val goal = target.goal
        val durationGoal = goal.durationMs
        val center = (target.paceRange.fastSecPerKm + target.paceRange.slowSecPerKm) / 2.0
        // 여정 표본은 목표 페이스 범위 안에서 조금 빠르게 달려 늘리기는 고정 시간 안 거리, 줄이기는 목표 기록을 넘긴다.
        val journeyRun = saved.setup.journey != null
        val goalDistance = goal.distanceMeters
        // km 페이스가 흔들려도 늘리기는 고정 시간 안 거리, 줄이기는 목표 기록을 넘기는 가장 느린 페이스. owner마다 표본 난수가 달라
        // 목표 바로 옆 페이스면 통과 표본이 가끔 실패로 판정됐다(StageDebugSessionTest flaky, 2026-11-11).
        val passingPace =
            when {
                durationGoal != null && goalDistance != null -> durationGoal / 1_000.0 / (goalDistance / 1_000.0)
                goalDistance != null && goal.targetTimeMs != null -> goal.targetTimeMs!! / 1_000.0 / (goalDistance / 1_000.0)
                else -> null
            }?.div(1 + JOURNEY_PACE_NOISE_RATIO + JOURNEY_PACE_GUARD_RATIO)
        val pace =
            paceSecPerKm ?: if (journeyRun) {
                minOf(center - JOURNEY_PACE_MARGIN_SEC_PER_KM, passingPace ?: Double.MAX_VALUE)
            } else {
                center
            }
        val distance =
            when {
                journeyRun && durationGoal != null && goalDistance != null -> goalDistance * distanceFactor
                goalDistance != null -> goalDistance
                else -> durationGoal!!.toDouble() / pace * 1.1
            }
        val run =
            f
                .stageRun(
                    setup = saved.setup,
                    kind = kind,
                    stage = target.selectedStageNumber,
                    spec =
                        TrackSpec(
                            startedAt = startedAt,
                            distanceMeters = distance,
                            paceSecPerKm = pace,
                            withGap = false,
                            paceNoiseRatio = if (journeyRun) JOURNEY_PACE_NOISE_RATIO else DEFAULT_PACE_NOISE_RATIO,
                        ),
                ).run
        return run.copy(
            start =
                run.start.copy(
                    currentStageNumber = target.currentStageNumber,
                    selectedStageNumber = target.selectedStageNumber,
                    challengeStageNumber = target.challengeStageNumber,
                    challengeGoal = target.challengeGoal,
                    targetPace = target.paceRange,
                ),
            tracking =
                if (durationGoal != null) {
                    run.tracking.copy(
                        maxContinuousMovingMs = run.tracking.movingMs,
                        durationGoalAchieved = run.tracking.movingMs >= durationGoal,
                        goalCompletedAt = startedAt.plusMillis(durationGoal),
                    )
                } else {
                    run.tracking
                },
            judgement = Judgement.initial(),
        )
    }

    private fun guide(
        f: SampleFactory,
        axis: Axis,
    ): WeeklyRunGuide =
        WeeklyRunGuide(
            userId = f.owner,
            weekStart = WeekCalendar.weekOf(f.now, f.zone),
            zoneId = f.zone,
            weeklyFrequency = 3,
            axis = axis,
            slotKinds = WeeklyPlanner().slotKinds(3),
            recognizedRunIds = emptySet(),
            lowerStageSuggestedAt = null,
            createdAt = WeekCalendar.weekOf(f.now, f.zone).atStartOfDay(f.zone).toInstant(),
            revision = 0,
            updatedAt = f.now,
        )

    private fun bundle(
        f: SampleFactory,
        saved: SavedSetup,
        runs: List<RunRecord> = emptyList(),
        state: StageState = saved.setup.state,
        weeklyGuides: List<WeeklyRunGuide> = listOf(guide(f, saved.ladder.axis)),
    ): SampleBundle =
        f.stageBundle(saved.setup, runs, state = state).copy(stageLadders = listOf(saved.ladder), weeklyRunGuides = weeklyGuides)

    /** 30분 늘리기 여정(최종 5km) 5단계의 새 주. 주 3회, 이번 주 완료 0이고 기본 배치는 유지/유지/도전이다. */
    fun week3xFresh(f: SampleFactory): SampleBundle = bundle(f, savedSetup(f))
}
