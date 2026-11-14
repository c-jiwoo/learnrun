package com.learnrun.feature.records.weight

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.records.ManualWeightInput
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.records.WeeklySummary
import com.learnrun.core.domain.records.WeightComparisonState
import com.learnrun.core.domain.records.WeightEntryPoint
import com.learnrun.core.domain.records.WeightPaceNoticeCandidate
import com.learnrun.core.domain.records.WeightPaceNoticeRepository
import com.learnrun.core.domain.records.WeightRecordRepository
import com.learnrun.core.domain.records.WeightTrend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

enum class WeightInputError { DATE, TIME, RANGE, FUTURE, SAVE }

data class WeightInputState(
    val date: String,
    val time: String,
    val zone: ZoneId,
    val kg: String = "",
    // 날짜 휠의 마지막 날(미래 날짜를 고르지 않게 한다). 열 때의 기기 날짜다.
    val today: LocalDate = LocalDate.parse(date),
    val dateError: WeightInputError? = null,
    val timeError: WeightInputError? = null,
    val kgError: WeightInputError? = null,
    val saveError: WeightInputError? = null,
    val saving: Boolean = false,
)

data class WeightState(
    val summary: WeeklySummary? = null,
    val trend: WeightTrend? = null,
    val summaryFailed: Boolean = false,
    val trendFailed: Boolean = false,
    val expanded: Boolean = false,
    val visible: Boolean = false,
    val notice: WeightPaceNoticeCandidate? = null,
    val noticeFailed: Boolean = false,
    val input: WeightInputState? = null,
)

