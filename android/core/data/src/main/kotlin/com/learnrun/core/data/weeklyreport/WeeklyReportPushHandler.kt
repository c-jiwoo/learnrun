package com.learnrun.core.data.weeklyreport

import com.learnrun.core.data.auth.StoredAccountOpener
import com.learnrun.core.data.engagement.reminder.openWithinReceiverLimit
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.port.AuthRepository
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.core.domain.port.ProfileRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Optional
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 018 `WEEKLY_REPORT_READY` 처리(T074, contracts/android-interfaces.md "푸시"). 네트워크 호출 없이 형식 → 계정 → 로컬 토글 → 알림 권한
 * 순서로 확인하고 통과하면 [WeeklyReportNotificationPublisher]로 띄운다. 계정이 맞으면 표시 여부와 상관없이 `syncChanges` 작업을 걸어
 * 목록의 "새 리포트" 표시가 알림 없이도 붙게 한다.
 *
 * 로컬 토글은 오프라인에서 끈 값이 서버에 아직 없을 수 있어 꼭 읽는다(FR-030). 앱이 꺼진 상태에서 받으면 계정 DB가 닫혀 있으므로
 * [StoredAccountOpener]로 열고 읽으며, 열지 못하거나 제한 시간 안에 읽지 못하면 띄우지 않는다. 리포트는 011 목록에서 볼 수 있다.
 */
@Singleton
class WeeklyReportPushHandler
    @Inject
    constructor(
        private val auth: AuthRepository,
        private val accounts: Optional<StoredAccountOpener>,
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
            DROPPED_PROFILE_UNAVAILABLE,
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
            // 다른 기기에서 막 껐거나 오프라인에서 끈 값이 서버에 아직 없으면 이 기기 값을 따른다.
            when (receiveEnabled()) {
                null -> return Outcome.DROPPED_PROFILE_UNAVAILABLE
                false -> return Outcome.DROPPED_RECEIVE_OFF
                true -> Unit
            }
            val permission = permissions.refresh()
            val granted = !permission.notificationApplicable || permission.notification == GrantState.GRANTED
            if (!granted || !publisher.enabled) return Outcome.DROPPED_PERMISSION
            publisher.show(weekStart)
            return Outcome.SHOWN
        }

        // 계정 DB를 열지 못했거나 제한 시간 안에 프로필을 읽지 못하면 null이다.
        private suspend fun receiveEnabled(): Boolean? {
            if (!accounts.openWithinReceiverLimit()) return null
            return withTimeoutOrNull(PROFILE_TIMEOUT_MS) { profiles.observe().first().weeklyReportNotificationReceive }
        }

        companion object {
            const val SCHEMA = "1"
            const val TYPE = "WEEKLY_REPORT_READY"
            const val PHRASE_KEY = "weekly_report.ready"
            private const val PROFILE_TIMEOUT_MS = 2_000L
        }
    }
