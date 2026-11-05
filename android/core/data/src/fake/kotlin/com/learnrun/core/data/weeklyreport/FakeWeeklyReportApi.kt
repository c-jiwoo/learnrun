package com.learnrun.core.data.weeklyreport

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.ErrorBodyDto
import com.learnrun.core.data.network.dto.ErrorDto
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.SystemClock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** fake 주간 리포트 시나리오(quickstart W1~W9). [FakeWeeklyReportApi.seed]가 시나리오마다 한 주씩 만든다. */
enum class FakeWeeklyReportScenario {
    /** 3회 · 12.4km · 1시간 18분, 주간 목표 3/3, 지지난주 2회, 짚어보기 두 개, AI 글 있음. */
    NORMAL,

    /** 수치·카드만 있고 AI 글은 검사 탈락으로 숨김. */
    AI_HIDDEN,

    /** 판정 run이 하나라 "지난주 러닝" 카드 하나. */
    ONE_PICK,

    /** 판정 run이 없어 짚어보기가 없고 목표는 해당 없음. */
    NO_PICKS,

    /** 지지난주 기록이 없어 비교하지 않음. */
    NO_COMPARISON,
}

/**
 * 서버 없이 018 `/me/weekly-reports` 계약대로 답하는 fake(fake flavor 전용). 넣어 둔 리포트를 변경 순서대로 내려 주고, 읽음은 처음 값만
 * 유지한다. 없는 주는 404 WEEKLY_REPORT_NOT_FOUND다. 처음 조회할 때 지난주부터 시나리오마다 한 주씩 채운다([seed]).
 */
