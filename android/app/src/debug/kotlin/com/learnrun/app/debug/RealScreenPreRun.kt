package com.learnrun.app.debug

import com.learnrun.app.R
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.interval.IntervalPlanInput
import com.learnrun.core.domain.interval.IntervalPlanner
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.prerun.PainArea
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.PermissionCardKind
import com.learnrun.core.domain.prerun.model.PreRunCheckIn
import com.learnrun.core.domain.prerun.model.PreRunPrimaryAction
import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.prerun.model.RunModeLock
import com.learnrun.core.domain.prerun.model.RunModeOption
import com.learnrun.core.domain.prerun.model.RunModeSummary
import com.learnrun.core.domain.prerun.model.WindForecast
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.usecase.ResolveRunSelection
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.prerun.PreRunPlans
import com.learnrun.feature.assessment.guide.FirstAssessmentGuideCard
import com.learnrun.feature.interval.plan.IntervalPlanSection
import com.learnrun.feature.prerun.PreRunScreen
import com.learnrun.feature.prerun.PreRunSlots
import com.learnrun.feature.stage.selection.RunSelectionPanel
import com.learnrun.prototype.PrototypeGroup
import com.learnrun.prototype.PrototypeScreen
import java.time.Instant
import java.time.ZoneId

// 005 달리기 시작. 카운트다운(220:2)은 feature/prerun에 아직 없어 넣지 않았다.

internal fun preRunGroup() =
    PrototypeGroup(
        title = R.string.debug_screens_group_prerun,
        screens =
            listOf(
                PrototypeScreen(
                    title = R.string.debug_screens_prerun_start,
                    figmaNodes = listOf("218:2", "219:2"),
                    states =
                        listOf(
                            preRun("기록 도전 · GPS 찾는 중 (218:2)", PreRunDemo.challengeSearching),
                            preRun("인터벌 · GPS 잡힘 (219:2)", PreRunDemo.intervalReady),
                            preRun("방식 접힘 · 통증 있음", PreRunDemo.collapsedWithPain),
                            preRun("위치 권한 없음", PreRunDemo.permissionRequired),
                        ),
                ),
            ),
    )

private fun preRun(
    name: String,
    state: PreRunState,
) = screenState(name) { modifier ->
    PreRunScreen(
        state = state,
        slots = slots,
        onSelectionChange = {},
        onBack = {},
        modifier = modifier,
    )
}

// LearnRunNavHost가 넣는 것과 같은 slot.
private val slots =
    PreRunSlots(
        selectionPanel = { plan, selection, onSelectionChange ->
            RunSelectionPanel(plan = plan, selection = selection, onSelectionChange = onSelectionChange, onReassess = {})
        },
        intervalSection = { IntervalPlanSection(plan = it) },
        assessmentGuide = { FirstAssessmentGuideCard(plan = it) },
    )

private object PreRunDemo {
    private val clock = FixedClock(Instant.parse("2026-10-22T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val plan =
        PreRunPlans.ready(SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, SeededIdGenerator(5021).newId()))

    private val wind =
        WindForecast.Loaded(
            hours =
                listOf(
                    WeatherHour(Instant.parse("2026-10-22T08:00:00Z"), windSpeedMps = 3.0, windDirectionDegrees = 315.0),
                    WeatherHour(Instant.parse("2026-10-22T09:00:00Z"), windSpeedMps = 4.0, windDirectionDegrees = 270.0),
                ),
            strongWind = false,
        )

    private val allModes =
        listOf(
            RunModeOption(RunMode.PHONE, enabled = true, lockReason = null),
            RunModeOption(RunMode.PHONE_WATCH, enabled = true, lockReason = null),
            RunModeOption(RunMode.WATCH, enabled = true, lockReason = null),
        )

    private fun stage(
        selection: RunSelection,
        checkIn: PreRunCheckIn,
        summary: RunModeSummary,
        options: List<RunModeOption> = allModes,
        gps: GpsStatus = GpsStatus.SEARCHING,
        action: PreRunPrimaryAction = PreRunPrimaryAction.Start(enabled = false),
    ): PreRunState {
        val target = ResolveRunSelection()(plan, selection).getOrNull()
        val interval =
            target?.takeIf { selection.kind == RunSlotKind.INTERVAL }?.let {
                IntervalPlanner
                    .build(
                        IntervalPlanInput(
                            selectedKind = RunKind.INTERVAL,
                            source = IntervalSource.USER_SELECTED,
                            experience = Experience.CURRENT,
                            selectedStageNumber = it.selectedStageNumber,
                            stageTargetPace = it.paceRange,
                            mode = summary.mode,
                            heartRateBasis = null,
                        ),
                    ).getOrNull()
            }
        return PreRunState(
            screenMode = PreRunScreenMode.STAGE,
            todayPlan = plan,
            selection = selection,
            resolvedTarget = target,
            weekOrdinal = 3,
            intervalPlan = interval,
            checkIn = checkIn,
            runModeOptions = options,
            runModeSummary = summary,
            weather = wind,
            gps = gps,
            primaryAction = action,
        )
    }

    val challengeSearching =
        stage(
            selection = RunSelection(RunSlotKind.CHALLENGE),
            checkIn = PreRunCheckIn(pain = false, painAreas = emptySet(), fatigue = 2),
            summary = RunModeSummary(RunMode.PHONE, PhonePosition.ARMBAND, autoPause = true, expanded = true),
        )

    val intervalReady =
        stage(
            selection = RunSelection(RunSlotKind.INTERVAL),
            checkIn = PreRunCheckIn(pain = false, painAreas = emptySet(), fatigue = 3),
            summary = RunModeSummary(RunMode.PHONE, PhonePosition.ARMBAND, autoPause = true, expanded = true),
            options =
                listOf(
                    RunModeOption(RunMode.PHONE, enabled = true, lockReason = null),
                    RunModeOption(RunMode.PHONE_WATCH, enabled = true, lockReason = null),
                    RunModeOption(RunMode.WATCH, enabled = false, lockReason = RunModeLock.INTERVAL_NEEDS_PHONE),
                ),
            gps = GpsStatus.READY,
            action = PreRunPrimaryAction.Start(enabled = true),
        )

    val collapsedWithPain =
        stage(
            selection = RunSelection(RunSlotKind.MAINTENANCE),
            checkIn = PreRunCheckIn(pain = true, painAreas = setOf(PainArea.KNEE), fatigue = 4),
            summary = RunModeSummary(RunMode.PHONE, PhonePosition.POCKET, autoPause = false, expanded = false),
        )

    val permissionRequired =
        stage(
            selection = RunSelection(RunSlotKind.MAINTENANCE),
            checkIn = PreRunCheckIn.EMPTY,
            summary = RunModeSummary(RunMode.PHONE, PhonePosition.ARMBAND, autoPause = true, expanded = false),
            gps = GpsStatus.PERMISSION_REQUIRED,
            action = PreRunPrimaryAction.PermissionCard(PermissionCardKind.PERMISSION),
        )
}