class WeightViewModel(
    private val records: RecordsReadRepository,
    private val weights: WeightRecordRepository,
    private val notices: WeightPaceNoticeRepository,
    private val clock: Clock,
) : ViewModel() {
    private val mutableState = MutableStateFlow(WeightState())
    val state = mutableState.asStateFlow()
    private var summaryJob: Job? = null
    private var trendJob: Job? = null
    private var preparing = false
    private val attemptedWeeks = mutableSetOf<LocalDate>()
    private var acknowledging = false
    private val acknowledged = mutableSetOf<WeightPaceNoticeCandidate>()

    init {
        retry()
    }

    fun retry() {
        summaryJob?.cancel()
        trendJob?.cancel()
        mutableState.update { it.copy(summaryFailed = false, trendFailed = false) }
        summaryJob =
            viewModelScope.launch {
                try {
                    records.observeWeeklySummary().collect { summary -> mutableState.update { it.copy(summary = summary) } }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    mutableState.update { it.copy(summaryFailed = true) }
                }
            }
        trendJob =
            viewModelScope.launch {
                try {
                    records.observeWeightTrend().collect { trend ->
                        mutableState.update {
                            val candidate = it.notice
                            val notice =
                                candidate?.takeIf { notice ->
                                    notice.weekStart == currentWeek() &&
                                        (notice in acknowledged || notice.comparison == trend.weeklyComparison)
                                }
                            if (candidate != null && notice == null) attemptedWeeks.remove(candidate.weekStart)
                            it.copy(trend = trend, notice = notice)
                        }
                        maybePrepareNotice()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    mutableState.update { it.copy(trendFailed = true) }
                }
            }
    }

    fun toggleExpanded() {
        mutableState.update { it.copy(expanded = !it.expanded) }
        maybePrepareNotice()
    }

    fun setVisible(visible: Boolean) {
        mutableState.update {
            it.copy(visible = visible, notice = it.notice?.takeIf { candidate -> candidate.weekStart == currentWeek() })
        }
        maybePrepareNotice()
    }

    fun noticeVisible(candidate: WeightPaceNoticeCandidate) {
        val current = state.value
        if (!current.visible || !current.expanded || current.notice != candidate ||
            candidate.weekStart != currentWeek() || acknowledging || candidate in acknowledged
        ) {
            return
        }
        acknowledging = true
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                // 표시 뒤의 짧은 저장만 완료한다. 준비 작업은 취소 가능하다.
                val result = withContext(NonCancellable) { notices.markShown(candidate) }
                if (result is DomainResult.Success) acknowledged += candidate
                mutableState.update { it.copy(noticeFailed = result is DomainResult.Failure) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.update { it.copy(noticeFailed = true) }
            } finally {
                acknowledging = false
            }
        }
    }

    fun dismissNotice() {
        mutableState.update { it.copy(notice = null) }
    }

    fun retryNotice() {
        attemptedWeeks.remove(currentWeek())
        mutableState.update { it.copy(noticeFailed = false) }
        state.value.notice?.let(::noticeVisible) ?: maybePrepareNotice()
    }

    private fun currentWeek() =
        clock
            .now()
            .atZone(clock.zoneId())
            .toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    private fun maybePrepareNotice() {
        val current = state.value
        val trend = current.trend ?: return
        val week = currentWeek()
        if (!current.visible || !current.expanded || current.trendFailed || preparing || current.notice != null ||
            trend.noticeAlreadyShown || trend.weeklyComparison.state != WeightComparisonState.TOO_FAST || week in attemptedWeeks
        ) {
            return
        }
        preparing = true
        attemptedWeeks += week
        viewModelScope.launch {
            try {
                when (val result = notices.prepareNotice()) {
                    is DomainResult.Success -> {
                        mutableState.update {
                            val candidate =
                                result.value?.takeIf { candidate ->
                                    candidate.weekStart == currentWeek() && candidate.comparison == it.trend?.weeklyComparison
                                }
                            if (candidate == null) attemptedWeeks.remove(week)
                            it.copy(notice = candidate, noticeFailed = false)
                        }
                    }

                    is DomainResult.Failure -> {
                        mutableState.update { it.copy(noticeFailed = true) }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.update { it.copy(noticeFailed = true) }
            } finally {
                preparing = false
            }
        }
    }

    fun openInput() {
        if (state.value.input != null) return
        val now = clock.now().atZone(clock.zoneId())
        mutableState.update {
            it.copy(input = WeightInputState(now.toLocalDate().toString(), now.format(DateTimeFormatter.ofPattern("HH:mm")), now.zone))
        }
    }

    fun closeInput() {
        if (state.value.input?.saving != true) mutableState.update { it.copy(input = null) }
    }

    fun editDate(value: String) = edit { it.copy(date = value, dateError = null) }

    fun editTime(value: String) = edit { it.copy(time = value, timeError = null) }

    fun editKg(value: String) = edit { it.copy(kg = value, kgError = null) }

    private fun edit(change: (WeightInputState) -> WeightInputState) {
        mutableState.update { current ->
            val input = current.input
            if (input == null || input.saving) current else current.copy(input = change(input).copy(saveError = null))
        }
    }

    fun save() {
        val input = state.value.input?.takeUnless { it.saving } ?: return
        val date = runCatching { LocalDate.parse(input.date) }.getOrNull()
        val time =
            runCatching {
                LocalTime.parse(input.time, DateTimeFormatter.ofPattern("HH:mm").withResolverStyle(java.time.format.ResolverStyle.STRICT))
            }.getOrNull()
        val kg = input.kg.trim().toDoubleOrNull()
        val validKg = kg != null && kg.isFinite() && kg in 30.0..200.0 && BigDecimal.valueOf(kg).stripTrailingZeros().scale() <= 1
        val local = if (date != null && time != null) LocalDateTime.of(date, time) else null
        val offset =
            local?.let {
                input.zone.rules
                    .getValidOffsets(it)
                    .firstOrNull()
            }
        val measuredAt = if (offset != null) local?.toInstant(offset) else null
        val future = measuredAt?.isAfter(clock.now().plusSeconds(300)) == true
        val checked =
            input.copy(
                dateError = if (date == null) WeightInputError.DATE else null,
                timeError =
                    when {
                        time == null || (local != null && offset == null) -> WeightInputError.TIME
                        future -> WeightInputError.FUTURE
                        else -> null
                    },
                kgError = if (!validKg) WeightInputError.RANGE else null,
                saveError = null,
            )
        if (checked.dateError != null || checked.timeError != null || checked.kgError != null || measuredAt == null) {
            mutableState.update { it.copy(input = checked) }
            return
        }
        mutableState.update { it.copy(input = checked.copy(saving = true)) }
        viewModelScope.launch {
            try {
                when (
                    val result =
                        weights.addManual(
                            ManualWeightInput(measuredAt, input.zone, checkNotNull(kg)),
                            WeightEntryPoint.RECORDS,
                        )
                ) {
                    is DomainResult.Success -> {
                        mutableState.update { it.copy(input = null) }
                    }

                    is DomainResult.Failure -> {
                        val error = result.error
                        mutableState.update {
                            it.copy(
                                input =
                                    checked.copy(
                                        kgError =
                                            if (error is DomainError.Validation &&
                                                error.field == "weightKg"
                                            ) {
                                                WeightInputError.RANGE
                                            } else {
                                                null
                                            },
                                        timeError =
                                            if (error is DomainError.Validation &&
                                                error.field == "measuredAt"
                                            ) {
                                                WeightInputError.FUTURE
                                            } else {
                                                null
                                            },
                                        saveError =
                                            if (error is DomainError.Validation &&
                                                error.field in setOf("weightKg", "measuredAt")
                                            ) {
                                                null
                                            } else {
                                                WeightInputError.SAVE
                                            },
                                    ),
                            )
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.update { it.copy(input = checked.copy(saveError = WeightInputError.SAVE)) }
            }
        }
    }
}
