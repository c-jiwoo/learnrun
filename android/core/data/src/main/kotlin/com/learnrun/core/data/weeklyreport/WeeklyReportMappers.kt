package com.learnrun.core.data.weeklyreport

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.weeklyreport.WeeklyAi
import com.learnrun.core.domain.weeklyreport.WeeklyAiSections
import com.learnrun.core.domain.weeklyreport.WeeklyGoal
import com.learnrun.core.domain.weeklyreport.WeeklyGoalStatus
import com.learnrun.core.domain.weeklyreport.WeeklyPick
import com.learnrun.core.domain.weeklyreport.WeeklyPickRole
import com.learnrun.core.domain.weeklyreport.WeeklyPrevious
import com.learnrun.core.domain.weeklyreport.WeeklyReport
import com.learnrun.core.domain.weeklyreport.WeeklyReportListItem
import com.learnrun.core.domain.weeklyreport.WeeklySummaryValues
import com.learnrun.core.domain.weeklyreport.WeeklyVerdict
import kotlinx.serialization.builtins.ListSerializer

/**
 * 서버 응답을 Room 행으로 바꾼다. GENERATED가 아니면 AI 글을 두지 않는다. 알 수 없는 AI 상태(새 서버 상태)는 버리지 않고 HIDDEN처럼 AI 글 없이
 * 저장한다. 버리면 증분 조회 cursor가 지나가 그 주 수치·카드까지 영영 받지 못한다.
 */
internal fun WeeklyReportViewDto.toEntity(): WeeklyReportEntity {
    val status = WeeklyAiStatusCode.entries.firstOrNull { it.name == aiStatus } ?: WeeklyAiStatusCode.HIDDEN
    return WeeklyReportEntity(
        weekStart = weekStart,
        summary = NetworkJson.json.encodeToString(WeeklySummaryDto.serializer(), summary),
        picks = NetworkJson.json.encodeToString(ListSerializer(WeeklyPickDto.serializer()), picks),
        aiStatus = status,
        aiSections =
            aiSections
                ?.takeIf { status == WeeklyAiStatusCode.GENERATED }
                ?.let { NetworkJson.json.encodeToString(WeeklyAiSectionsDto.serializer(), it) },
        aggregatedAt = aggregatedAt,
        hasLaterRuns = hasLaterRuns,
        readAt = readAt,
        revision = revision,
        updatedAt = updatedAt,
    )
}

internal fun WeeklyReportEntity.summaryDto(): WeeklySummaryDto = NetworkJson.json.decodeFromString(WeeklySummaryDto.serializer(), summary)

internal fun WeeklyReportEntity.toListItem(): WeeklyReportListItem {
    val values = summaryDto()
    return WeeklyReportListItem(weekStart, values.runCount, values.distanceMeters, isNew = readAt == null)
}

/** 화면에 보일 상세. 알 수 없는 카드 값은 그 카드만 뺀다. */
internal fun WeeklyReportEntity.toDomain(): WeeklyReport {
    val values = summaryDto()
    return WeeklyReport(
        weekStart = weekStart,
        summary =
            WeeklySummaryValues(
                runCount = values.runCount,
                distanceMeters = values.distanceMeters,
                movingMs = values.movingMs,
                goal =
                    WeeklyGoal(
                        status = WeeklyGoalStatus.entries.firstOrNull { it.name == values.goal.status } ?: WeeklyGoalStatus.NOT_APPLICABLE,
                        completed = values.goal.completed,
                        target = values.goal.target,
                    ),
                previous = values.previous?.let { WeeklyPrevious(it.runCount, it.distanceMeters, it.movingMs) },
            ),
        picks =
            NetworkJson.json
                .decodeFromString(ListSerializer(WeeklyPickDto.serializer()), picks)
                .mapNotNull { it.toDomain() },
        ai = ai(),
        aggregatedAt = aggregatedAt,
        hasLaterRuns = hasLaterRuns,
    )
}

private fun WeeklyReportEntity.ai(): WeeklyAi {
    val sections = aiSections
    if (aiStatus != WeeklyAiStatusCode.GENERATED || sections == null) return WeeklyAi.Hidden
    val dto = NetworkJson.json.decodeFromString(WeeklyAiSectionsDto.serializer(), sections)
    return WeeklyAi.Shown(
        WeeklyAiSections(
            summary = dto.summary,
            best = dto.picks?.best,
            worst = dto.picks?.worst,
            trends = dto.trends,
            plan = dto.plan,
        ),
    )
}

private fun WeeklyPickDto.toDomain(): WeeklyPick? {
    val role = WeeklyPickRole.entries.firstOrNull { it.name == role } ?: return null
    val kind = RunKind.entries.firstOrNull { it.name == kind } ?: return null
    val verdict = WeeklyVerdict.entries.firstOrNull { it.name == verdict } ?: return null
    return WeeklyPick(role, Id(runId), localDate, kind, distanceMeters, verdict)
}
