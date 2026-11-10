package com.learnrun.core.simulator.scenario

import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.simulator.runner.RunnerModel
import kotlin.math.ceil

// 결과별 시나리오(FR-039)의 비율 정의. 시나리오 파일의 선택 필드 `outcome`이다.
// 시나리오에 적힌 endAtMs·러너·이벤트는 이 비율을 시나리오 자신의 목표·목표 페이스 범위에 적용한 값이고,
// 반영 모드 "지금 계정 상태"로 시작하면 같은 비율을 앱이 준비한 이번 러닝 목표·범위에 다시 적용한다([OutcomeScaling]).

/** 목표 페이스 범위의 기준점. MIDDLE은 빠른 쪽·느린 쪽 경계의 가운데다. */
enum class PaceAnchor { MIDDLE, FAST, SLOW }

/** 범위 기준점 × (1 + [offsetRatio]). FAST에 -0.1이면 빠른 쪽 경계보다 10% 빠르고, SLOW에 0.1이면 느린 쪽 경계보다 10% 느리다. */
data class OutcomePace(
    val anchor: PaceAnchor,
    val offsetRatio: Double,
) {
    fun resolve(range: PaceRange): Double {
        val base =
            when (anchor) {
                PaceAnchor.MIDDLE -> (range.fastSecPerKm + range.slowSecPerKm) / 2
                PaceAnchor.FAST -> range.fastSecPerKm
                PaceAnchor.SLOW -> range.slowSecPerKm
            }
        // 파일과 화면에서 읽기 쉽게 0.1초/km 단위로 맞춘다.
        return Math.round(base * (1 + offsetRatio) * 10) / 10.0
    }
}

/** [everyMeters]마다 평소 페이스와 [pace]를 번갈아 달린다. 첫 구간은 평소 페이스다. */
data class OutcomeSwing(
    val pace: OutcomePace,
    val everyMeters: Double,
)

/** 종료 시각 × [startRatio]부터 피로 곡선을 켜고 끝 페이스를 [endPace]로 둔다. 곡선 길이·심박·케이던스 끝값은 시나리오 값을 쓴다. */
data class OutcomeFatigue(
    val startRatio: Double,
    val endPace: OutcomePace,
)

/**
 * [lengthRatio]는 목표 대비 길이다. 시간 목표면 종료 시각 = 목표 시간 × 비율, 거리 목표면 목표 거리 × 비율을 정한 페이스로 달리는 시간이다.
 * null이면 목표와 상관없이 시나리오의 endAtMs를 그대로 쓴다(짧은 기록처럼 길이가 절대값인 결과).
 */
data class ScenarioOutcome(
    val lengthRatio: Double?,
    val pace: OutcomePace,
    val swing: OutcomeSwing?,
    val fatigue: OutcomeFatigue?,
)

/** 비율을 적용한 결과. [scenario]는 종료 시각·종료 명령·러너 페이스·흔들림 이벤트를 다시 정한 시나리오다. */
data class OutcomeApplied(
    val scenario: Scenario,
    val goal: Goal,
    val paceRange: PaceRange,
    val basePaceSecPerKm: Double,
    val swingPaceSecPerKm: Double?,
    val fatigueStartAtMs: Long?,
)

object OutcomeScaling {
    /** 흔들림 이벤트 id 앞부분. 다시 적용할 때 이 이벤트만 지우고 새로 만든다. */
    const val SWING_EVENT_PREFIX = "outcome-swing-"
    const val FINISH_EVENT_ID = "finish"

    /** 적용 결과. 적용할 수 없으면 [Rejected]에 화면·로그에 보일 이유를 둔다. */
    sealed interface Result {
        data class Applied(
            val applied: OutcomeApplied,
        ) : Result

        data class Rejected(
            val reason: String,
        ) : Result
    }

    /** 시간 목표에 거리도 있을 때 가운데 페이스를 목표 거리 페이스보다 이 비율만큼 빠르게 둔다. */
    const val GOAL_DISTANCE_MARGIN_RATIO = 0.02

    /**
     * 러너 평소 페이스. 늘리기 여정처럼 시간 목표에 거리도 있으면(고정 시간 안에 목표 거리) 범위 가운데가 곧 목표 거리 페이스라,
     * 가운데로 달리면 측정 손실만큼 거리가 모자라 통과형 결과가 실패로 바뀐다. 그래서 MIDDLE 기준점 자체를
     * 목표 거리 페이스보다 [GOAL_DISTANCE_MARGIN_RATIO]만큼 빠르게 두되 범위의 빠른 쪽 경계보다 빠르게는 두지 않고, 그 위에 offsetRatio를 곱한다.
     * 시나리오 자신의 목표에는 거리가 없어 파일 값은 그대로다.
     */
    private fun basePace(
        pace: OutcomePace,
        goal: Goal,
        range: PaceRange,
    ): Double {
        val durationMs = goal.durationMs
        val distance = goal.distanceMeters
        if (pace.anchor != PaceAnchor.MIDDLE || durationMs == null || distance == null || distance <= 0) return pace.resolve(range)
        val middle = (range.fastSecPerKm + range.slowSecPerKm) / 2
        val goalPace = durationMs / 1_000.0 / (distance / 1_000.0)
        val anchor = minOf(middle, maxOf(goalPace * (1 - GOAL_DISTANCE_MARGIN_RATIO), range.fastSecPerKm))
        return Math.round(anchor * (1 + pace.offsetRatio) * 10) / 10.0
    }

