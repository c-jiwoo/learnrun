package com.learnrun.feature.report.card

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.report.card.CardContent
import com.learnrun.feature.report.navigation.ReportRoutes
import com.learnrun.feature.report.usecase.ComparisonPhrase
import com.learnrun.feature.report.usecase.DistanceMilestoneRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 카드 화면 안내 문구. */
enum class CardMessage {
    // 카메라·사진 선택기를 열 수 없다(US5-5). 자동 카드만 만든다.
    PICKER_UNAVAILABLE,

    // 고른 사진을 읽지 못했다. 자동 카드만 만든다.
    PHOTO_FAILED,

    // 카드를 저장하지 못했거나 공유 시트를 열지 못했다. 다시 누르면 된다.
    SHARE_FAILED,
}

/**
 * 카드 화면 상태. 공유 버튼으로 [editorOpen]을 켜거나 [photoUri]가 있으면 카드 화면을 연다. [comparison]이 없으면 "비교 문구 넣기"를 숨긴다.
 * [content]는 비교 문구를 켰으면 그 문구까지 넣은 값이다.
 */
data class RecordCardUiState(
    val photoUri: String? = null,
    val content: CardContent? = null,
    val comparison: ComparisonPhrase? = null,
    val comparisonOn: Boolean = false,
    val sharing: Boolean = false,
    val message: CardMessage? = null,
    val editorOpen: Boolean = false,
) {
    val editing: Boolean get() = editorOpen || photoUri != null
}

/** 카드를 저장했다. 화면이 [imagePath]로 공유 시트를 열고 결과를 알려 준다. */
data class ShareRequest(
    val cardId: Id,
    val imagePath: String,
)

/**
 * "오늘의 한 장" 사진 카드(T073·T074, US5). 결과 화면과 같은 nav 항목에서 쓰고 runId도 같은 인자에서 읽는다.
 * 011 기록 상세도 같은 인자 이름(`runId`)을 쓰므로 상세 nav 항목에서 만들면 그 기록의 카드가 된다(2026-11-06).
 * 탭 수는 "오늘의 한 장" → 사진 선택 → 공유 3번이다(SC-008). 선택기를 취소하면 아무것도 하지 않아 자동 카드만 남는다.
 * 비교 문구는 카드를 만들 때의 011 누적 거리로 고른 첫 문구를 고정해 저장한다(011 contracts "이정표·비교 문구 규칙").
 */
@HiltViewModel
class RecordCardViewModel
    @Inject
    constructor(
        private val savedStateHandle: SavedStateHandle,
        private val maker: RecordCardMaker,
        private val milestones: DistanceMilestoneRepository,
    ) : ViewModel() {
        private val runId: RunId? =
            savedStateHandle.get<String>(ReportRoutes.RUN_ID)?.let { Id.parse(it, ReportRoutes.RUN_ID).getOrNull() }

        private val state =
            MutableStateFlow(
                RecordCardUiState(
                    photoUri = savedStateHandle[KEY_PHOTO],
                    comparisonOn = savedStateHandle[KEY_COMPARISON] ?: false,
                    editorOpen = savedStateHandle[KEY_EDITOR] ?: false,
                ),
            )
        val uiState: StateFlow<RecordCardUiState> = state.asStateFlow()

        private val shareChannel = Channel<ShareRequest>(Channel.BUFFERED)
        val shareRequests: Flow<ShareRequest> = shareChannel.receiveAsFlow()

        /** 결과 화면 밖에서 자동 카드 미리보기에 얹을 값. 결과 화면은 `ResultUiState.Ready.card`를 쓰므로 구독하지 않는다. */
        val autoContent: StateFlow<CardContent?> by lazy {
            val id = runId ?: return@lazy MutableStateFlow<CardContent?>(null)
            maker.observeContent(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)
        }

        init {
            if (state.value.editing) load()
        }

        /** 사진 선택기 결과. null이면 취소라 자동 카드만 남는다. */
        fun onPhotoPicked(uri: String?) {
            if (uri == null || runId == null) return
            savedStateHandle[KEY_PHOTO] = uri
            savedStateHandle[KEY_COMPARISON] = false
            state.update { it.copy(photoUri = uri, comparisonOn = false, message = null) }
            load()
        }

        /** 공유는 사진 촬영 없이 카드 편집 화면부터 연다. */
        fun openEditor() {
            if (runId == null) return
            savedStateHandle[KEY_EDITOR] = true
            state.update { it.copy(editorOpen = true, message = null) }
            load()
        }

        fun onPickerUnavailable() = closeWith(CardMessage.PICKER_UNAVAILABLE)

        fun onPhotoFailed() = closeWith(CardMessage.PHOTO_FAILED)

        /** "비교 문구 넣기"를 켜고 끈다. */
        fun toggleComparison() {
            val on = !state.value.comparisonOn
            savedStateHandle[KEY_COMPARISON] = on
            state.update { it.copy(comparisonOn = on, content = it.content?.withComparison(on, it.comparison)) }
        }

        /** 카드 화면을 닫고 결과 화면으로 돌아간다. 사진 카드를 만들지 않았으면 자동 카드만 남는다. */
        fun closeEditor() = closeWith(null)

        /** 미리보기를 사진 카드로 저장하고 공유 시트를 열게 한다. [photo]는 앨범 칸에 쓸 사진만 담은 이미지다. 저장 중에 다시 누르면 무시한다. */
        fun share(
            image: CardImage,
            photo: CardPhoto? = null,
        ) {
            val id = runId ?: return
            val current = state.value
            if (current.sharing || !current.editing) return
            state.update { it.copy(sharing = true, message = null) }
            viewModelScope.launch {
                val text = current.comparison?.displayValue?.takeIf { current.comparisonOn }
                val result =
                    if (current.photoUri == null) maker.saveAutoForShare(id, text, image) else maker.savePhoto(id, text, image, photo)
                when (val saved = result) {
                    is DomainResult.Success -> shareChannel.send(ShareRequest(saved.value.id, saved.value.imagePath))
                    is DomainResult.Failure -> state.update { it.copy(sharing = false, message = CardMessage.SHARE_FAILED) }
                }
            }
        }

        /** 공유 시트를 열었다. 공유 시각을 남긴다. */
        fun onShareOpened(cardId: Id) {
            state.update { it.copy(sharing = false) }
            viewModelScope.launch { maker.markShared(cardId) }
        }

        fun onShareFailed() {
            state.update { it.copy(sharing = false, message = CardMessage.SHARE_FAILED) }
        }

        private fun load() {
            val id = runId ?: return
            viewModelScope.launch {
                val total = milestones.observeCumulative().first().totalMeters
                val phrase = milestones.phrasesFor(total, previousFirstKey = null).firstOrNull()
                val base = maker.content(id, comparisonText = null)
                state.update { it.copy(comparison = phrase, content = base?.withComparison(it.comparisonOn, phrase)) }
            }
        }

        private fun closeWith(message: CardMessage?) {
            savedStateHandle[KEY_PHOTO] = null
            savedStateHandle[KEY_EDITOR] = false
            savedStateHandle[KEY_COMPARISON] = false
            state.value = RecordCardUiState(message = message)
        }

        private fun CardContent.withComparison(
            on: Boolean,
            phrase: ComparisonPhrase?,
        ): CardContent = copy(comparisonText = phrase?.displayValue?.takeIf { on })

        private companion object {
            const val KEY_PHOTO = "report_card_photo"
            const val KEY_EDITOR = "report_card_editor"
            const val KEY_COMPARISON = "report_card_comparison"
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
