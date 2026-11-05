package com.learnrun.core.data.weeklyreport

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant
import java.time.LocalDate

/** 서버 `WeeklyAiStatus`(018 openapi). 앱은 [GENERATED]일 때만 AI 글을 보이고 나머지는 모두 숨긴다. */
enum class WeeklyAiStatusCode {
    PENDING,
    REQUESTING,
    GENERATED,
    FAILED,
    TIMED_OUT,
    REJECTED,
    NO_CONSENT,
    PAUSED,
    HIDDEN,
}

/**
 * 018 주간 리포트(data-model 7절). 서버 `GET /me/weekly-reports` 증분 조회·단건 조회로 받은 값을 둔다. 계정별 DB라 탈퇴·기록 초기화 때 함께
 * 지워진다. 수치 요약·카드·AI 글은 서버 JSON을 그대로 TEXT로 두고 저장소가 도메인 모델로 옮긴다.
 *
 * @property weekStart 소속 주 월요일
 * @property summary 서버 `WeeklySummary` JSON
 * @property picks 짚어보기 카드 JSON 배열(0~2개)
 * @property aiSections AI 글 JSON. [aiStatus]가 GENERATED일 때만 있다
 * @property hasLaterRuns 집계 뒤 들어온 대상 run이 있는지. 서버가 조회 때 계산한다
 * @property readAt 처음 연 시각. 로컬에서 먼저 채우고 outbox로 보낸다. 한 번 들어가면 바꾸지 않는다
 * @property revision 뒤집힌 응답을 막는 서버 revision
 */
@Entity(tableName = "weekly_reports")
data class WeeklyReportEntity(
    @PrimaryKey @ColumnInfo(name = "week_start") val weekStart: LocalDate,
    val summary: String,
    val picks: String,
    @ColumnInfo(name = "ai_status") val aiStatus: WeeklyAiStatusCode,
    @ColumnInfo(name = "ai_sections") val aiSections: String?,
    @ColumnInfo(name = "aggregated_at") val aggregatedAt: Instant,
    @ColumnInfo(name = "has_later_runs") val hasLaterRuns: Boolean,
    @ColumnInfo(name = "read_at") val readAt: Instant?,
    val revision: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant,
)
