package com.learnrun.feature.feedback

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackRepository
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.report.slot.AiFeedbackSlot
import com.learnrun.core.domain.report.slot.AiFeedbackSource
import com.learnrun.core.domain.report.slot.AiFeedbackState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Duration
import javax.inject.Inject

/**
 * 009 결과 화면 AI 자리(T034). 자리가 처음 들어온 시각(`resultOpenedAt`)부터 8초 안에 받은 문장만 띄우고, 8초가 지나면 접는다(spec FR-014·FR-016).
 * 다시 열면 이미 띄운 run만 문장을 보여 준다. polling과 8초 타이머는 화면이 이 flow를 모으는 동안만 돈다. 화면은 009 `AiFeedbackSlotSection`이 그린다.
 */
class FeedbackAiSource
    @Inject
    constructor(
        private val repository: FeedbackRepository,
        private val clock: Clock,
    ) : AiFeedbackSource {
        override fun observe(runId: RunId): Flow<AiFeedbackSlot> =
            channelFlow {
                val first = repository.observe(runId).first()
                // 미동의 run은 안내만 보이고 반응·polling은 만들지 않는다. 무효 측정은 자리 자체가 없다.
                if (first.hidesSlot()) {
                    send(if (first == FeedbackView.ConsentOff) slot(AiFeedbackState.CONSENT_OFF) else AiFeedbackSlot.HIDDEN)
                    return@channelFlow
                }
                val deadline = repository.markResultOpened(runId, clock.now()).plus(RESULT_DISPLAY_LIMIT)
                val remaining = Duration.between(clock.now(), deadline)
                val expired = MutableStateFlow(!remaining.isPositive)
                if (!expired.value) {
                    val polling = if (first == FeedbackView.Waiting) repository.startResultPolling(runId, deadline, this) else null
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
                                AiFeedbackSlot(AiFeedbackState.READY, view.sentences, runId)
                            } else {
                                slot(AiFeedbackState.EXPIRED)
                            }
                        }

                        FeedbackView.ConsentOff -> {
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
            val RESULT_DISPLAY_LIMIT: Duration = Duration.ofSeconds(8)
        }
    }
