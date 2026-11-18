package com.learnrun.app.debug

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.learnrun.app.R
import com.learnrun.app.navigation.TopLevelDestination
import com.learnrun.app.settings.SettingsDemo
import com.learnrun.app.settings.SettingsScreen
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.PermissionState
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentStatus
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.onboarding.GoalJourneyBasis
import com.learnrun.core.domain.onboarding.GoalReachability
import com.learnrun.core.domain.onboarding.GoalSettingsSnapshot
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.port.AuthRepository
import com.learnrun.core.domain.port.DeletionChallenge
import com.learnrun.core.domain.port.DeletionReceipt
import com.learnrun.core.domain.port.GoogleCredential
import com.learnrun.core.domain.port.Session
import com.learnrun.core.domain.port.SignupInput
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import com.learnrun.core.domain.port.UnsyncedPolicy
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.onboarding.OnboardingFixtures
import com.learnrun.feature.foundation.account.AccountDemo
import com.learnrun.feature.foundation.account.AccountViewModel
import com.learnrun.feature.foundation.account.ProfileScreen
import com.learnrun.feature.foundation.account.ProfileSheet
import com.learnrun.feature.foundation.consent.ConsentItemUi
import com.learnrun.feature.foundation.consent.ConsentMessage
import com.learnrun.feature.foundation.consent.ConsentSettingsScreen
import com.learnrun.feature.foundation.consent.ConsentSettingsUiState
import com.learnrun.feature.foundation.consent.ConsentTestTags
import com.learnrun.feature.foundation.permission.PermissionSettingsScreen
import com.learnrun.feature.onboarding.goal.GoalUiState
import com.learnrun.feature.onboarding.settings.GoalPickActions
import com.learnrun.feature.onboarding.settings.GoalPickUiState
import com.learnrun.feature.onboarding.settings.GoalSettingsScreen
import com.learnrun.feature.onboarding.settings.GoalSettingsSection
import com.learnrun.feature.onboarding.settings.GoalSettingsUiState
import com.learnrun.feature.tracking.settings.VoiceGuidanceSettings
import com.learnrun.feature.tracking.settings.VoiceGuidanceSettingsRoute
import com.learnrun.prototype.PrototypeGroup
import com.learnrun.prototype.PrototypeScreen
import com.learnrun.prototype.PrototypeState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

// 설정 탭. 메인은 앱처럼 하단 메뉴 아일랜드에서 설정을 고른 채로 두고, 하위 화면은 디자인처럼 뒤로 키만 둔다(뒤로 키는 갤러리로 돌아간다).
// 상태 이름의 "(NNN:2)"는 같은 모습의 Figma 노드다. 그 상태의 값은 Figma 화면에 보이는 값 그대로다.

private val settingsTab = TopLevelDestination.SETTINGS
private val clock = FixedClock(OnboardingFixtures.STARTED_AT, ZoneId.of("Asia/Seoul"))

// Figma 화면의 오늘. 다음 주 월요일이 10월 26일이다.
private val figmaToday = LocalDate.of(2026, 10, 22)

