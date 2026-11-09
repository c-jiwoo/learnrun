package com.learnrun.feature.report

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.report.DiscardOutcome
import com.learnrun.core.domain.report.ReportDetail
import com.learnrun.core.domain.report.ReportDetailRepository
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.ReportUpdateWriter
import com.learnrun.core.domain.report.ResultLevelGuideSource
import com.learnrun.core.domain.report.UploadHoldRepository
import com.learnrun.core.domain.report.slot.AiFeedbackSlot
import com.learnrun.core.domain.report.slot.AiFeedbackSource
import com.learnrun.core.domain.report.slot.AiFeedbackState
import com.learnrun.core.domain.report.slot.FatigueSectionSource
import com.learnrun.core.domain.report.slot.XpBadge
import com.learnrun.core.domain.report.slot.XpSource
import com.learnrun.feature.report.card.CardImage
import com.learnrun.feature.report.card.RecordCardMaker
import com.learnrun.feature.report.di.ReportBackgroundScope
import com.learnrun.feature.report.navigation.ReportRoutes
import com.learnrun.feature.report.usecase.Celebration
import com.learnrun.feature.report.usecase.FinalizeOutcome
import com.learnrun.feature.report.usecase.MilestoneCelebration
import com.learnrun.feature.report.usecase.RecommendationUpdates
import com.learnrun.feature.report.usecase.ReportLevelGuidanceUpdater
import com.learnrun.feature.report.usecase.RunResultFinalizer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

/** 화면이 한 번만 처리하는 일. */
sealed interface ResultEvent {
    /** "버리기"로 기록을 지웠다. 화면을 닫는다. */
    data object Close : ResultEvent

    /** 체감 강도를 저장하지 못했다. 짧은 안내를 보인다. */
    data object PerceivedExertionNotSaved : ResultEvent

    data object AiReactionNotSaved : ResultEvent
}

/**
 * 결과 화면 ViewModel(T044). Room의 run·기기 보조값·hold 행과 다른 스펙 자리를 관찰해 [ResultUiState]를 만든다.
 * hold 여부는 캐시하지 않고 매번 Room 값을 쓴다. 그래서 hold가 풀린 뒤 복원된 화면에는 "저장할까요?"가 없다.
 * 짧은 기록 질문에 답하지 않고 화면을 떠나면([onCleared]) hold를 푼다(FR-006). 화면 닫기 동작은 화면이 받은 콜백이 한다.
 * 화면을 떠날 때 사진 카드가 없으면 화면이 그려 둔 자동 카드로 `AUTO` 카드를 저장한다(T075, FR-032).
 *
 * 화면을 열 때 [RunResultFinalizer]로 종료 처리를 한 번 요청한다. 처리는 앱 범위에서 돌아 화면을 닫아도 끝까지 하고, 같은 run을
 * 처리 중이면 그 처리를 기다린다. report가 이미 있으면 다시 계산하지 않는다.
 * 비교 대상 축하(T046)는 종료 처리를 기다리지 않고 바로 찾는다. 011 기록 상세는 이 화면을 다시 열지 않는다(2026-11-06).
 * 체감 강도(T052)는 [selectPerceivedExertion]으로 고를 때마다 저장하고, 저장에 성공하면 추천을 다시 계산한다(US2-4).
 * 종료 처리가 끝나면 Room의 report가 바뀌어 화면이 다시 그려진다.
 *
 * 고칠 점·추천(T059): 체감 강도를 저장한 바로 뒤 추천을 다시 계산해 저장하고, "알겠어요"는
 * `userChoice=ACKNOWLEDGED`·`chosenAt`만 저장한다. 화면을 떠나면 `recommendationClosedAt`을 확정하고 그 뒤로는 다시 계산하지 않는다.
 * 확정 여부는 기기 보조값에만 있어서, 이 행이 없는 기록(다른 기기)은 다시 계산하지 않는다. 004 port는 받지 않는다(FR-021).
 * report를 바꾸는 일은 모두 저장 port([UpdatePerceivedExertionUseCase], [ReportUpdateWriter])가 한 트랜잭션 안에서 최신 report를
 * 읽고 쓴다. 이 화면 안의 순서(저장 → 재계산 → 확정)는 앱 범위에서 [reportWriteLock] 하나로 지킨다.
 */
