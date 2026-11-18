package com.learnrun.app.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.data.auth.AuthRepositoryImpl
import com.learnrun.core.domain.engagement.NotificationSettingsRepository
import com.learnrun.core.domain.engagement.NotificationSettingsView
import com.learnrun.core.domain.engagement.XpRepository
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.PermissionState
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentState
import com.learnrun.core.domain.onboarding.OnboardingRules
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.core.domain.port.ProfileAvatarRepository
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.domain.watch.WatchStatusProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import java.time.DayOfWeek
import javax.inject.Inject

/**
 * 설정 메인의 계정 카드와 행 값(FR-027). 계정 DB·스테이지·XP·프로필·알림 설정에서 읽는다.
 * 워치는 005와 같은 현재 연결 상태, 권한은 OS 권한 상태, 동의 수는 지금 효력이 있는 동의를 읽는다. 배터리 최적화는 화면이 OS에서 직접 읽는다.
 * 018 주간 리포트 알림은 프로필 값과 알림 권한을 읽는다. 저장은 설정 화면이 프로필 patch로 한다.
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
        avatars: ProfileAvatarRepository,
        consents: ConsentRepository,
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
                    goal = profile?.let(::goalSummary),
                    weeklyFrequency = profile?.weeklyFrequency,
                    reminder = reminder?.let { RunReminderSettings(it.enabled, it.time, it.days.map(DayOfWeek::of).toSet()) },
                )
            }.withWatchConnection(watch)
                .withWeeklyReport(profiles.observe(), permissions.observe())
                .withPermissionsAndConsents(permissions.observe(), consents.observeEffective())
                .withAvatar(auth.observeCurrentUser().map { it?.avatarUrl }, avatars)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SettingsSummary())

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }

/**
 * 프로필 목표를 설정 행에 보일 두 종류로 맞춘다(002 FR-027·028·029). 고정값이 비면 기본값(30분·5km)을 쓴다.
 * 예전 기록 줄이기(RECORD)는 거리 고정 + 목표 기록, 예전 체중 줄이기(WEIGHT)는 시간 고정 30분이다.
 * 목표 종류가 아직 없으면 null이다.
 */
internal fun goalSummary(profile: UserProfile): GoalSummary? {
    val goal = profile.goal
    return when (profile.axis) {
        Axis.DURATION -> {
            GoalSummary.FixedDuration(
                fixedMinutes = ((goal?.durationMs ?: OnboardingRules.DEFAULT_FIXED_DURATION_MS) / MS_PER_MINUTE).toInt(),
                finalDistanceMeters = goal?.distanceMeters,
            )
        }

        Axis.WEIGHT -> {
            GoalSummary.FixedDuration(fixedMinutes = (OnboardingRules.DEFAULT_FIXED_DURATION_MS / MS_PER_MINUTE).toInt())
        }

        Axis.DISTANCE -> {
            GoalSummary.FixedDistance(goal?.distanceMeters ?: OnboardingRules.DEFAULT_FIXED_DISTANCE_METERS, goal?.targetTimeMs)
        }

        Axis.RECORD -> {
            GoalSummary.FixedDistance(
                profile.targetDistanceMeters ?: goal?.distanceMeters ?: OnboardingRules.DEFAULT_FIXED_DISTANCE_METERS,
                goal?.targetTimeMs,
            )
        }

        null -> {
            null
        }
    }
}

private const val MS_PER_MINUTE = 60_000L

// 하나를 아직 못 읽거나 읽다 실패해도 나머지 값은 먼저 보이게 null로 시작한다.
private fun <T> Flow<T?>.orNullOnStart(): Flow<T?> = onStart { emit(null) }.catch { emit(null) }

internal fun Flow<SettingsSummary>.withWatchConnection(watch: WatchStatusProvider): Flow<SettingsSummary> =
    combine(this, watch.observe().map<WatchStatus, WatchStatus?> { it }.orNullOnStart()) { summary, status ->
        summary.copy(watchStatus = status)
    }

/** 019 FR-019 본인 프로필 사진. 주소가 바뀔 때만 사진을 받고, 받기 전·실패하면 첫 글자 아바타를 그린다. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun Flow<SettingsSummary>.withAvatar(
    avatarUrl: Flow<String?>,
    avatars: ProfileAvatarRepository,
): Flow<SettingsSummary> {
    val avatar =
        avatarUrl
            .distinctUntilChanged()
            .mapLatest { url -> url?.let { avatars.image(it)?.let { bytes -> SettingsAvatar(url, bytes) } } }
            .orNullOnStart()
    return combine(this, avatar) { summary, image -> summary.copy(avatar = image) }
}

/**
 * "권한" 행(모두 허용·확인 필요)과 "동의 관리" 행(N개 동의) 값. 권한 화면과 같은 기준으로, 위치는 항상 허용이고
 * 동작(해당 OS만)·알림이 켜져 있어야 모두 허용이다. 동의는 지금 효력이 있는 것만 센다. 하나를 아직 못 읽으면 그 값만 null이다.
 */
internal fun Flow<SettingsSummary>.withPermissionsAndConsents(
    permission: Flow<PermissionState>,
    consents: Flow<ConsentState>,
): Flow<SettingsSummary> =
    combine(
        this,
        permission.map<PermissionState, PermissionState?> { it }.orNullOnStart(),
        consents.map<ConsentState, ConsentState?> { it }.orNullOnStart(),
    ) { summary, state, consent ->
        summary.copy(
            allPermissionsGranted =
                state?.let {
                    it.location == LocationPermission.ALWAYS && it.cadenceAvailable && it.notification == GrantState.GRANTED
                },
            grantedConsents = consent?.let { current -> ConsentKind.entries.count { current.isGranted(it) } },
        )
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
