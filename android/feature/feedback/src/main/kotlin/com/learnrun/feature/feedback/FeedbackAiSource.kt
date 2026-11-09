package com.learnrun.feature.feedback

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackRepository
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.report.slot.AiFeedbackSlot
import com.learnrun.core.domain.report.slot.AiFeedbackSource
import com.learnrun.core.domain.report.slot.AiFeedbackState
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Duration
import javax.inject.Inject

/**
 * 009 결과 화면 AI 자리(T034). 자리가 처음 들어온 시각(`resultOpenedAt`)부터 15초 안에 받은 문장만 띄우고, 15초가 지나면 접는다(spec FR-014·FR-016).
 * 다시 열면 이미 띄운 run만 문장을 보여 준다. polling과 15초 타이머는 화면이 이 flow를 모으는 동안만 돈다. 화면은 009 `AiFeedbackSlotSection`이 그린다.
 * 미동의로 연 자리는 진입·노출·polling을 만들지 않는다. 안내는 지금 AI 피드백 동의가 꺼져 있을 때만 보이고(spec FR-018),
 * 설정에서 동의를 켜고 돌아오면 접는다. 그 run에는 소급 요청이 없고(spec FR-019) 나중에 생긴 문장은 011 상세에서 본다.
 * 기다리는 중 미동의가 되면 polling을 바로 멈춘다. 측정 run은 결과 화면에 AI 자리가 없어 아무것도 만들지 않는다.
 */
class FeedbackAiSource
    @Inject
    constructor(
        private val repository: FeedbackRepository,
        private val consents: ConsentRepository,
        private val clock: Clock,
    ) : AiFeedbackSource {
        override suspend fun markHelpful(runId: RunId) = repository.markHelpful(runId, clock.now())

        override fun observe(runId: RunId): Flow<AiFeedbackSlot> =
            channelFlow {
                // 측정 run은 003 화면이 결과를 보여 주고 AI 자리가 없다. 진입·노출 기록과 polling을 만들지 않는다(spec Clarifications 2026-10-30).
                if (!repository.opensOnResultScreen(runId)) {
                    send(AiFeedbackSlot.HIDDEN)
                    awaitCancellation()
                }
                val first = repository.observe(runId).first()
                // 미동의 run은 안내만 보이고 반응·polling은 만들지 않는다. 무효 측정은 자리 자체가 없다.
                if (first.hidesSlot()) {
                    val aiGranted = consents.observeEffective().map { it.isGranted(ConsentKind.AI_FEEDBACK) }
                    combine(repository.observe(runId), aiGranted) { view, granted ->
                        if (view == FeedbackView.ConsentOff && !granted) slot(AiFeedbackState.CONSENT_OFF) else AiFeedbackSlot.HIDDEN
                    }.distinctUntilChanged().collect { send(it) }
                    return@channelFlow
                }
                val deadline = repository.markResultOpened(runId, clock.now()).plus(RESULT_DISPLAY_LIMIT)
                val remaining = Duration.between(clock.now(), deadline)
                val expired = MutableStateFlow(!remaining.isPositive)
                val polling =
                    if (!expired.value && first == FeedbackView.Waiting) repository.startResultPolling(runId, deadline, this) else null
                if (!expired.value) {
                    launch {
                        delay(remaining.toMillis())
                        expired.value = true
                        polling?.cancel()
                    }
                }
                var shownHere = false
                combine(repository.observe(runId), expired) { view, isExpired ->
                    when (view) {
                        FeedbackView.Waiting -> {
                            slot(if (isExpired) AiFeedbackState.EXPIRED else AiFeedbackState.WAITING)
                        }

                        is FeedbackView.Ready -> {
                            if (view.shownOnResultAt == null && !shownHere && !isExpired) {
                                repository.markShownOnResult(runId, clock.now())
                                shownHere = true
                            }
                            if (view.shownOnResultAt != null || shownHere) {
                                AiFeedbackSlot(
                                    AiFeedbackState.READY,
                                    view.sentences,
                                    runId,
                                    helpful = view.helpful,
                                    sections = view.sections,
                                    recommendationReason = view.recommendationReason,
                                )
                            } else {
                                slot(AiFeedbackState.EXPIRED)
                            }
                        }

                        FeedbackView.ConsentOff -> {
                            polling?.cancel()
                            slot(AiFeedbackState.CONSENT_OFF)
                        }

                        else -> {
                            slot(if (view.hidesSlot()) AiFeedbackState.HIDDEN else AiFeedbackState.EXPIRED)
                        }
                    }
                }.distinctUntilChanged().collect { send(it) }
            }

        private fun slot(state: AiFeedbackState) = AiFeedbackSlot(state, emptyList(), null)

        private fun FeedbackView.hidesSlot() =
            this == FeedbackView.ConsentOff || (this is FeedbackView.Empty && reason == FeedbackEmptyReason.NOT_APPLICABLE)

        private companion object {
            // 2026-10-30 8초에서 늘렸다. 생성 지연 4.9~7.0초에 run 반영 약 1.8초를 더하면 8초를 넘는다(spec Clarifications).
            val RESULT_DISPLAY_LIMIT: Duration = Duration.ofSeconds(15)
        }
    }
