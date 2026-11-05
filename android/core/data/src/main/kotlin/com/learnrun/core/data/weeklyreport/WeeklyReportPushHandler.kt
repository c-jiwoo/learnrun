package com.learnrun.core.data.weeklyreport

import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.port.AuthRepository
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.core.domain.port.ProfileRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.time.DayOfWeek
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 018 `WEEKLY_REPORT_READY` 처리(T074, contracts/android-interfaces.md "푸시"). 네트워크 호출 없이 형식 → 계정 → 로컬 토글 → 알림 권한
 * 순서로 확인하고 통과하면 [WeeklyReportNotificationPublisher]로 띄운다. 계정이 맞으면 표시 여부와 상관없이 `syncChanges` 작업을 걸어
 * 목록의 "새 리포트" 표시가 알림 없이도 붙게 한다.
 */
@Singleton
class WeeklyReportPushHandler
    @Inject
    constructor(
        private val auth: AuthRepository,
        private val profiles: ProfileRepository,
        private val permissions: PermissionStateProvider,
        private val publisher: WeeklyReportNotificationPublisher,
        private val refresh: WeeklyReportRefreshScheduler,
    ) {
        enum class Outcome {
            SHOWN,
            DROPPED_FORMAT,
            DROPPED_ACCOUNT,
            DROPPED_RECEIVE_OFF,
            DROPPED_PERMISSION,
        }

        suspend fun handle(data: Map<String, String>): Outcome {
            if (data["schema"] != SCHEMA || data["type"] != TYPE || data["phraseKey"] != PHRASE_KEY) return Outcome.DROPPED_FORMAT
            val weekStart =
                data["weekStart"]
                    ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                    ?.takeIf { it.dayOfWeek == DayOfWeek.MONDAY }
                    ?: return Outcome.DROPPED_FORMAT
            val accountHint = data["accountHint"] ?: return Outcome.DROPPED_FORMAT
            val session = auth.observeSession().first()
            if (session?.accountHint == null || session.accountHint != accountHint) return Outcome.DROPPED_ACCOUNT
            refresh.enqueue()
            // 다른 기기에서 막 껐으면 서버보다 먼저 이 기기 값을 따른다.
            if (!receiveEnabled()) return Outcome.DROPPED_RECEIVE_OFF
            val permission = permissions.refresh()
            val granted = !permission.notificationApplicable || permission.notification == GrantState.GRANTED
            if (!granted || !publisher.enabled) return Outcome.DROPPED_PERMISSION
            publisher.show(weekStart)
            return Outcome.SHOWN
        }

        // 계정 DB가 아직 안 열렸으면(앱이 꺼진 상태에서 받음) 서버가 이미 거른 값을 믿는다.
        private suspend fun receiveEnabled(): Boolean =
            withTimeoutOrNull(PROFILE_TIMEOUT_MS) { profiles.observe().first().weeklyReportNotificationReceive } ?: true

        companion object {
            const val SCHEMA = "1"
            const val TYPE = "WEEKLY_REPORT_READY"
            const val PHRASE_KEY = "weekly_report.ready"
            private const val PROFILE_TIMEOUT_MS = 2_000L
        }
    }
