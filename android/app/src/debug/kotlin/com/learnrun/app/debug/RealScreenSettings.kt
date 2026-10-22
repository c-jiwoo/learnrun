package com.learnrun.app.debug

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.learnrun.app.AppFeatureFlags
import com.learnrun.app.R
import com.learnrun.app.navigation.TopLevelDestination
import com.learnrun.app.settings.SettingsScreen
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.PermissionState
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentStatus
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
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.onboarding.OnboardingFixtures
import com.learnrun.feature.foundation.account.AccountDeletionScreen
import com.learnrun.feature.foundation.account.AccountViewModel
import com.learnrun.feature.foundation.account.LogoutScreen
import com.learnrun.feature.foundation.account.NicknameChangeScreen
import com.learnrun.feature.foundation.consent.ConsentItemUi
import com.learnrun.feature.foundation.consent.ConsentMessage
import com.learnrun.feature.foundation.consent.ConsentSettingsScreen
import com.learnrun.feature.foundation.consent.ConsentSettingsUiState
import com.learnrun.feature.foundation.consent.ConsentTestTags
import com.learnrun.feature.foundation.permission.PermissionSettingsSection
import com.learnrun.feature.onboarding.goal.GoalUiState
import com.learnrun.feature.onboarding.settings.GoalSettingsScreen
import com.learnrun.feature.onboarding.settings.GoalSettingsUiState
import com.learnrun.feature.tracking.settings.VoiceGuidanceSettings
import com.learnrun.feature.tracking.settings.VoiceGuidanceSettingsRoute
import com.learnrun.prototype.PrototypeGroup
import com.learnrun.prototype.PrototypeScreen
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.time.Duration
import java.time.ZoneId
import java.util.UUID
import com.learnrun.feature.foundation.R as FoundationR

// 설정 탭. 하위 화면도 앱처럼 하단 메뉴 아일랜드에서 설정을 고른 채로 둔다.

