package com.learnrun.feature.prerun

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.prerun.PainArea
import com.learnrun.core.domain.prerun.PreRunGpsMonitor
import com.learnrun.core.domain.prerun.PreRunGpsReading
import com.learnrun.core.domain.prerun.PreRunValidator
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.PermissionCardKind
import com.learnrun.core.domain.prerun.model.PreRunMode
import com.learnrun.core.domain.prerun.model.PreRunPrimaryAction
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.prerun.model.WindForecast
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.feature.prerun.usecase.ObservePreRunState
import com.learnrun.feature.prerun.usecase.PreRunDraftSession
import com.learnrun.feature.prerun.usecase.PreRunStartRequestFactory
import com.learnrun.feature.prerun.usecase.PreRunStartSuccess
import com.learnrun.feature.prerun.usecase.SendToWatch
import com.learnrun.feature.prerun.usecase.StartRun
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 006은 단일 달리기 경로를 소유한다. 초안 정리 실패는 이미 성공한 시작을 취소하지 않는다. */
data class OpenPreRunSession(
    val cleanupError: DomainError? = null,
    val profileSaveError: DomainError? = null,
)

/**
 * 시작 화면 ViewModel. feature 모듈에 Hilt를 두지 않으므로 app 모듈이 [entry]와 port로 직접 만든다.
 * 선택·체크인은 초안 세션으로 저장하고, 화면 이탈과 재진입 시 저장소의 보존·만료 규칙을 적용한다.
 */
