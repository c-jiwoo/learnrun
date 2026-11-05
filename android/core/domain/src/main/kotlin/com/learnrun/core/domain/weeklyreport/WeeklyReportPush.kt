package com.learnrun.core.domain.weeklyreport

/**
 * 018 주간 리포트 도메인(specs/018-ai-report contracts/android-interfaces.md). 저장소·모델은 US2에서 이 패키지에 더한다.
 *
 * 푸시 `WEEKLY_REPORT_READY` data 값. 건강 정보·숫자는 없고 문구는 앱이 [PHRASE_KEY]로 고른다(FR-031).
 */
object WeeklyReportPush {
    const val SCHEMA = "1"
    const val TYPE = "WEEKLY_REPORT_READY"
    const val PHRASE_KEY = "weekly_report.ready"
}
