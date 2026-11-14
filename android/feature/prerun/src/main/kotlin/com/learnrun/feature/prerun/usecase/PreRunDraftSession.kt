package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.prerun.PainArea
import com.learnrun.core.domain.prerun.PreRunConfig
import com.learnrun.core.domain.prerun.PreRunDraftRepository
import com.learnrun.core.domain.prerun.PreRunValidator
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.PreRunMode
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.feature.prerun.PreRunEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 한 화면의 초안 명령을 직렬화하고, Room 저장에 성공한 값만 화면에 게시한다. */
class PreRunDraftSession(
    private val owner: Id,
    private val entry: PreRunEntry,
    private val repository: PreRunDraftRepository,
    private val clock: Clock,
    private val ids: IdGenerator,
) {
    private val mutex = Mutex()
    private val mutableDraft = MutableStateFlow<PreRunDraft?>(null)
    val draft = mutableDraft.asStateFlow()

    suspend fun open(): DomainResult<Unit> =
        mutex.withLock {
            val stored =
                when (val result = repository.get()) {
                    is DomainResult.Failure -> return@withLock result
                    is DomainResult.Success -> result.value
                }
            if (stored != null && stored.userId != owner) return@withLock validationFailure(ValidationCodes.MISMATCH, "userId")
            val type = (entry as? PreRunEntry.Assessment)?.type
            val mode = if (type == null) PreRunMode.STAGE else PreRunMode.ASSESSMENT
            val kept =
                stored?.takeIf { it.mode == mode && it.assessmentType == type } ?: PreRunDraft(
                    userId = owner,
                    draftId = ids.newId(),
                    mode = mode,
                    assessmentType = type,
                    selectionKind = null,
                    selectionLowerStage = null,
                    pain = null,
                    painAreas = emptySet(),
                    fatigue = null,
                    checkInCompletedAt = null,
                    runMode = null,
                    phonePosition = null,
                    painNoticeShownAt = null,
                    windNoticeShownAt = null,
                    gpsJumpNoticeShownAt = null,
                    createdAt = clock.now(),
                    updatedAt = clock.now(),
                )
            store(withEntrySelection(kept))
        }

    /**
     * 스테이지와 기록 도전은 홈에서만 고르므로(004 FR-019·FR-028, 2026-11-06) 초안의 선택은 들어올 때 진입 경로 값으로 맞춘다.
     * 도전 단계·지난 단계 없이 들어오면 초안에 남은 선택을 지워 현재 스테이지 기록 유지(기본 선택)로 연다. 체크인 답은 그대로 둔다.
     */
    private fun withEntrySelection(draft: PreRunDraft): PreRunDraft {
        val stage = entry as? PreRunEntry.Stage ?: return draft
        return when {
            stage.challengeTarget != null -> {
                draft.copy(selectionKind = RunKind.CHALLENGE, selectionLowerStage = null, selectionChallengeTarget = stage.challengeTarget)
            }

            stage.lowerStage != null -> {
                draft.copy(selectionKind = RunKind.MAINTENANCE, selectionLowerStage = stage.lowerStage, selectionChallengeTarget = null)
            }

            // 홈의 현재 스테이지 시트는 기록 유지를 고른 것이다. 오늘 기본 선택이 도전이어도 기록 유지로 연다(S15P31E104-594).
            stage.currentMaintenance -> {
                draft.copy(selectionKind = RunKind.MAINTENANCE, selectionLowerStage = null, selectionChallengeTarget = null)
            }

            else -> {
                draft.copy(selectionKind = null, selectionLowerStage = null, selectionChallengeTarget = null)
            }
        }
    }

    suspend fun select(selection: RunSelection?): DomainResult<Unit> =
        edit { old ->
            old.copy(
                selectionKind = selection?.kind?.name?.let(RunKind::valueOf),
                selectionLowerStage = (selection?.stage as? StageSelection.Lower)?.stageNumber,
                selectionChallengeTarget = selection?.challengeTargetStage?.takeIf { selection.kind == RunSlotKind.CHALLENGE },
            )
        }

    /** 계획 갱신 중 새로 선택한 값은 지우지 않는다. 비교와 저장을 같은 잠금 안에서 수행한다. */
    suspend fun clearInvalidSelection(expected: RunSelection): DomainResult<Unit> =
        edit { old ->
            val lowerStage = (expected.stage as? StageSelection.Lower)?.stageNumber
            val target = expected.challengeTargetStage?.takeIf { expected.kind == RunSlotKind.CHALLENGE }
            if (old.selectionKind?.name == expected.kind.name && old.selectionLowerStage == lowerStage &&
                old.selectionChallengeTarget == target
            ) {
                old.copy(selectionKind = null, selectionLowerStage = null, selectionChallengeTarget = null)
            } else {
                old
            }
        }

    suspend fun pain(value: Boolean): DomainResult<Unit> =
        checkInEdit {
            it.copy(pain = value, painAreas = if (value) it.painAreas else emptySet())
        }

    suspend fun runMode(value: RunMode): DomainResult<Unit> =
        edit { it.copy(runMode = value, phonePosition = if (value == RunMode.PHONE) it.phonePosition else null) }

    suspend fun phonePosition(value: PhonePosition): DomainResult<Unit> = edit { it.copy(runMode = RunMode.PHONE, phonePosition = value) }

    suspend fun fatigue(value: Int): DomainResult<Unit> {
        if (value !in 1..5) return validationFailure(ValidationCodes.OUT_OF_RANGE, "fatigue")
        return checkInEdit { it.copy(fatigue = value) }
    }

    suspend fun toggleArea(area: PainArea): DomainResult<Unit> =
        checkInEdit {
            it.copy(
                painAreas =
                    if (it.pain != true) {
                        emptySet()
                    } else if (area in it.painAreas) {
                        it.painAreas - area
                    } else {
                        it.painAreas + area
                    },
            )
        }

    suspend fun confirm(): DomainResult<Boolean> =
        mutex.withLock {
            val current = mutableDraft.value ?: return@withLock validationFailure(ValidationCodes.REQUIRED, "draft")
            resetExpiredCheckIn(current)?.let { return@withLock it }
            when (val result = SaveCheckIn(clock)(current)) {
                is DomainResult.Failure -> {
                    result
                }

                is DomainResult.Success -> {
                    when (val saved = store(result.value.draft)) {
                        is DomainResult.Failure -> saved
                        is DomainResult.Success -> DomainResult.Success(result.value.showPainNotice)
                    }
                }
            }
        }

    /** 이 초안에서 강풍 안내를 처음 띄울 때만 true다. 보인 시각을 남겨 재요청·재진입 뒤에도 다시 띄우지 않는다(FR-024). */
    suspend fun markWindNotice(): DomainResult<Boolean> =
        mutex.withLock {
            val current = mutableDraft.value ?: return@withLock validationFailure(ValidationCodes.REQUIRED, "draft")
            if (current.windNoticeShownAt != null) return@withLock DomainResult.Success(false)
            when (val saved = store(current.copy(windNoticeShownAt = clock.now(), updatedAt = clock.now()))) {
                is DomainResult.Failure -> saved
                is DomainResult.Success -> DomainResult.Success(true)
            }
        }

    suspend fun leave(): DomainResult<Unit> =
        mutex.withLock {
            val result = repository.discardOnExit()
            if (result is DomainResult.Success) mutableDraft.value = null
            result
        }

    /** 저장 성공 후에만 안내를 노출한다. 같은 draft의 재진입·GPS 재탐색에서는 다시 노출하지 않는다. */
    suspend fun markGpsJumpNotice(): DomainResult<Boolean> =
        mutex.withLock {
            val current = mutableDraft.value ?: return@withLock validationFailure(ValidationCodes.REQUIRED, "draft")
            if (current.gpsJumpNoticeShownAt != null) return@withLock DomainResult.Success(false)
            when (val saved = store(current.copy(gpsJumpNoticeShownAt = clock.now(), updatedAt = clock.now()))) {
                is DomainResult.Failure -> saved
                is DomainResult.Success -> DomainResult.Success(true)
            }
        }

    /** 시작 요청 조립과 소비가 끝날 때까지 입력 변경·이탈 정리가 같은 초안을 바꾸지 못하게 한다. */
    suspend fun <T> useDraft(action: suspend (PreRunDraft) -> DomainResult<T>): DomainResult<T> =
        mutex.withLock {
            val current = mutableDraft.value ?: return@withLock validationFailure(ValidationCodes.REQUIRED, "draft")
            resetExpiredCheckIn(current)?.let { return@withLock it }
            val result = action(current)
            // 저장소 조회 시점에 만료될 수 있다. 성공한 출발은 다시 초기화하지 않는다.
            if (result is DomainResult.Failure) resetExpiredCheckIn(current)?.let { return@withLock it }
            result
        }

    /** 화면을 계속 열어 둬도 오래된 답은 버린다. 선택은 유지하고 새 준비를 저장한 뒤에만 화면에 반영한다. */
    private suspend fun resetExpiredCheckIn(current: PreRunDraft): DomainResult.Failure? {
        val completedAt = current.checkInCompletedAt ?: return null
        if (!completedAt.plusMillis(PreRunConfig.DRAFT_RETENTION_MS).isBefore(clock.now())) return null
        val now = clock.now()
        val fresh =
            current.copy(
                draftId = ids.newId(),
                pain = null,
                painAreas = emptySet(),
                fatigue = null,
                checkInCompletedAt = null,
                painNoticeShownAt = null,
                windNoticeShownAt = null,
                gpsJumpNoticeShownAt = null,
                createdAt = now,
                updatedAt = now,
            )
        return when (val result = store(fresh)) {
            is DomainResult.Failure -> result
            is DomainResult.Success -> validationFailure(PreRunValidator.CHECK_IN_EXPIRED, "checkIn")
        }
    }

    // 체크인 완료는 [confirm]에서만 기록한다. 그래야 통증 안내(FR-007)를 거치지 않고 시작할 수 없다.
    // 화면은 두 답이 모두 차면 confirm을 자동으로 부르고, "다음"은 같은 확인을 직접 부른다.
    // 답을 고치면 완료를 지워 다시 확인하게 하고, 안내는 painNoticeShownAt으로 초안당 한 번만 띄운다.
    private suspend fun checkInEdit(change: (PreRunDraft) -> PreRunDraft): DomainResult<Unit> =
        edit { old ->
            if (old.mode != PreRunMode.STAGE) {
                old
            } else {
                val next = change(old)
                if (next == old) old else next.copy(checkInCompletedAt = null)
            }
        }

    private suspend fun edit(change: (PreRunDraft) -> PreRunDraft): DomainResult<Unit> =
        mutex.withLock {
            val current = mutableDraft.value ?: return@withLock validationFailure(ValidationCodes.REQUIRED, "draft")
            store(change(current).copy(updatedAt = clock.now()))
        }

    private suspend fun store(next: PreRunDraft): DomainResult<Unit> =
        when (val result = repository.save(next)) {
            is DomainResult.Failure -> {
                result
            }

            is DomainResult.Success -> {
                mutableDraft.value = next
                result
            }
        }
}