class PreRunViewModel(
    entry: PreRunEntry,
    observe: ObservePreRunState,
    private val session: PreRunDraftSession? = null,
    private val startRun: StartRun? = null,
    profiles: Flow<UserProfile?> = flowOf(null),
    gps: Flow<GpsStatus> = flowOf(GpsStatus.SEARCHING),
    weather: Flow<WindForecast> = flowOf(WindForecast.Loading),
    private val requests: PreRunStartRequestFactory = PreRunStartRequestFactory(),
    private val onOpenRun: (OpenPreRunSession) -> Unit = {},
    private val gpsMonitor: PreRunGpsMonitor? = null,
    private val onGpsQuality: (LocationFix) -> Unit = {},
    private val sendToWatch: SendToWatch? = null,
    private val profileRepository: ProfileRepository? = null,
    onMetric: (PreRunMetric) -> Unit = {},
    elapsedRealtimeMs: () -> Long = { System.nanoTime() / 1_000_000L },
    // 워치 전달과 화면을 나간 뒤 초안 정리용. onCleared에 취소되면 정리가 끊겨 초안·전달 결과가 어긋나므로 일부러 취소하지 않는다.
    // ViewModel마다 하나이며 전달 1회·나가기 1회(left)에서만 쓰므로, 정리가 멈춰도 남는 작업은 화면당 최대 둘이다.
    private val cleanupScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel() {
    private val metrics = PreRunMetrics(elapsedRealtimeMs, onMetric)
    private val gpsReading = MutableStateFlow(PreRunGpsReading(GpsStatus.SEARCHING))

    /**
     * 출발 전 지도 카드에 보일 지금 위치(017 US5). 위치를 받기 전·권한 없음·위치 꺼짐·워치만이면 null이라 임의 위치를 보이지 않는다.
     * 좌표는 화면 안에서만 쓰고 로그·서버로 보내지 않는다.
     */
    val mapLocation: StateFlow<LocationFix?> =
        gpsReading
            .map { mapLocationOf(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)
    private val gpsError = MutableStateFlow<DomainError?>(null)
    private val gpsRestart = MutableStateFlow(0L)
    private var gpsCollection: Job? = null
    private val mutableGpsJumpNotice = MutableStateFlow(false)
    val gpsJumpNotice = mutableGpsJumpNotice.asStateFlow()
    private val selection = MutableStateFlow<RunSelection?>(null)
    private val initializing = MutableStateFlow(session != null)
    private val commandError = MutableStateFlow<DomainError?>(null)
    private val mutablePainNotice = MutableStateFlow(false)
    val painNotice = mutablePainNotice.asStateFlow()
    private val mutableWindNotice = MutableStateFlow(false)
    val windNotice = mutableWindNotice.asStateFlow()
    private val mutableCheckInAdvance = MutableStateFlow(0L)
    val checkInAdvance = mutableCheckInAdvance.asStateFlow()
    private val starting = MutableStateFlow(false)
    private val autoPauseSaving = MutableStateFlow(false)
    private val watchStartPending = MutableStateFlow(false)
    private val expanded = MutableStateFlow(false)
    private val mutableWatchSent = MutableStateFlow(false)
    val watchSent = mutableWatchSent.asStateFlow()
    private val refresh = MutableStateFlow(0L)
    private val profile = profiles.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val autoPauseEnabled =
        combine(starting, autoPauseSaving, mutableWatchSent, profile) { busy, saving, sent, owner ->
            !busy && !saving && !sent && owner != null && profileRepository != null
        }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        session?.let {
            viewModelScope.launch {
                record(it.open())
                initializing.value = false
            }
        }
    }

    // 첫 계획이 오기 전에는 화면 모드를 추측하지 않는다.
    // 무효가 된 선택은 그 값이 아직 남아 있을 때만 비운다. 그 사이 사용자가 새로 고른 값은 지우지 않는다.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val preparedState =
        refresh
            .flatMapLatest {
                observe(entry, selection, session?.draft ?: flowOf(null)) { invalid ->
                    selection.compareAndSet(invalid, null)
                    session?.let { viewModelScope.launch { record(it.clearInvalidSelection(invalid)) } }
                }
            }.combine(
                (
                    if (gpsMonitor !=
                        null
                    ) {
                        gpsReading.map { it.status }
                    } else {
                        gps
                    }
                ).onStart { emit(GpsStatus.SEARCHING) },
            ) { value, gpsStatus ->
                value.copy(
                    gps =
                        when {
                            value.runModeSummary?.mode == RunMode.WATCH -> GpsStatus.NOT_USED
                            gpsMonitor == null && value.gps == GpsStatus.LOCATION_OFF -> GpsStatus.LOCATION_OFF
                            else -> gpsStatus
                        },
                )
            }.combine(forecasts(weather)) { value, forecast ->
                value.copy(weather = forecast)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    // 시작 가능 여부는 초안의 체크인 완료 시각처럼 화면 상태에 드러나지 않는 값도 본다. 초안을 입력으로 받아 바뀔 때마다 다시 계산한다.
    val state: StateFlow<PreRunState?> =
        combine(
            preparedState,
            initializing,
            combine(commandError, gpsError) { command, location -> command ?: location },
            profile,
            combine(combine(starting, autoPauseSaving) { busy, saving -> busy || saving }, session?.draft ?: flowOf(null), ::Pair),
        ) { value, loading, error, profile, (busy, draft) ->
            if (loading || value == null) {
                null
            } else {
                val watch = value.runModeSummary?.mode == RunMode.WATCH
                if (profile != null && draft != null) {
                    val withoutGps = value.copy(gps = GpsStatus.READY)
                    val selected =
                        if (watch) {
                            requests.createForWatch(
                                draft,
                                withoutGps,
                                profile,
                            )
                        } else {
                            requests.create(draft, withoutGps, profile)
                        }
                    metrics.observe(profile.defaultRunMode, profile.defaultPhonePosition, selected is DomainResult.Success)
                }
                val allowed =
                    !busy && profile != null && draft != null &&
                        if (watch) {
                            sendToWatch != null && requests.createForWatch(draft, value, profile) is DomainResult.Success
                        } else {
                            startRun != null && requests.create(draft, value, profile) is DomainResult.Success
                        }
                value.copy(
                    error = error ?: value.error,
                    primaryAction =
                        when {
                            watch -> PreRunPrimaryAction.SendToWatch(allowed)
                            value.gps == GpsStatus.PERMISSION_REQUIRED -> PreRunPrimaryAction.PermissionCard(PermissionCardKind.PERMISSION)
                            value.gps == GpsStatus.LOCATION_OFF -> PreRunPrimaryAction.PermissionCard(PermissionCardKind.LOCATION_OFF)
                            else -> PreRunPrimaryAction.Start(allowed)
                        },
                )
            }
        }.combine(expanded) { value, open ->
            value?.copy(runModeSummary = value.runModeSummary?.let { it.copy(expanded = it.expanded || open) })
        }.combine(mutableWatchSent) { value, sent ->
            if (sent) value?.copy(primaryAction = PreRunPrimaryAction.SendToWatch(false)) else value
        }.combine(mutablePainNotice) { value, notice ->
            // 통증 안내(FR-007)를 닫기 전에는 시작·전달을 열지 않는다.
            if (notice) value?.copy(primaryAction = value.primaryAction.disabled()) else value
        }.combine(watchStartPending) { value, pending ->
            value?.copy(waitingForWatchStart = pending && value.runModeSummary?.mode == RunMode.PHONE_WATCH)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    // 날씨는 화면이 상태를 구독하는 동안만 받는다. 강풍이면 초안에 아직 기록이 없을 때만 안내를 띄운다.
    private fun forecasts(weather: Flow<WindForecast>): Flow<WindForecast> =
        combine(weather.onStart { emit(WindForecast.Loading) }, session?.draft ?: flowOf(null), ::Pair)
            .onEach { (forecast, draft) ->
                if (forecast is WindForecast.Loaded && forecast.strongWind && draft != null && draft.windNoticeShownAt == null) {
                    showWindNotice()
                }
            }.map { it.first }
            .distinctUntilChanged()

    // 저장이 끝나기 전에 예보·초안이 다시 와도 저장을 겹쳐 시작하지 않는다.
    // 안내 저장 실패는 날씨가 시작을 막지 않도록(FR-026) 오류로 올리지 않는다. 예보나 초안이 바뀌면 다시 시도한다.
    private var windNoticeSaving = false

    private fun showWindNotice() {
        val drafts = session ?: return
        if (windNoticeSaving) return
        windNoticeSaving = true
        viewModelScope.launch {
            try {
                val marked = drafts.markWindNotice()
                if (marked is DomainResult.Success && marked.value) mutableWindNotice.value = true
            } finally {
                windNoticeSaving = false
            }
        }
    }

    fun dismissWindNotice() {
        mutableWindNotice.value = false
    }

    fun toggleRunMode() {
        expanded.value = !expanded.value
    }

    fun onRunMode(mode: RunMode) {
        if (state.value?.runModeOptions?.any { it.mode == mode && it.enabled } != true) return
        expanded.value = true
        command { runMode(mode) }
    }

    // 설정 화면과 같은 프로필 값이라 바로 저장한다. 바뀐 값은 프로필 관찰로 요약과 시작 요청 autoPause에 들어간다(FR-029·FR-031).
    fun onAutoPause(enabled: Boolean) {
        if (starting.value || mutableWatchSent.value) return
        val repository = profileRepository ?: return
        if (state.value == null || !autoPauseSaving.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val result = repository.patch(ProfilePatch(autoPause = Patch.Set(enabled)))
                record(result.map { })
                if (result is DomainResult.Success) {
                    // 시작 요청도 같은 값을 읽을 때까지 출발을 잠근다.
                    preparedState.first { it?.runModeSummary?.autoPause == result.value.autoPause }
                }
            } finally {
                autoPauseSaving.value = false
            }
        }
    }

    fun onPhonePosition(position: PhonePosition) {
        if (state.value?.runModeSummary?.mode != RunMode.PHONE) return
        expanded.value = true
        command { phonePosition(position) }
    }

    fun onSelectionChange(next: RunSelection) {
        if (starting.value || mutableWatchSent.value) return
        if (session == null) {
            selection.value = next
        } else {
            viewModelScope.launch { record(session.select(next)) }
        }
    }

    fun onPain(value: Boolean) = checkInCommand { pain(value) }

    fun onFatigue(value: Int) = checkInCommand { fatigue(value) }

    fun onPainArea(value: PainArea) = checkInCommand { toggleArea(value) }

    // 통증·피로도를 모두 고르면 "다음" 없이 바로 체크인을 확인한다(005 US1 AS2). 통증 안내는 확인 결과로 그대로 띄운다.
    private fun checkInCommand(action: suspend PreRunDraftSession.() -> DomainResult<Unit>) {
        if (starting.value || mutableWatchSent.value) return
        val drafts = session ?: return
        viewModelScope.launch {
            val result = drafts.action()
            record(result)
            if (result !is DomainResult.Success) return@launch
            val draft = drafts.draft.value ?: return@launch
            val answered = PreRunValidator.isCheckInComplete(draft.mode, draft.pain, draft.fatigue)
            if (draft.mode == PreRunMode.STAGE && answered && draft.checkInCompletedAt == null) confirm(drafts)
        }
    }

    fun dismissPainNotice() {
        if (!mutablePainNotice.value) return
        mutablePainNotice.value = false
        if (advanceAfterNotice) mutableCheckInAdvance.value += 1
    }

    // 자동 확인으로 뜬 통증 안내는 닫아도 체크인 카드에 머물러 통증 부위를 고를 수 있게 한다. "다음"으로 뜬 안내만 닫을 때 넘긴다.
    private var advanceAfterNotice = true

    fun confirmCheckIn() {
        if (starting.value || mutablePainNotice.value || mutableWatchSent.value) return
        session?.let { viewModelScope.launch { confirm(it, always = true) } }
    }

    // 답을 고칠 때마다 자동 확인이 다시 돌므로, 다음 구역으로 넘기는 건 초안마다 처음 한 번만 한다. "다음"을 직접 누르면 늘 넘긴다.
    private var advancedDraft: Id? = null

    private suspend fun confirm(
        drafts: PreRunDraftSession,
        always: Boolean = false,
    ) {
        if (mutablePainNotice.value) return
        when (val result = drafts.confirm()) {
            is DomainResult.Failure -> {
                commandError.value = result.error
            }

            is DomainResult.Success -> {
                commandError.value = null
                val draftId = drafts.draft.value?.draftId
                // 겹친 확인이 false를 돌려줘도 이미 띄운 안내를 내리지 않는다.
                if (result.value) {
                    advanceAfterNotice = always
                    mutablePainNotice.value = true
                } else if (always || draftId != advancedDraft) {
                    mutableCheckInAdvance.value += 1
                }
                advancedDraft = draftId
            }
        }
    }

    // 초안 정리에 실패해도 화면에 가두지 않는다. 남은 초안은 30분 만료와 다음 진입 때의 정리 규칙이 처리한다.
    // 워치로 보낸 뒤에는 초안이 이미 완료 처리됐으므로 정리를 기다리지 않고 바로 나간다.
    // 나가기는 정리를 기다리지 않는다. Room·초안 잠금이 멈춰도 뒤로 가기·"홈으로"가 먹어야 한다(S15P31E104-382).
    // 진행 중인 워치 전달은 취소하지 않는다. 워치가 이미 준비를 받았을 수 있어, 전달(기본값 저장·초안 완료 포함)을 끝까지 둔 뒤
    // 초안 정리를 이어서 돌린다. 둘 다 ViewModel이 해제돼도 끝나도록 [cleanupScope]에서 돌린다.
    // 휴대폰 시작은 006이 run을 저장한 뒤 취소되면 활성 run이 남으므로 끝날 때까지 나가지 않는다(워치 확인·위치 등록 각 10초 안).
    // 헤더 뒤로·시스템 뒤로·"홈으로"가 겹쳐도 화면은 한 번만 나간다.
    fun leave(onLeft: () -> Unit) {
        if (left || phoneStartJob?.isActive == true) return
        left = true
        onLeft()
        val sending = sendJob
        session?.let {
            cleanupScope.launch {
                sending?.join()
                it.leave()
            }
        }
    }

    private var left = false
    private var phoneStartJob: Job? = null
    private var sendJob: Job? = null

    fun start() {
        if (left || mutablePainNotice.value) return
        if (state.value?.primaryAction is PreRunPrimaryAction.SendToWatch) {
            sendWatch()
            return
        }
        if (starting.value || autoPauseSaving.value || (state.value?.primaryAction as? PreRunPrimaryAction.Start)?.enabled != true) return
        val drafts = session ?: return
        val consumer = startRun ?: return
        starting.value = true
        phoneStartJob =
            viewModelScope.launch {
                var leaving = false
                try {
                    commandError.value = null
                    val result: DomainResult<PreRunStartSuccess> =
                        drafts.useDraft { draft ->
                            val current = preparedState.value ?: return@useDraft validationFailure(ValidationCodes.REQUIRED, "state")
                            val owner = profile.value ?: return@useDraft validationFailure(ValidationCodes.REQUIRED, "profile")
                            when (val request = requests.create(draft, current, owner)) {
                                is DomainResult.Failure -> {
                                    request
                                }

                                is DomainResult.Success -> {
                                    watchStartPending.value = request.value.start.mode == RunMode.PHONE_WATCH
                                    gpsReading.value.lastFix?.let(onGpsQuality)
                                    consumer(draft.draftId, request.value)
                                        .also { result ->
                                            if (result is DomainResult.Success) {
                                                metrics.started(
                                                    request.value.start.mode,
                                                    request.value.start.phonePosition,
                                                )
                                            }
                                        }
                                }
                            }
                        }
                    when (result) {
                        is DomainResult.Success -> {
                            gpsCollection?.cancel()
                            leaving = true
                            commandError.value = result.value.draftCleanupError
                            onOpenRun(OpenPreRunSession(result.value.draftCleanupError, result.value.profileSaveError))
                        }

                        is DomainResult.Failure -> {
                            commandError.value = result.error
                            val error = result.error as? DomainError.Validation
                            if (error?.code == PreRunValidator.CHECK_IN_EXPIRED) mutablePainNotice.value = false
                            if (error?.code in setOf("SELECTION_STALE", "CHALLENGE_UNAVAILABLE", "STAGE_NOT_READY")) {
                                refresh.value += 1
                            } else if (error?.code == ValidationCodes.NOT_ALLOWED && error.field == "runSession") {
                                leaving = true
                                onOpenRun(OpenPreRunSession())
                            }
                        }
                    }
                } finally {
                    // starting은 성공 뒤 중복 출발 방지를 위해 유지하지만 대기 문구는 요청 종료와 함께 내린다.
                    watchStartPending.value = false
                    if (!leaving) starting.value = false
                }
            }
    }

    private fun sendWatch() {
        if (starting.value || autoPauseSaving.value ||
            (state.value?.primaryAction as? PreRunPrimaryAction.SendToWatch)?.enabled != true
        ) {
            return
        }
        val drafts = session ?: return
        val sender = sendToWatch ?: return
        starting.value = true
        // 화면을 나가도 전달 결과(기본값 저장·초안 완료)를 버리지 않도록 viewModelScope가 아닌 cleanupScope에서 돌린다.
        sendJob =
            cleanupScope.launch {
                try {
                    commandError.value = null
                    val result =
                        drafts.useDraft { draft ->
                            val current = preparedState.value ?: return@useDraft validationFailure(ValidationCodes.REQUIRED, "state")
                            val owner = profile.value ?: return@useDraft validationFailure(ValidationCodes.REQUIRED, "profile")
                            when (val request = requests.createForWatch(draft, current, owner)) {
                                is DomainResult.Failure -> {
                                    request
                                }

                                is DomainResult.Success -> {
                                    sender(draft.draftId, request.value).also { result ->
                                        if (result is DomainResult.Success) {
                                            metrics.started(
                                                request.value.start.mode,
                                                request.value.start.phonePosition,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    when (result) {
                        is DomainResult.Failure -> {
                            commandError.value = result.error
                            val code = (result.error as? DomainError.Validation)?.code
                            if (code == PreRunValidator.CHECK_IN_EXPIRED) mutablePainNotice.value = false
                            if (code in setOf("SELECTION_STALE", "CHALLENGE_UNAVAILABLE", "STAGE_NOT_READY")) refresh.value += 1
                        }

                        is DomainResult.Success -> {
                            mutableWatchSent.value = true
                            commandError.value = result.value.profileSaveError ?: result.value.draftCleanupError
                        }
                    }
                } finally {
                    starting.value = false
                }
            }
    }

    fun resume() {
        metrics.resume()
        session?.let {
            viewModelScope.launch {
                initializing.value = true
                record(it.open())
                initializing.value = false
            }
        }
    }

    fun stop() {
        metrics.pause()
        session?.let {
            viewModelScope.launch {
                mutablePainNotice.value = false
                mutableWindNotice.value = false
                record(it.leave())
            }
        }
    }

    /** app/화면의 repeatOnLifecycle(STARTED)에서 호출한다. 취소는 준비 위치 요청만 해제한다. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    suspend fun collectGps() {
        val monitor = gpsMonitor ?: awaitCancellation()
        val collection = currentCoroutineContext()[Job]
        gpsCollection = collection
        gpsReading.value = PreRunGpsReading(GpsStatus.SEARCHING)
        var wasReady = false
        try {
            combine(
                preparedState,
                profile,
                combine(session?.draft ?: flowOf(null), initializing, ::Pair),
            ) { prepared, owner, (draft, loading) ->
                // US2가 계산한 유효 방식이 있으면 잠긴 기본값 대신 그 값을 따른다.
                if (prepared == null || owner == null || loading) {
                    null
                } else {
                    prepared.runModeSummary?.mode ?: draft?.runMode ?: owner.defaultRunMode
                }
            }.filterNotNull()
                .distinctUntilChanged()
                .combine(gpsRestart, ::Pair)
                .flatMapLatest { (mode, _) -> monitor.observe(mode) }
                .collect { reading ->
                    gpsReading.value = reading
                    gpsError.value = reading.error
                    // reading은 fix마다 바뀌므로 READY로 바뀐 순간에만 안내 저장을 시도한다.
                    val ready = reading.status == GpsStatus.READY
                    if (ready && !wasReady) showGpsJumpNotice()
                    wasReady = ready
                }
        } finally {
            if (gpsCollection === collection) {
                gpsCollection = null
                gpsReading.value = PreRunGpsReading(GpsStatus.SEARCHING)
                gpsError.value = null
                mutableGpsJumpNotice.value = false
            }
        }
    }

    // 시작 중에는 초안 잠금이 길어질 수 있어 위치 수집과 분리해 실행한다.
    // 안내 저장 실패는 시작을 막을 일이 아니라 오류로 올리지 않는다. 다음에 READY가 되면 다시 시도한다.
    private fun showGpsJumpNotice() {
        val drafts = session ?: return
        viewModelScope.launch {
            val marked = drafts.markGpsJumpNotice()
            if (marked is DomainResult.Success && marked.value) mutableGpsJumpNotice.value = true
        }
    }

    fun restartGps() {
        commandError.value = null
        gpsRestart.value += 1
    }

    private fun command(action: suspend PreRunDraftSession.() -> DomainResult<Unit>) {
        if (starting.value || mutableWatchSent.value) return
        session?.let { viewModelScope.launch { record(it.action()) } }
    }

    private fun record(result: DomainResult<Unit>) {
        commandError.value = (result as? DomainResult.Failure)?.error
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

private fun PreRunPrimaryAction.disabled(): PreRunPrimaryAction =
    when (this) {
        is PreRunPrimaryAction.Start -> PreRunPrimaryAction.Start(false)
        is PreRunPrimaryAction.SendToWatch -> PreRunPrimaryAction.SendToWatch(false)
        is PreRunPrimaryAction.PermissionCard -> this
    }

/** 지도에 보일 위치. 권한·위치 서비스·워치만 상태에서는 마지막 위치가 남아 있어도 보이지 않는다(017 FR-021). */
internal fun mapLocationOf(reading: PreRunGpsReading): LocationFix? =
    when (reading.status) {
        GpsStatus.PERMISSION_REQUIRED, GpsStatus.LOCATION_OFF, GpsStatus.NOT_USED -> null
        else -> reading.lastFix
    }