    /** 코스 길이 여유. 예상 이동 거리의 이 비율만큼 더 길게 둔다. */
    const val COURSE_MARGIN_RATIO = 0.1

    /** [scale]과 같고 적용할 수 없으면 null이다. */
    fun apply(
        scenario: Scenario,
        goal: Goal,
        range: PaceRange,
    ): OutcomeApplied? = (scale(scenario, goal, range) as? Result.Applied)?.applied

    /**
     * [scenario]의 `outcome`을 [goal]·[range]에 적용한다. outcome이 없거나 목표에 시간·거리가 없거나 종료 시각이 입력 간격보다 짧으면 거절한다.
     * 종료 명령(RUN_COMMAND FINISH)과 흔들림 이벤트만 다시 만들고, 다른 이벤트는 새 종료 시각 전 것만 남긴다.
     * 코스는 종료 시각까지 달릴 거리(흔들림·피로 곡선 포함)에 여유를 더한 만큼 바퀴 수를 다시 정한다. 코스 끝에 닿으면 러너가 멈춰 결과가 바뀌기 때문이다.
     * 폐경로가 아니라 반복할 수 없는 코스가 그보다 짧으면 거절한다.
     * 같은 목표·범위로 다시 적용하면 같은 시나리오가 나온다(기본 시나리오 파일이 이 값으로 만들어졌다).
     */
    fun scale(
        scenario: Scenario,
        goal: Goal,
        range: PaceRange,
    ): Result {
        val outcome = scenario.outcome ?: return Result.Rejected("시나리오에 결과 비율(outcome)이 없다")
        val base = basePace(outcome.pace, goal, range)
        val swing = outcome.swing?.let { it.pace.resolve(range) to it.everyMeters }
        val endAtMs =
            when (val ratio = outcome.lengthRatio) {
                null -> {
                    scenario.endAtMs
                }

                else -> {
                    lengthMs(goal, ratio, base, swing, scenario.inputIntervalMs)
                        ?: return Result.Rejected("이번 러닝 목표에 시간·거리가 없어 길이 비율을 적용하지 못했다: $goal")
                }
            }
        if (endAtMs < scenario.inputIntervalMs) {
            return Result.Rejected("비율로 정한 종료 시각(${endAtMs}ms)이 입력 간격(${scenario.inputIntervalMs}ms)보다 짧다")
        }
        val swingEvents = swing?.let { (pace, every) -> swingEvents(base, pace, every, endAtMs, scenario.inputIntervalMs) }.orEmpty()
        val kept =
            scenario.events
                .filterNot {
                    it.eventId.startsWith(SWING_EVENT_PREFIX) || it.payload == EventPayload.RunCommand(RunAction.FINISH)
                }.filter { it.atMs < endAtMs }
        val finish = ScheduledEvent(FINISH_EVENT_ID, endAtMs, 0, null, EventPayload.RunCommand(RunAction.FINISH))
        val events = (kept + swingEvents + finish).sortedWith(compareBy<ScheduledEvent> { it.atMs }.thenBy { it.order })
        val fatigueStart = outcome.fatigue?.let { roundTo(endAtMs * it.startRatio, scenario.inputIntervalMs) }
        val curve =
            outcome.fatigue?.let {
                // 곡선 끝이 종료 시각을 넘지 않게 시작을 당긴다.
                val start = minOf(fatigueStart!!, endAtMs - scenario.runner.fatigueCurve.durationMs).coerceAtLeast(0)
                scenario.runner.fatigueCurve.copy(enabled = true, startAtMs = start, endPaceSecPerKm = it.endPace.resolve(range))
            } ?: scenario.runner.fatigueCurve
        val runner = scenario.runner.copy(basePaceSecPerKm = base, fatigueCurve = curve)
        val course =
            when (val fitted = fitCourse(scenario.course, distanceMeters(runner, events, endAtMs, scenario.inputIntervalMs))) {
                is Fitted.Course -> fitted.course
                is Fitted.TooShort -> return Result.Rejected(fitted.reason)
            }
        val scaled =
            scenario.copy(
                endAtMs = endAtMs,
                runner = runner,
                course = course,
                events = events,
                expected = scenario.expected.copy(assertions = scenario.expected.assertions.map { it.atEnd(scenario.endAtMs, endAtMs) }),
            )
        return Result.Applied(OutcomeApplied(scaled, goal, range, base, swing?.first, curve.startAtMs.takeIf { outcome.fatigue != null }))
    }