@HiltViewModel
class ResultViewModel
    @Inject
    constructor(
        private val savedStateHandle: SavedStateHandle,
        private val runs: RunRepository,
        private val details: ReportDetailRepository,
        private val holds: UploadHoldRepository,
        private val fatigueSource: FatigueSectionSource,
        private val aiFeedbackSource: AiFeedbackSource,
        xpSource: XpSource,
        private val rules: ReportRuleSet,
        @param:ReportBackgroundScope private val backgroundScope: CoroutineScope,
        finalizer: RunResultFinalizer,
        private val celebration: MilestoneCelebration,
        private val clock: Clock,
        private val updatePerceivedExertion: UpdatePerceivedExertionUseCase,
        private val reportUpdates: ReportUpdateWriter,
        private val cardMaker: RecordCardMaker,
        private val levelGuides: ResultLevelGuideSource = ResultLevelGuideSource.None,
    ) : ViewModel() {
        private val runId: RunId? =
            savedStateHandle.get<String>(ReportRoutes.RUN_ID)?.let { Id.parse(it, ReportRoutes.RUN_ID).getOrNull() }

        // 짧은 기록 질문의 답. 프로세스가 다시 만들어져도 다시 묻지 않게 SavedStateHandle에 둔다.
        private val answer = savedStateHandle.getStateFlow<String?>(KEY_ANSWER, null)

        // 마지막으로 그린 상태가 hold 질문에 답하지 않은 상태였는지. 화면을 떠날 때 hold를 풀지 정한다.
        @Volatile
        private var unansweredHold = false

        private val finalizeStatus = MutableStateFlow(if (runId == null) FinalizeStatus.DONE else FinalizeStatus.RUNNING)

        // 이번 화면에서 보일 축하. 축하 처리한 뒤에도 이 화면에서는 그대로 보인다.
        private val pendingCelebration = MutableStateFlow<Celebration?>(null)

        @Volatile
        private var celebrationMarked = false

        private val reportRules = ReportRules.from(rules)

        private val levelGuidance = ReportLevelGuidanceUpdater(reportUpdates, details, reportRules, levelGuides)

        // 이 화면이 report 영역을 바꾸는 일(체감 강도 저장·추천 재계산·"알겠어요")과 추천 확정의 순서를 지킨다.
        // 체감 강도를 빠르게 바꿔 눌러도 누른 순서대로 저장·재계산하고, 고른 직후 떠나도 재계산이 확정보다 먼저 끝난다.
        // 다른 경로(011 기록 상세 등)와의 덮어쓰기는 저장 port가 한 트랜잭션 안에서 읽고 써서 막는다.
        private val reportWriteLock = Mutex()

        private var finalizing: Deferred<FinalizeOutcome>? = null

        // 화면이 마지막으로 그린 자동 카드(T075). 사진 카드 없이 화면을 떠나면 이 이미지로 AUTO 카드를 저장한다.
        @Volatile
        private var autoCardImage: CardImage? = null

        // "버리기"로 기록을 지웠다. 지운 기록에는 카드를 만들지 않는다.
        @Volatile
        private var discarded = false

        private val eventChannel = Channel<ResultEvent>(Channel.BUFFERED)
        val events: Flow<ResultEvent> = eventChannel.receiveAsFlow()

        val uiState: StateFlow<ResultUiState> =
            if (runId == null) {
                MutableStateFlow(ResultUiState.Missing)
            } else {
                combine(
                    runs.observe(runId),
                    details.observe(runId),
                    holds.observeHeld(runId),
                    aiFeedbackSource.observe(runId),
                    xpSource.observe(runId),
                    answer,
                    finalizeStatus,
                    pendingCelebration,
                ) { values ->
                    val record = values[0] as RunRecord?
                    val held = values[2] as Boolean
                    val state =
                        ResultUiStateFactory
                            .create(
                                record = record,
                                detail = values[1] as ReportDetail?,
                                held = held,
                                answer = (values[5] as String?)?.let(ShortRunAnswer::valueOf),
                                fatigue = record?.let(fatigueSource::section),
                                aiFeedback = values[3] as AiFeedbackSlot,
                                xp = values[4] as XpBadge?,
                                rules = rules,
                                finalize = values[6] as FinalizeStatus,
                            ).withCelebration(values[7] as Celebration?)
                    held to state
                }.onEach { (held, state) ->
                    unansweredHold = held && (state as? ResultUiState.Ready)?.header?.shortRun == ShortRunNotice.ASK
                }.map { (_, state) -> state }
                    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ResultUiState.Loading)
            }

        init {
            if (runId != null) {
                // 처리는 앱 범위에서 돈다. 화면이 사라지면 결과를 기다리는 것만 멈춘다.
                val finalizing = finalizer.start(runId).also { this.finalizing = it }
                viewModelScope.launch {
                    finalizeStatus.value =
                        when (finalizing.await()) {
                            is FinalizeOutcome.Finalized, FinalizeOutcome.AlreadyFinalized -> FinalizeStatus.DONE
                            FinalizeOutcome.AwaitingWatchData -> FinalizeStatus.AWAITING_WATCH_DATA
                            is FinalizeOutcome.Failed -> FinalizeStatus.FAILED
                        }
                    fillLevelGuidanceWhenJudged(runId)
                }
            }
            if (runId != null) {
                // 축하는 종료 처리를 기다리지 않는다. 이정표는 011이 기록 완료 이벤트로 따로 만든다.
                viewModelScope.launch {
                    celebration.observePending(runId).collect { pending ->
                        if (!celebrationMarked) pendingCelebration.value = pending
                    }
                }
            }
        }

        /** 축하가 화면에 보였다. 보이지 않은 대상까지 모두 축하 처리해 다시 뜨지 않게 한다. 이 화면에서 한 번만 한다. */
        fun onCelebrationShown() {
            val id = runId ?: return
            val shown = pendingCelebration.value ?: return
            if (celebrationMarked) return
            celebrationMarked = true
            // 화면을 바로 닫아도 끝나게 앱 범위에서 부른다. 실패하면 다음 종료 직후 화면에서 다시 축하한다.
            backgroundScope.launch { celebration.markShown(id, shown) }
        }

        /** 화면이 자동 카드 미리보기를 그렸다. 값이 바뀌어 다시 그리면 마지막 이미지만 둔다. */
        fun onAutoCardRendered(image: CardImage) {
            autoCardImage = image
        }

        /**
         * 체감 강도를 골랐다(T052, FR-014). 고를 때마다 저장하고, 화면은 Room에 바뀐 값으로 다시 그린다.
         * 고르자마자 화면을 닫아도 끝나게 앱 범위에서 저장한다. 측정 기록과 report 전 기록은 use case가 거절한다.
         * 저장하지 못하면 로그를 남기고 [ResultEvent.PerceivedExertionNotSaved]로 알린다. 선택 강조는 Room 값대로 되돌아간다.
         * 저장에 성공하면 같은 잠금 안에서 바로 추천을 다시 계산한다(US2-4). 실패하면 다시 계산하지 않는다.
         */
        fun selectPerceivedExertion(level: Int) {
            val id = runId ?: return
            // UNDISPATCHED라 부른 스레드에서 바로 잠금 순서를 잡는다. 앱 범위 dispatcher가 여러 스레드여도 누른 순서가 유지된다.
            backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
                val result =
                    reportWriteLock.withLock {
                        updatePerceivedExertion(id, level).also { saved ->
                            if (saved is DomainResult.Success) recalculateRecommendation(id)
                        }
                    }
                if (result is DomainResult.Failure) {
                    Log.w(TAG, "perceived exertion save failed: ${result.error}")
                    eventChannel.send(ResultEvent.PerceivedExertionNotSaved)
                }
            }
        }

        /**
         * "보관": hold를 풀어 판정 없이 보관하고 보낸다. "워치만" 기록은 hold가 없어 답만 남긴다.
         * 풀지 못하면 답을 저장하지 않고 질문을 남긴다. 화면을 떠나면 [onCleared]가 다시 푼다.
         */
        fun keep() {
            val id = runId ?: return
            viewModelScope.launch {
                // 실패하면 unansweredHold가 그대로라 질문이 남고, 화면을 떠날 때 다시 푼다.
                if (holds.release(id) is DomainResult.Success) {
                    unansweredHold = false
                    savedStateHandle[KEY_ANSWER] = ShortRunAnswer.KEPT.name
                }
            }
        }

        /**
         * "버리기": hold가 있으면 로컬에서 지운다. 이미 서버에 반영된 기록(저장소가 KEPT)과 hold가 없는 "워치만" 기록은
         * 지우지 않고 "판정 없이 보관" 문구를 보인다.
         */
        fun discard() {
            val id = runId ?: return
            unansweredHold = false
            viewModelScope.launch {
                val held = holds.isHeld(id).getOrNull() == true
                // 지우고 나면 카드 행이 없어 이미지 경로를 알 수 없으니 먼저 읽어 둔다.
                val cardPaths = if (held) cardMaker.imagePaths(id) else emptyList()
                val outcome = if (held) holds.discard(id) else DomainResult.Success(DiscardOutcome.KEPT)
                when (outcome.getOrNull()) {
                    DiscardOutcome.DISCARDED -> {
                        discarded = true
                        autoCardImage = null
                        // 카드 행은 run과 같이 CASCADE로 지워졌다. 사진이 들어간 이미지 파일도 앱 범위에서 바로 지운다.
                        backgroundScope.launch { cardMaker.deleteImages(cardPaths) }
                        eventChannel.send(ResultEvent.Close)
                    }

                    DiscardOutcome.KEPT -> {
                        savedStateHandle[KEY_ANSWER] = ShortRunAnswer.DISCARD_KEPT.name
                    }

                    // 지우지 못했으면 질문을 남긴다. 화면을 떠나면 hold를 푼다.
                    null -> {
                        unansweredHold = held
                    }
                }
            }
        }

        /**
         * "도움이 됐어요". 결과 화면에 보인 문장에만 010 반응을 저장한다. 이미 저장했으면 아무것도 하지 않는다.
         * 누르고 바로 떠나도 저장되게 앱 범위에서 한다. 저장하지 못하면 [ResultEvent.AiReactionNotSaved]로 알린다.
         */
        fun markAiFeedbackHelpful() {
            val id = runId ?: return
            val slot = (uiState.value as? ResultUiState.Ready)?.aiFeedback ?: return
            if (slot.state != AiFeedbackState.READY || slot.feedbackId != id || slot.helpful) return
            backgroundScope.launch {
                if (aiFeedbackSource.markHelpful(id) is DomainResult.Failure) {
                    eventChannel.send(ResultEvent.AiReactionNotSaved)
                }
            }
        }

        /**
         * "알겠어요". `userChoice=ACKNOWLEDGED`·`chosenAt`을 저장한다. 이미 눌렀으면 아무것도 하지 않는다.
         * 누르고 바로 떠나도 저장되게 앱 범위에서 한다.
         */
        fun acknowledgeRecommendation() {
            val id = runId ?: return
            val at = clock.now()
            backgroundScope.launch {
                val result =
                    reportWriteLock.withLock {
                        reportUpdates.update(id) { record -> RecommendationUpdates.acknowledged(record, at) }
                    }
                if (result is DomainResult.Failure) Log.w(TAG, "recommendation acknowledge failed: ${result.error}")
            }
        }

        // [reportWriteLock]을 잡은 채로 부른다. 확정 전이고 기기 보조값이 있는 기록만 다시 계산하고, 결과가 같으면 쓰지 않는다.
        // report·확정 여부·levelBasis를 저장 port의 한 트랜잭션 안에서 최신 값으로 읽고 쓴다([ReportLevelGuidanceUpdater]).
        // 실패해도 체감 강도 저장은 그대로 둔다.
        private suspend fun recalculateRecommendation(id: RunId) {
            val result = levelGuidance.update(id)
            if (result is DomainResult.Failure) Log.w(TAG, "recommendation recalculation failed: ${result.error}")
        }

        // 종료 처리 때 판정이 PENDING이었거나(워치 수신 대기, 004 일시 실패 등) 보충이 실패하면 수준 안내 없이 끝난다.
        // 판정 확정과 추천이 있는 report가 둘 다 갖춰지면(순서는 상관없다) 저장된 안내가 없고 004가 안내를 줄 때만 한 번 채운다.
        // 기다림은 viewModelScope라 화면을 닫으면 멈춘다. 추천을 확정했으면(recommendationClosedAt) 저장 port가 바꾸지 않는다.
        private suspend fun fillLevelGuidanceWhenJudged(id: RunId) {
            val judged =
                runs.observe(id).first {
                    it == null || (it.judgement.status != JudgementStatus.PENDING && it.report?.recommendation != null)
                } ?: return
            if (judged.report?.recommendation?.levelGuidance != null) return
            backgroundScope.launch {
                reportWriteLock.withLock {
                    val result = levelGuidance.fillMissing(id)
                    if (result is DomainResult.Failure) Log.w(TAG, "level guidance fill failed: ${result.error}")
                }
            }
        }

        override fun onCleared() {
            closeRecommendation()
            val id = runId
            // 답하지 않고 화면을 떠났다. viewModelScope는 이미 취소돼 앱 범위에서 푼다.
            if (id != null && unansweredHold) {
                unansweredHold = false
                backgroundScope.launch { holds.release(id) }
            }
            // 사진 카드가 없으면 자동 카드를 앨범에 넣는다(FR-032). 실패해도 결과 화면 흐름에는 영향이 없다.
            // 저장을 맡기면 이 ViewModel은 Bitmap을 바로 놓는다. 실패하면 로그만 남기고, 같은 기록의 결과 화면에 다시 들어와
            // 미리보기를 그린 뒤 떠날 때 AUTO 카드가 없으면(또는 이미지 파일이 없으면) 다시 만든다.
            val image = autoCardImage
            autoCardImage = null
            if (id != null && image != null && !discarded) {
                backgroundScope.launch {
                    val saved = cardMaker.saveAutoIfNoPhoto(id, image)
                    if (saved is DomainResult.Failure) Log.w(TAG, "auto card save failed: ${saved.error}")
                }
            }
            super.onCleared()
        }

        // 화면을 떠나며 추천을 확정한다. 기기 보조값 행은 종료 처리가 쓰므로, 처리 중이면 끝난 뒤 떠난 시각으로 확정한다.
        // 앞서 맡긴 체감 강도 저장·재계산이 끝난 뒤 확정하게 같은 잠금을 잡는다.
        // 행이 없으면(다른 기기, 종료 처리 실패) 저장소가 거절하고 그대로 둔다.
        private fun closeRecommendation() {
            val id = runId ?: return
            val closedAt = clock.now()
            val pending = finalizing
            backgroundScope.launch {
                pending?.await()
                reportWriteLock.withLock { details.closeRecommendation(id, closedAt) }
            }
        }

        private fun ResultUiState.withCelebration(celebration: Celebration?): ResultUiState =
            if (this is ResultUiState.Ready && celebration != null) copy(celebration = celebration.shown) else this

        private companion object {
            const val KEY_ANSWER = "report_short_run_answer"
            const val STOP_TIMEOUT_MS = 5_000L
            const val TAG = "LearnRunReport"
        }
    }
