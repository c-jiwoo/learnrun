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
import java.time.LocalDate
import java.util.UUID

/**
 * 서버 없이 018 `/me/weekly-reports` 계약대로 답하는 fake(fake flavor 전용). 넣어 둔 리포트를 변경 순서대로 내려 주고, 읽음은 처음 값만
 * 유지한다. 없는 주는 404 WEEKLY_REPORT_NOT_FOUND다.
 */
class FakeWeeklyReportApi(
    private val clock: Clock = SystemClock,
) : WeeklyReportApi {
    private val lock = Any()
    private val reports = linkedMapOf<LocalDate, WeeklyReportViewDto>()
    private val reads = mutableMapOf<UUID, WeeklyReportViewDto>()

    /** 리포트를 넣거나 바꾼다. 같은 주면 revision을 하나 올린다. */
    fun put(report: WeeklyReportViewDto) =
        synchronized(lock) {
            val previous = reports.remove(report.weekStart)
            reports[report.weekStart] = report.copy(revision = maxOf(report.revision, (previous?.revision ?: -1) + 1))
        }

    fun clear() = synchronized(lock) { reports.clear() }

    override suspend fun listWeeklyReportChanges(
        cursor: String?,
        limit: Int,
    ): Response<WeeklyReportPageDto> =
        synchronized(lock) {
            val after = cursor?.toIntOrNull() ?: 0
            val items = reports.values.toList()
            val page = items.drop(after).take(limit)
            Response.success(WeeklyReportPageDto(page, (after + page.size).toString(), after + page.size < items.size))
        }

    override suspend fun getWeeklyReport(weekStart: LocalDate): Response<WeeklyReportViewDto> =
        synchronized(lock) {
            reports[weekStart]?.let { Response.success(it) } ?: notFound()
        }

    override suspend fun putWeeklyReportRead(
        weekStart: LocalDate,
        body: WeeklyReportReadPutDto,
    ): Response<WeeklyReportViewDto> =
        synchronized(lock) {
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
    }
}
