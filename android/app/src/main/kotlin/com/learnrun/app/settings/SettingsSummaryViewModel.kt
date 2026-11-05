package com.learnrun.app.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.data.auth.AuthRepositoryImpl
import com.learnrun.core.domain.engagement.NotificationSettingsRepository
import com.learnrun.core.domain.engagement.NotificationSettingsView
import com.learnrun.core.domain.engagement.XpRepository
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.PermissionState
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.domain.watch.WatchStatusProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import java.time.DayOfWeek
import javax.inject.Inject

/**
 * 설정 메인의 계정 카드와 행 값(FR-027). 계정 DB·스테이지·XP·프로필·알림 설정에서 읽는다.
 * 워치는 005와 같은 현재 연결 상태를 읽는다. 마지막 측정일·Health Connect·권한·배터리·동의 수는 아직 null이다.
 * 018 주간 리포트 알림은 프로필 값과 알림 권한을 읽는다. 저장은 설정 화면이 프로필 patch로 한다(014 FriendSettingsViewModel과 같음).
 */
@HiltViewModel
class SettingsSummaryViewModel
    @Inject
    constructor(
        auth: AuthRepositoryImpl,
        todayPlan: TodayRunPlanReader,
        xp: XpRepository,
        profiles: ProfileRepository,
        notifications: NotificationSettingsRepository,
        watch: WatchStatusProvider,
        permissions: PermissionStateProvider,
    ) : ViewModel() {
        val summary: StateFlow<SettingsSummary> =
            combine(
                auth.observeCurrentUser().map { it?.nickname }.orNullOnStart(),
                todayPlan.observe().map { it.currentStageNumber }.orNullOnStart(),
                xp.observeTotal().map<Int, Int?> { it }.orNullOnStart(),
                profiles.observe().map<UserProfile, UserProfile?> { it }.orNullOnStart(),
                notifications.observe().map<NotificationSettingsView, NotificationSettingsView?> { it }.orNullOnStart(),
            ) { nickname, stage, totalXp, profile, reminder ->
                SettingsSummary(
                    nickname = nickname,
                    stage = stage,
                    totalXp = totalXp,
                    goalAxis = profile?.axis,
                    goalMinutes = profile?.goal?.durationMs?.let { (it / MS_PER_MINUTE).toInt() },
                    goalDistanceMeters = profile?.let(::goalDistanceMeters),
                    weightLoss = profile?.axis == Axis.WEIGHT,
                    targetWeightKg = profile?.goal?.targetWeightKg?.takeIf { profile.axis == Axis.WEIGHT },
                    weeklyFrequency = profile?.weeklyFrequency,
                    reminder = reminder?.let { RunReminderSettings(it.enabled, it.time, it.days.map(DayOfWeek::of).toSet()) },
                )
            }.withWatchConnection(watch)
                .withWeeklyReport(profiles.observe(), permissions.observe())
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SettingsSummary())

        private companion object {
            const val MS_PER_MINUTE = 60_000L
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }

// 거리 목표는 목표 거리, 기록 줄이기는 사다리 기준인 목표 거리다.
private fun goalDistanceMeters(profile: UserProfile): Double? =
    when (profile.axis) {
        Axis.DISTANCE -> profile.goal?.distanceMeters
        Axis.RECORD -> profile.targetDistanceMeters ?: profile.goal?.distanceMeters
        else -> null
    }

// 하나를 아직 못 읽거나 읽다 실패해도 나머지 값은 먼저 보이게 null로 시작한다.
private fun <T> Flow<T?>.orNullOnStart(): Flow<T?> = onStart { emit(null) }.catch { emit(null) }

internal fun Flow<SettingsSummary>.withWatchConnection(watch: WatchStatusProvider): Flow<SettingsSummary> =
    combine(this, watch.observe().map<WatchStatus, WatchStatus?> { it }.orNullOnStart()) { summary, status ->
        summary.copy(watchConnected = status?.let { it == WatchStatus.CONNECTED })
    }

/** 018 주간 리포트 알림 켜짐과, 알림 권한이 없어 받을 수 없는지(FR-030). 하나를 아직 못 읽으면 그 값만 null이다. */
internal fun Flow<SettingsSummary>.withWeeklyReport(
    profile: Flow<UserProfile>,
    permission: Flow<PermissionState>,
): Flow<SettingsSummary> =
    combine(
        this,
        profile.map<UserProfile, UserProfile?> { it }.orNullOnStart(),
        permission.map<PermissionState, PermissionState?> { it }.orNullOnStart(),
    ) { summary, current, state ->
        summary.copy(
            weeklyReportOn = current?.weeklyReportNotificationReceive,
            weeklyReportBlocked = state?.let { it.notificationApplicable && it.notification != GrantState.GRANTED },
        )
    }
