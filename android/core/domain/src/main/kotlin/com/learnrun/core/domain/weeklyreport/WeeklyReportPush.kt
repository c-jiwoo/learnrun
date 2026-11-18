package com.learnrun.core.domain.weeklyreport

/**
 * 018 주간 리포트 푸시 `WEEKLY_REPORT_READY` data 값. 건강 정보·숫자는 없고 문구는 앱이 [PHRASE_KEY]로 고른다(FR-031).
 */
object WeeklyReportPush {
    const val SCHEMA = "1"
    const val TYPE = "WEEKLY_REPORT_READY"
    const val PHRASE_KEY = "weekly_report.ready"
}