    /** 러너 모델로 종료 시각까지 실제로 달릴 거리(m). 입력 생성기와 같은 간격·같은 이벤트 적용 순서로 적분한다. */
    fun distanceMeters(
        runner: VirtualRunner,
        events: List<ScheduledEvent>,
        endAtMs: Long,
        intervalMs: Long,
    ): Double {
        val model = RunnerModel(runner)
        val pending = events.sortedWith(compareBy<ScheduledEvent> { it.atMs }.thenBy { it.order }).toMutableList()
        var atMs = 0L
        while (atMs < endAtMs) {
            while (pending.isNotEmpty() && pending.first().atMs <= atMs) model.apply(pending.removeAt(0).payload)
            val next = minOf(atMs + intervalMs, endAtMs)
            model.advance(atMs, next)
            atMs = next
        }
        return model.trueDistanceMeters
    }

    private sealed interface Fitted {
        data class Course(
            val course: VirtualCourse,
        ) : Fitted

        data class TooShort(
            val reason: String,
        ) : Fitted
    }

    // 폐경로면 필요한 거리 + 여유를 덮는 바퀴 수로 바꾸고, 아니면 지금 길이로 덮는지만 본다.
    private fun fitCourse(
        course: VirtualCourse,
        meters: Double,
    ): Fitted {
        val needed = meters * (1 + COURSE_MARGIN_RATIO)
        val closed =
            course.points.size >= 2 &&
                course.points.first().let { it.lat == course.points.last().lat && it.lon == course.points.last().lon }
        if (!closed) {
            val total = course.totalDistanceMeters * course.repeatCount
            return if (total >= needed) {
                Fitted.Course(course)
            } else {
                Fitted.TooShort("코스 ${course.courseId}(${total.toLong()}m)가 예상 이동 거리 ${meters.toLong()}m보다 짧고 폐경로가 아니라 반복할 수 없다")
            }
        }
        val laps = ceil(needed / course.totalDistanceMeters).toLong().coerceAtLeast(1)
        if (laps > ScenarioParser.MAX_REPEAT) {
            return Fitted.TooShort(
                "예상 이동 거리 ${meters.toLong()}m를 덮으려면 코스 ${course.courseId}를 ${laps}바퀴 돌아야 해 상한 ${ScenarioParser.MAX_REPEAT}바퀴를 넘는다",
            )
        }
        return Fitted.Course(course.copy(repeatCount = laps.toInt()))
    }

    // 끝 시각에 보던 기대 결과는 새 끝 시각으로 옮긴다. 다른 시각은 그대로 둔다.
    private fun Assertion.atEnd(
        oldEndAtMs: Long,
        newEndAtMs: Long,
    ): Assertion = if (atMs == oldEndAtMs) copy(atMs = newEndAtMs) else copy(atMs = minOf(atMs, newEndAtMs))

    private fun lengthMs(
        goal: Goal,
        ratio: Double,
        base: Double,
        swing: Pair<Double, Double>?,
        intervalMs: Long,
    ): Long? {
        goal.durationMs?.let { return roundTo(it * ratio, intervalMs) }
        val distance = goal.distanceMeters ?: return null
        val meters = distance * ratio
        // 정한 페이스로 목표 거리 × 비율에 닿는 시각. 흔들림이 있으면 구간마다 다른 페이스로 더한다.
        val seconds =
            if (swing == null) {
                meters / 1_000.0 * base
            } else {
                val (pace, every) = swing
                var covered = 0.0
                var total = 0.0
                var index = 0
                while (covered < meters) {
                    val step = minOf(every, meters - covered)
                    total += step / 1_000.0 * (if (index % 2 == 0) base else pace)
                    covered += step
                    index++
                }
                total
            }
        return ceil(seconds * 1_000 / intervalMs).toLong() * intervalMs
    }

    // 구간 경계마다 페이스를 바꾼다. 홀수 번째 경계는 흔들림 페이스로, 짝수 번째는 지정을 풀어 평소 페이스로 돌아간다.
    private fun swingEvents(
        base: Double,
        pace: Double,
        everyMeters: Double,
        endAtMs: Long,
        intervalMs: Long,
    ): List<ScheduledEvent> =
        buildList {
            var atMs = 0.0
            var index = 0
            while (true) {
                atMs += everyMeters / 1_000.0 * (if (index % 2 == 0) base else pace) * 1_000
                // 입력은 [intervalMs]마다 만들므로 경계도 그 간격에 맞춘다.
                val at = roundTo(atMs, intervalMs)
                if (at >= endAtMs) break
                index++
                val value = if (index % 2 == 1) pace else null
                add(ScheduledEvent("$SWING_EVENT_PREFIX$index", at, 0, null, EventPayload.RunnerOverride(OverrideField.PACE, value, false)))
            }
        }

    private fun roundTo(
        value: Double,
        unit: Long,
    ): Long = Math.round(value / unit) * unit
}