/** [voiceGuidance]는 음성 안내 화면이 그대로 읽고 쓰는 기기 설정이다. 갤러리에서 바꾸면 실제 debug 앱 설정도 바뀐다. */
internal fun settingsGroup(voiceGuidance: VoiceGuidanceSettings) =
    PrototypeGroup(
        title = R.string.debug_screens_group_settings,
        screens =
            listOf(
                PrototypeScreen(
                    title = R.string.debug_screens_settings_main,
                    figmaNodes = listOf("176:2"),
                    states =
                        listOf(
                            screenState("기본 (176:2)", tab = settingsTab) { modifier ->
                                SettingsScreen(
                                    onItemClick = {},
                                    modifier = modifier,
                                    summary = SettingsDemo.summary,
                                    appVersion = SettingsDemo.APP_VERSION,
                                )
                            },
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_profile,
                    figmaNodes = listOf("177:2", "178:2", "179:2", "180:2"),
                    states =
                        listOf(
                            account("프로필 (177:2)"),
                            account("닉네임 시트", setup = { openProfileSheet(ProfileSheet.NICKNAME) }),
                            account(
                                "닉네임 길이 오류",
                                nickname = "곰",
                                setup = {
                                    openProfileSheet(ProfileSheet.NICKNAME)
                                    saveNickname()
                                },
                            ),
                            account("성별 시트", setup = { openProfileSheet(ProfileSheet.SEX) }),
                            account("로그아웃 시트 (178:2)", setup = { requestLogout() }),
                            account("미반영 기록 시트", pendingCount = 2, setup = { requestLogout() }),
                            account("계정 삭제 1/2 (179:2)", setup = { startDeletion() }),
                            account("기록 초기화 1/2", pendingCount = 2, setup = { startDataReset() }),
                            account("기록 초기화 2/2", setup = { confirmDataResetFirst() }),
                            account(
                                "계정 삭제 2/2 (180:2)",
                                setup = {
                                    startDeletion()
                                    confirmDeletionFirst()
                                    acknowledgeDeletion(true)
                                },
                            ),
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_goal_settings,
                    figmaNodes = listOf("181:2"),
                    states =
                        listOf(
                            goalSettings("운동 목표 · 시간 40분 (181:2)", GoalSettingsSection.GOAL),
                            goalSettings("주간 빈도 · 주 3회 (181:2)", GoalSettingsSection.WEEKLY_FREQUENCY),
                            // 저장 전 확인 두 가지(T182). 측정 뒤 거리 고정 10km로 바꾸며 닿지 않는 기록을 넣은 모습이다.
                            goalSettings("닿지 않는 목표 고르기", GoalSettingsSection.GOAL, dialog = GoalSettingsDialog.PICK),
                            goalSettings("여정 종료 확인", GoalSettingsSection.GOAL, dialog = GoalSettingsDialog.JOURNEY_END),
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_run_reminder,
                    figmaNodes = listOf("182:2", "183:2", "184:2", "185:2"),
                    states = runReminderStates(),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_permission_settings,
                    figmaNodes = listOf("186:2"),
                    states =
                        listOf(
                            permissionSettings(
                                "알림만 꺼짐 (186:2)",
                                permission(LocationPermission.ALWAYS, GrantState.GRANTED, GrantState.DENIED, batteryGuideSeen = true),
                            ),
                            permissionSettings(
                                "모두 허용",
                                permission(LocationPermission.ALWAYS, GrantState.GRANTED, GrantState.GRANTED, batteryGuideSeen = true),
                            ),
                            permissionSettings(
                                "위치 없음",
                                permission(LocationPermission.NONE, GrantState.DENIED, GrantState.DENIED, batteryGuideSeen = false),
                            ),
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_watch,
                    figmaNodes = listOf("187:2"),
                    states = watchStates(),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_consent_settings,
                    figmaNodes = listOf("188:2"),
                    states =
                        listOf(
                            consent(
                                "AI 피드백만 동의 (188:2)",
                                consentState(ConsentStatus.GRANTED, ConsentStatus.NOT_GRANTED),
                            ),
                            consent(
                                "철회 확인 시트",
                                consentState(ConsentStatus.GRANTED, ConsentStatus.GRANTED),
                                openWithdrawSheet = true,
                            ),
                            consent(
                                "학습 활용 철회됨 · 문구 바뀜",
                                ConsentSettingsUiState(
                                    items =
                                        listOf(
                                            consentItem(ConsentKind.AI_FEEDBACK, ConsentStatus.RECONSENT_REQUIRED),
                                            consentItem(ConsentKind.TRAINING, ConsentStatus.WITHDRAWN, awaitingSync = true),
                                        ),
                                    message = ConsentMessage.VERSION_CHANGED,
                                ),
                            ),
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_voice_guidance,
                    figmaNodes = emptyList(),
                    states =
                        listOf(
                            subScreen("기기 설정") { modifier, onBack ->
                                VoiceGuidanceSettingsRoute(voiceGuidance, modifier, onBack = onBack)
                            },
                        ),
                ),
            ),
    )

/** 하단 메뉴 없이 뒤로 키가 있는 설정 하위 화면. 뒤로 키는 갤러리 목록으로 돌아간다. */
private fun subScreen(
    name: String,
    content: @Composable (Modifier, () -> Unit) -> Unit,
) = PrototypeState(name) { onExit -> AppFrame { modifier -> content(modifier, onExit) } }

/**
 * 프로필 화면은 상태 없는 composable이 없어 AccountViewModel을 가짜 저장소로 만들어 띄운다.
 * [setup]은 처음 그릴 때 한 번 불러 시트·오류 상태로 옮긴다. 화면 안 버튼도 가짜 저장소로 그대로 동작한다.
 */
private fun account(
    name: String,
    nickname: String = "지현",
    pendingCount: Int = 0,
    setup: AccountViewModel.() -> Unit = {},
) = PrototypeState(name) { onExit ->
    AppFrame { modifier ->
        val viewModel =
            rememberScreenViewModel {
                val profiles = InMemoryProfileRepository(OnboardingFixtures.USER_ID, clock, SeededIdGenerator(ACCOUNT_SEED))
                AccountViewModel(DebugAuth, profiles, DebugSync(pendingCount), flowOf(AccountDemo.account.copy(nickname = nickname)))
            }
        LaunchedEffect(viewModel) { viewModel.setup() }
        ProfileScreen(viewModel, onBack = onExit, modifier = modifier)
    }
}

private const val ACCOUNT_SEED = 42L

/** 로그아웃·삭제를 바로 성공으로 돌려주는 인증 저장소. 세션은 없다. */
private object DebugAuth : AuthRepository {
    override fun observeSession(): Flow<Session?> = flowOf(null)

    override suspend fun signIn(
        credential: GoogleCredential,
        signup: SignupInput?,
    ): DomainResult<Session> = DomainResult.Success(Session(OnboardingFixtures.USER_ID, accountHint = null))

    override suspend fun logout(policy: UnsyncedPolicy): DomainResult<Unit> = DomainResult.Success(Unit)

    override suspend fun requestDeletion(): DomainResult<DeletionChallenge> =
        DomainResult.Success(DeletionChallenge("debug", clock.now().plus(Duration.ofMinutes(DELETION_TOKEN_MINUTES))))

    override suspend fun confirmDeletion(token: String): DomainResult<DeletionReceipt> =
        DomainResult.Success(DeletionReceipt(clock.now(), clock.now().plus(Duration.ofDays(PURGE_DAYS))))

    override suspend fun requestDataReset(): DomainResult<DeletionChallenge> =
        DomainResult.Success(DeletionChallenge("debug", clock.now().plus(Duration.ofMinutes(DELETION_TOKEN_MINUTES))))
}

private const val DELETION_TOKEN_MINUTES = 10L
private const val PURGE_DAYS = 30L

private class DebugSync(
    private val pendingCount: Int,
) : SyncCoordinator {
    override fun requestSync(reason: SyncReason) = Unit

    override fun observeStatus(): Flow<SyncStatus> =
        flowOf(
            SyncStatus(
                phase = if (pendingCount > 0) SyncPhase.WAITING else SyncPhase.IDLE,
                pendingCount = pendingCount,
                lastSucceededAt = null,
                lastError = null,
            ),
        )
}

private fun consentState(
    ai: ConsentStatus,
    training: ConsentStatus,
) = ConsentSettingsUiState(items = listOf(consentItem(ConsentKind.AI_FEEDBACK, ai), consentItem(ConsentKind.TRAINING, training)))

private fun consentItem(
    kind: ConsentKind,
    status: ConsentStatus,
    awaitingSync: Boolean = false,
) = ConsentItemUi(
    kind = kind,
    status = status,
    consentId =
        if (status == ConsentStatus.WITHDRAWN ||
            status == ConsentStatus.NOT_GRANTED
        ) {
            null
        } else {
            Id(UUID.nameUUIDFromBytes(kind.name.toByteArray()))
        },
    awaitingSync = awaitingSync,
    document = signupDocuments.first { it.kind == kind },
    agreedOn = AccountDemo.consentAgreedOn.takeIf { status == ConsentStatus.GRANTED },
)

/** 동의 관리. 철회·동의는 화면 안 상태로만 바뀐다. [openWithdrawSheet]면 AI 피드백 스위치를 대신 눌러 철회 확인 시트를 연다. */
private fun consent(
    name: String,
    initial: ConsentSettingsUiState,
    openWithdrawSheet: Boolean = false,
) = subScreen(name) { modifier, onBack ->
    var state by remember { mutableStateOf(initial) }

    fun set(
        kind: ConsentKind,
        status: ConsentStatus,
    ) {
        state = state.copy(items = state.items.map { if (it.kind == kind) consentItem(kind, status) else it })
    }
    ConsentSettingsScreen(
        state = state,
        onWithdraw = { set(it, ConsentStatus.WITHDRAWN) },
        onAgree = { set(it, ConsentStatus.GRANTED) },
        onDismissMessage = { state = state.copy(message = null) },
        modifier = modifier,
        onBack = onBack,
        onOpenHistory = {},
    )
    if (openWithdrawSheet) ClickOnceByTag(ConsentTestTags.withdraw(ConsentKind.AI_FEEDBACK))
}

private fun permission(
    location: LocationPermission,
    activity: GrantState,
    notification: GrantState,
    batteryGuideSeen: Boolean,
): PermissionState =
    FakePermissionStateProvider.deniedState(clock).copy(
        location = location,
        activity = activity,
        notification = notification,
        batteryGuideSeen = batteryGuideSeen,
        activityApplicable = true,
    )

/** 권한·기록 안정성. Route는 ViewModel을 받아서 상태 없는 화면을 바로 띄운다. */
private fun permissionSettings(
    name: String,
    permission: PermissionState,
) = subScreen(name) { modifier, onBack ->
    PermissionSettingsScreen(permission = permission, onBack = onBack, onOpenSettings = {}, onOpenBatteryGuide = {}, modifier = modifier)
}

private const val FIGMA_GOAL_MINUTES = 40
private const val FIGMA_WEEKLY_FREQUENCY = 3
private const val FIGMA_STAGE = 5
private const val MS_PER_MINUTE = 60_000L
private const val FIGMA_PACE_FAST = 405.0
private const val FIGMA_PACE_SLOW = 435.0

/** 설정 목표 저장 전 대화상자. */
private enum class GoalSettingsDialog {
    PICK,
    JOURNEY_END,
}

/**
 * 운동 목표·주간 빈도. 스테이지를 시작한 상태라 주간 빈도는 바꾸면 다음 주 월요일부터 적용된다.
 * [dialog]를 주면 목표 칸을 거리 고정 10km로 바꾼 채 그 대화상자를 띄운다. 닿는 목표 고르기는 실제 [GoalReachability]로 푼 값이다.
 */
private fun goalSettings(
    name: String,
    section: GoalSettingsSection,
    dialog: GoalSettingsDialog? = null,
) = subScreen(name) { modifier, onBack ->
    val profile =
        OnboardingFixtures
            .interruptedAt(OnboardingStep.COMPLETED)
            .profile
            .copy(
                axis = Axis.DURATION,
                goal = Goal(Axis.DURATION, durationMs = FIGMA_GOAL_MINUTES * MS_PER_MINUTE),
                weeklyFrequency = FIGMA_WEEKLY_FREQUENCY,
            )
    var state by remember {
        mutableStateOf(
            GoalSettingsUiState(
                snapshot = GoalSettingsSnapshot(profile, stage = figmaStage(), pending = emptyList(), lastValidMeasurement = null),
                goal = GoalUiState(loaded = true, axis = Axis.DURATION, durationMinutes = "$FIGMA_GOAL_MINUTES", distanceKm = "5"),
                weeklyFrequency = FIGMA_WEEKLY_FREQUENCY,
            ).withDialog(dialog),
        )
    }
    GoalSettingsScreen(
        state = state,
        goalActions = goalActions(state.goal) { state = state.copy(goal = it) },
        onUseSuggestion = {},
        onDecrease = { state = state.copy(weeklyFrequency = state.weeklyFrequency - 1) },
        onIncrease = { state = state.copy(weeklyFrequency = state.weeklyFrequency + 1) },
        onCancel = {},
        modifier = modifier,
        onBack = onBack,
        today = figmaToday,
        section = section,
        pickActions = goalPickActions(state) { state = it },
        onConfirmJourneyEnd = { state = state.copy(confirmJourneyEnd = false) },
        onDismissJourneyEnd = { state = state.copy(confirmJourneyEnd = false) },
    )
}

private val reachability = GoalReachability(debugJourneyRules)

/** 대화상자를 연 상태. 목표 칸은 거리 고정 10km이고, 닿는 목표 고르기는 넣은 기록이 닿는 값보다 5분 빠르다. */
private fun GoalSettingsUiState.withDialog(dialog: GoalSettingsDialog?): GoalSettingsUiState {
    if (dialog == null) return this
    val pick = goalPickPreview()
    val recordMinutes = (pick?.finalTarget?.targetTimeMs ?: DEFAULT_RECORD_MS) / MS_PER_MINUTE
    val edited = goal.copy(axis = Axis.DISTANCE, distanceKm = "10", recordMinutes = "$recordMinutes", recordSeconds = "")
    return when (dialog) {
        GoalSettingsDialog.PICK -> copy(goal = edited, goalPick = pick?.let { GoalPickUiState(it) })
        GoalSettingsDialog.JOURNEY_END -> copy(goal = edited, confirmJourneyEnd = true)
    }
}

/** 3-2 줄이기 측정(4km 26분)을 근거로 거리 고정 10km 여정을 푼다. 기록 없이 한 번, 닿지 않는 기록으로 한 번 푼다. */
private fun goalPickPreview(): JourneyPreview? {
    val basis =
        GoalJourneyBasis(
            userId = OnboardingFixtures.USER_ID,
            runs = emptyList(),
            measurement = journeyMeasurement(AssessmentFixtures.JOURNEY_REDUCE_10KM),
            evaluatedAt = clock.now(),
        )
    val fixed = Goal(Axis.DISTANCE, distanceMeters = PICK_DISTANCE_METERS)
    val empty = reachability.preview(basis, ProfileStageTarget(Axis.DISTANCE, fixed, null)) ?: return null
    val final = finalGoalFor(empty, FinalGoalCase.UNREACHABLE) ?: return null
    return reachability.preview(basis, ProfileStageTarget(Axis.DISTANCE, final, null))
}

/** GoalSettingsViewModel의 닿는 목표 고르기를 화면 안 상태로 흉내 낸다. 확인하면 고른 값을 다시 검사하고 대화상자를 닫는다. */
private fun goalPickActions(
    state: GoalSettingsUiState,
    update: (GoalSettingsUiState) -> Unit,
): GoalPickActions {
    val pick = state.goalPick ?: return GoalPickActions()
    return GoalPickActions(
        select = { index -> update(state.copy(goalPick = pick.withOption(index))) },
        changeInput = { text -> update(state.copy(goalPick = pick.withDirectText(text, reachability))) },
        step = { goal -> update(state.copy(goalPick = pick.withStep(goal))) },
        confirm = {
            if (pick.chosenGoal(reachability) == null) {
                update(state.copy(goalPick = pick.withDirectText(pick.directText, reachability)))
            } else {
                update(state.copy(goalPick = null))
            }
        },
        dismiss = { update(state.copy(goalPick = null)) },
    )
}

private const val PICK_DISTANCE_METERS = 10_000.0
private const val DEFAULT_RECORD_MS = 50 * 60_000L

/** 5단계 시간 목표 스테이지. 설정 화면은 스테이지가 있는지만 본다. */
private fun figmaStage(): StageState {
    val goal = Goal(Axis.DURATION, durationMs = FIGMA_GOAL_MINUTES * MS_PER_MINUTE)
    val id = Id(UUID.nameUUIDFromBytes("figma-stage".toByteArray()))
    return StageState(
        userId = OnboardingFixtures.USER_ID,
        currentStageNumber = FIGMA_STAGE,
        reachedAt = clock.now(),
        axis = Axis.DURATION,
        maintenanceGoal = goal,
        challengeGoal = goal,
        targetPace = PaceRange(FIGMA_PACE_FAST, FIGMA_PACE_SLOW),
        ladderId = id,
        firstStageNumber = 1,
        firstStageGoal = goal,
        assessmentId = id,
        weeklyCompletedRuns = 0,
        belongingWeek = figmaToday,
    )
}