class FakeWeeklyReportApi(
    private val clock: Clock = SystemClock,
) : WeeklyReportApi {
    private val lock = Any()
    private val reports = linkedMapOf<LocalDate, WeeklyReportViewDto>()
    private val reads = mutableMapOf<UUID, WeeklyReportViewDto>()
    private var seeded = false

    /** 지난주(시계 기준)부터 거슬러 시나리오마다 한 주씩 넣는다. 카드 run id는 기기에 없을 수 있어 상세가 비어 보일 수 있다. */
    fun seed(scenarios: List<FakeWeeklyReportScenario> = FakeWeeklyReportScenario.entries) =
        synchronized(lock) {
            seeded = true
            val lastWeek =
                clock
                    .now()
                    .atZone(SEOUL)
                    .toLocalDate()
                    .with(DayOfWeek.MONDAY)
                    .minusWeeks(1)
            scenarios.forEachIndexed { index, scenario ->
                val week = lastWeek.minusWeeks(index.toLong())
                reports[week] = sample(scenario, week)
            }
        }

    /** 리포트를 넣거나 바꾼다. 같은 주면 revision을 하나 올린다. */
    fun put(report: WeeklyReportViewDto) =
        synchronized(lock) {
            val previous = reports.remove(report.weekStart)
            reports[report.weekStart] = report.copy(revision = maxOf(report.revision, (previous?.revision ?: -1) + 1))
        }

    /** 리포트를 모두 지운다. 다시 채우지 않는다. */
    fun clear() =
        synchronized(lock) {
            seeded = true
            reports.clear()
        }

    private fun seedOnce() {
        if (!seeded) seed()
    }

    override suspend fun listWeeklyReportChanges(
        cursor: String?,
        limit: Int,
    ): Response<WeeklyReportPageDto> =
        synchronized(lock) {
            seedOnce()
            val after = cursor?.toIntOrNull() ?: 0
            val items = reports.values.toList()
            val page = items.drop(after).take(limit)
            Response.success(WeeklyReportPageDto(page, (after + page.size).toString(), after + page.size < items.size))
        }

    override suspend fun getWeeklyReport(weekStart: LocalDate): Response<WeeklyReportViewDto> =
        synchronized(lock) {
            seedOnce()
            reports[weekStart]?.let { Response.success(it) } ?: notFound()
        }

    override suspend fun putWeeklyReportRead(
        weekStart: LocalDate,
        body: WeeklyReportReadPutDto,
    ): Response<WeeklyReportViewDto> =
        synchronized(lock) {
            seedOnce()
            reads[body.mutationId]?.let { return Response.success(it) }
            val current = reports[weekStart] ?: return notFound()
            val updated =
                if (current.readAt != null) {
                    current
                } else {
                    current.copy(readAt = body.readAt, revision = current.revision + 1, updatedAt = clock.now())
                }
            // 읽음 변경은 변경 순서 맨 뒤로 보낸다.
            reports.remove(weekStart)
            reports[weekStart] = updated
            reads[body.mutationId] = updated
            Response.success(updated)
        }

    private fun sample(
        scenario: FakeWeeklyReportScenario,
        week: LocalDate,
    ): WeeklyReportViewDto {
        val best = WeeklyPickDto("BEST", BEST_RUN, week.plusDays(5), "CHALLENGE", 4_100.0, "PASSED")
        val worst = WeeklyPickDto("WORST", WORST_RUN, week.plusDays(2), "MAINTENANCE", 4_200.0, "FAILED")
        val picks =
            when (scenario) {
                FakeWeeklyReportScenario.ONE_PICK -> listOf(best.copy(role = "ONLY"))
                FakeWeeklyReportScenario.NO_PICKS -> emptyList()
                else -> listOf(best, worst)
            }
        val noComparison = scenario == FakeWeeklyReportScenario.NO_COMPARISON || scenario == FakeWeeklyReportScenario.NO_PICKS
        val summary =
            WeeklySummaryDto(
                runCount = 3,
                distanceMeters = 12_400.0,
                movingMs = 4_680_000,
                goal =
                    if (scenario == FakeWeeklyReportScenario.NO_PICKS) {
                        WeeklyGoalDto("NOT_APPLICABLE", null, null)
                    } else {
                        WeeklyGoalDto("ACHIEVED", 3, 3)
                    },
                previous = if (noComparison) null else WeeklyPreviousDto(2, 8_000.0, 3_000_000),
            )
        val generated = scenario != FakeWeeklyReportScenario.AI_HIDDEN
        val aggregatedAt =
            week
                .plusWeeks(1)
                .atTime(3, 5)
                .atZone(SEOUL)
                .toInstant()
        return WeeklyReportViewDto(
            weekStart = week,
            summary = summary,
            picks = picks,
            aiStatus = if (generated) "GENERATED" else "REJECTED",
            aiSections =
                if (generated) {
                    WeeklyAiSectionsDto(
                        summary =
                            listOfNotNull(
                                "지난주 3회 12.4km를 1시간 18분 동안 달렸어요.",
                                "지지난주보다 1회 더 달렸어요.".takeUnless { noComparison },
                            ),
                        picks =
                            when (picks.size) {
                                0 -> null
                                1 -> WeeklyAiPicksDto(listOf("목표 범위 안에서 끝까지 달린 러닝이었어요."))
                                else -> WeeklyAiPicksDto(listOf("목표 범위 안에서 가장 오래 달린 러닝이었어요."), listOf("후반에 발걸음이 조금 느려졌어요."))
                            },
                        trends = listOf("페이스가 대체로 고르게 유지됐어요.", "무릎이 아프다고 한 번 답했어요. 아프면 가볍게 가요."),
                        plan = listOf("이번 주도 기록 유지 러닝으로 가볍게 시작해요.", "세 번째 러닝에서 기록 도전을 해 봐요."),
                    )
                } else {
                    null
                },
            aggregatedAt = aggregatedAt,
            hasLaterRuns = false,
            readAt = null,
            revision = 1,
            updatedAt = aggregatedAt,
        )
    }

    private fun <T> notFound(): Response<T> {
        val code = WeeklyReportApi.NOT_FOUND
        val dto = ErrorDto(ErrorBodyDto(code, code.lowercase().replace('_', ' '), "fake-${UUID.randomUUID()}"))
        val raw =
            okhttp3.Response
                .Builder()
                .code(404)
                .message(code)
                .protocol(Protocol.HTTP_1_1)
                .request(Request.Builder().url("http://fake.learnrun/api/v1/").build())
                .build()
        return Response.error(NetworkJson.json.encodeToString(ErrorDto.serializer(), dto).toResponseBody(JSON), raw)
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
        val BEST_RUN: UUID = UUID.fromString("00000000-0000-4000-8000-0000000018b1")
        val WORST_RUN: UUID = UUID.fromString("00000000-0000-4000-8000-0000000018b2")
    }
}
