package com.learnrun.core.domain.engagement

import com.learnrun.core.domain.stage.RunKindOfDay
import java.time.LocalDate

/**
 * 설정 화면 "이렇게 와요" 미리보기(FR-021, research R18). 다음 예정일에 실제로 보낼 제목·본문을 같은 규칙으로 만든다.
 * 예정이 없거나 꺼짐·권한 없음처럼 막혀 있으면 그리지 않는다. 이번 주 목표를 채운 경우는 다음 주 예정일로 보인다.
 */
object ReminderPreviewBuilder {
    fun build(
        plan: ReminderPlan,
        kindOn: (LocalDate) -> RunKindOfDay?,
        lookbackOn: (LocalDate) -> LookbackItem?,
    ): ReminderPreview? {
        val fireAt = plan.fireAt ?: return null
        if (plan.blockedReason != null && plan.blockedReason != ReminderBlockedReason.WEEK_DONE) return null
        val date = fireAt.toLocalDate()
        // 그 주 004 안내가 아직 없으면(이번 주 목표를 채워 다음 주로 넘어간 경우 등) 종류를 모른다.
        // 알람이 울릴 때(ReminderAlarmHandler)와 같이 기록 유지로 보인다(S15P31E104-425).
        val kind = kindOn(date) ?: RunKindOfDay.MAINTENANCE
        return ReminderPreview(date, fireAt.toLocalTime(), ReminderPhrases.title(kind), lookbackOn(date)?.text)
    }
}