private val settingsTab = TopLevelDestination.SETTINGS
private val clock = FixedClock(OnboardingFixtures.STARTED_AT, ZoneId.of("Asia/Seoul"))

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
                            screenState("MVP1", tab = settingsTab) { modifier ->
                                SettingsScreen(featureFlags = AppFeatureFlags(), onItemClick = {}, modifier = modifier)
                            },
                            screenState("친구 켬(MVP2)", tab = settingsTab) { modifier ->
                                SettingsScreen(featureFlags = AppFeatureFlags(friendsEnabled = true), onItemClick = {}, modifier = modifier)
                            },
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_nickname_change,
                    figmaNodes = emptyList(),
                    states =
                        listOf(
                            account("지금 닉네임") { viewModel, modifier -> NicknameChangeScreen(viewModel, modifier) },
                            account(
                                "길이 오류",
                                setup = {
                                    onNicknameChange("곰")
                                    saveNickname()
                                },
                            ) { viewModel, modifier ->
                                NicknameChangeScreen(viewModel, modifier)
                            },
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_logout,
                    figmaNodes = listOf("178:2"),
                    states =
                        listOf(
                            account("확인 시트", setup = { requestLogout() }) { viewModel, modifier -> LogoutScreen(viewModel, modifier) },
                            account("미반영 기록 시트", pendingCount = 2, setup = { requestLogout() }) { viewModel, modifier ->
                                LogoutScreen(viewModel, modifier)
                            },
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_account_deletion,
                    figmaNodes = listOf("179:2", "180:2"),
                    states =
                        listOf(
                            account("1/2 확인 (179:2)", setup = { startDeletion() }) { viewModel, modifier ->
                                AccountDeletionScreen(viewModel, modifier)
                            },
                            account(
                                "2/2 확인 (180:2)",
                                setup = {
                                    startDeletion()
                                    confirmDeletionFirst()
                                },
                            ) { viewModel, modifier ->
                                AccountDeletionScreen(viewModel, modifier)
                            },
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_consent_settings,
                    figmaNodes = emptyList(),
                    states =
                        listOf(
                            consent("모두 동의", consentState()),
                            consent("철회 확인 시트", consentState(), openWithdrawSheet = true),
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
                    title = R.string.debug_screens_permission_settings,
                    figmaNodes = listOf("186:2"),
                    states =
                        listOf(
                            permissionSettings(
                                "모두 허용",
                                permission(LocationPermission.ALWAYS, GrantState.GRANTED, GrantState.GRANTED, batteryGuideSeen = true),
                            ),
                            permissionSettings(
                                "사용 중에만 · 알림 꺼짐",
                                permission(
                                    LocationPermission.WHILE_IN_USE,
                                    GrantState.GRANTED,
                                    GrantState.DENIED,
                                    batteryGuideSeen = false,
                                ),
                            ),
                            permissionSettings(
                                "위치 없음",
                                permission(LocationPermission.NONE, GrantState.DENIED, GrantState.DENIED, batteryGuideSeen = false),
                            ),
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_goal_settings,
                    figmaNodes = listOf("181:2"),
                    states =
                        listOf(
                            goalSettings("온보딩을 마친 프로필"),
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_voice_guidance,
                    figmaNodes = emptyList(),
                    states =
                        listOf(
                            screenState("기기 설정", tab = settingsTab) { modifier -> VoiceGuidanceSettingsRoute(voiceGuidance, modifier) },
                        ),
                ),
            ),
    )

/**
 * 계정 화면은 상태 없는 composable이 없어 AccountViewModel을 가짜 저장소로 만들어 띄운다.
 * [setup]은 처음 그릴 때 한 번 불러 시트·오류 상태로 옮긴다. 화면 안 버튼도 가짜 저장소로 그대로 동작한다.
 */
private fun account(
    name: String,
    pendingCount: Int = 0,
    setup: AccountViewModel.() -> Unit = {},
    content: @Composable (AccountViewModel, Modifier) -> Unit,
) = screenState(name, tab = settingsTab) { modifier ->
    val viewModel =
        rememberScreenViewModel {
            val profiles = InMemoryProfileRepository(OnboardingFixtures.USER_ID, clock, SeededIdGenerator(ACCOUNT_SEED))
            AccountViewModel(DebugAuth, profiles, DebugSync(pendingCount)).apply { onNicknameChange("달리는곰") }
        }
    LaunchedEffect(viewModel) { viewModel.setup() }
    content(viewModel, modifier)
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

private fun consentState() =
    ConsentSettingsUiState(
        items =
            listOf(
                consentItem(ConsentKind.AI_FEEDBACK, ConsentStatus.GRANTED),
                consentItem(ConsentKind.TRAINING, ConsentStatus.GRANTED),
            ),
    )

private fun consentItem(
    kind: ConsentKind,
    status: ConsentStatus,
    awaitingSync: Boolean = false,
) = ConsentItemUi(
    kind = kind,
    status = status,
    consentId = if (status == ConsentStatus.WITHDRAWN) null else Id(UUID.nameUUIDFromBytes(kind.name.toByteArray())),
    awaitingSync = awaitingSync,
    document = signupDocuments.first { it.kind == kind },
)

/** 동의 관리. 철회·동의는 화면 안 상태로만 바뀐다. [openWithdrawSheet]면 AI 피드백 스위치를 대신 눌러 철회 확인 시트를 연다. */
private fun consent(
    name: String,
    initial: ConsentSettingsUiState,
    openWithdrawSheet: Boolean = false,
) = screenState(name, tab = settingsTab) { modifier ->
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
    )

/** 권한 상태. PermissionSettingsRoute는 ViewModel을 받아서, 같은 제목과 여백으로 상태 없는 섹션을 감싼다. */
private fun permissionSettings(
    name: String,
    permission: PermissionState,
) = screenState(name, tab = settingsTab) { modifier ->
    val spacing = LearnRunTheme.spacing
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.screenHorizontal)
                .padding(top = spacing.xl, bottom = spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing.section),
    ) {
        Text(
            text = stringResource(FoundationR.string.permission_settings_title),
            style = LearnRunTheme.typography.headline,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.padding(horizontal = spacing.xs).semantics { heading() },
        )
        PermissionSettingsSection(permission = permission, onOpenSettings = {}, onOpenBatteryGuide = {})
    }
}

private fun goalSettings(name: String) =
    screenState(name, tab = settingsTab) { modifier ->
        val profile = OnboardingFixtures.interruptedAt(OnboardingStep.COMPLETED).profile
        var state by remember {
            mutableStateOf(
                GoalSettingsUiState(
                    snapshot = GoalSettingsSnapshot(profile, stage = null, pending = emptyList(), lastValidMeasurement = null),
                    goal = GoalUiState(loaded = true, axis = profile.axis, durationMinutes = "30", distanceKm = "5"),
                    weeklyFrequency = profile.weeklyFrequency ?: DEFAULT_WEEKLY_FREQUENCY,
                ),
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
        )
    }

private const val DEFAULT_WEEKLY_FREQUENCY = 3
