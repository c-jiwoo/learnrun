package com.learnrun.feature.records.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunSecondaryButton
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.records.RecordDetail
import com.learnrun.core.domain.records.RecordXpReason
import com.learnrun.core.domain.records.TargetDistanceState
import com.learnrun.core.domain.report.judge.InRangeRatioCalculator
import com.learnrun.feature.records.assessmentText
import com.learnrun.feature.records.distanceText
import com.learnrun.feature.records.durationText
import com.learnrun.feature.records.goalText
import com.learnrun.feature.records.judgementText
import com.learnrun.feature.records.kindText
import com.learnrun.feature.records.list.RecordBadge
import com.learnrun.feature.records.list.RecordsMessage
import com.learnrun.feature.records.paceText
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun RecordDetailRoute(
    viewModel: RecordDetailViewModel,
    onBack: () -> Unit,
    onOpenGraph: (Id) -> Unit,
    onContinueAssessment: (Id) -> Unit,
    assessmentExertion: Int? = null,
) {
    DisposableEffect(viewModel) {
        viewModel.reload()
        onDispose { viewModel.stopObserving() }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    RecordDetailScreen(
        state,
        onBack,
        onOpenGraph,
        onContinueAssessment,
        viewModel::savePerceivedExertion,
        viewModel::reload,
        assessmentExertion,
    )
}

@Composable
fun RecordDetailScreen(
    state: RecordDetailState,
    onBack: () -> Unit,
    onOpenGraph: (Id) -> Unit,
    onContinueAssessment: (Id) -> Unit,
    onSavePerceivedExertion: (Int) -> Unit,
    onRetry: () -> Unit,
    assessmentExertion: Int? = null,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(LearnRunTheme.colors.screen)
                .verticalScroll(rememberScrollState())
                .padding(LearnRunTheme.spacing.screenHorizontal)
                .testTag("record_detail"),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.section),
    ) {
        LearnRunTextButton("뒤로", onBack)
        Text("달리기 기록", style = LearnRunTheme.typography.headline, color = LearnRunTheme.colors.textPrimary)
        when {
            state.loading -> {
                RecordsMessage("기록을 불러오고 있어요")
            }

            state.failed -> {
                RecordsMessage("기록을 불러오지 못했어요")
                LearnRunSecondaryButton("다시 시도", onRetry)
            }

            state.detail == null -> {
                RecordsMessage("기록을 찾을 수 없어요")
            }

            else -> {
                DetailContent(state.detail, state.saving, onOpenGraph, onContinueAssessment, onSavePerceivedExertion, assessmentExertion)
            }
        }
        state.message?.let {
            RecordsMessage(it)
            if (it.startsWith("열람 표시")) LearnRunTextButton("열람 표시 다시 시도", onRetry)
        }
    }
}

@Composable
private fun DetailContent(
    detail: RecordDetail,
    saving: Boolean,
    onOpenGraph: (Id) -> Unit,
    onContinueAssessment: (Id) -> Unit,
    onSavePerceivedExertion: (Int) -> Unit,
    assessmentExertion: Int?,
) {
    val assessment = detail.assessment
    val report = detail.report
    LearnRunCard {
        RecordsMessage("${detail.startConditions.localDate} · ${kindText(detail.kind)}")
        if (detail.notUploaded) RecordBadge("아직 올라가지 않음")
        RecordsMessage(
            "당시 현재 ${stageText(detail.startConditions.currentStageNumber)} · 선택 ${stageText(detail.startConditions.selectedStageNumber)}",
        )
        detail.startConditions.challengeStageNumber?.let { RecordsMessage("도전 대상 ${stageText(it)}") }
        RecordsMessage("시작 목표 ${goalText(detail.goalSnapshot.goal)}")
        detail.startConditions.challengeGoal?.let { RecordsMessage("도전 목표 ${goalText(it)}") }
        detail.startConditions.targetPace?.let { RecordsMessage("목표 페이스 ${paceText(it.fastSecPerKm)} ~ ${paceText(it.slowSecPerKm)}") }
        detail.assessment?.let { RecordsMessage(assessmentText(it)) }
    }
    LearnRunCard {
        MetricRow("거리" to distanceText(detail.distanceMeters), "총 시간" to durationText(detail.elapsedMs))
        MetricRow("이동 시간" to durationText(detail.movingMs), "평균 페이스" to paceText(detail.averagePaceSecPerKm))
        MetricRow(
            "걸음 수" to (detail.stepCount?.let { "${it}걸음" } ?: "측정 안 됨"),
            "케이던스" to (detail.cadence?.avgSpm?.let { "${it.roundToInt()} SPM" } ?: "측정 안 됨"),
        )
        RecordsMessage("칼로리 추정 ${detail.calories.kcal?.let { String.format(Locale.KOREA, "%.1f kcal", it) } ?: "측정 안 됨"}")
        RecordsMessage(if (detail.calories.weightSource == WeightSource.DEFAULT) "시작 당시 기본 체중 사용" else "시작 당시 프로필 체중 사용")
    }
    LearnRunCard {
        SectionTitle("1km 구간별 페이스")
        if (detail.splits.isEmpty()) RecordsMessage("측정 안 됨")
        detail.splits.forEach { split ->
            RecordsMessage("${split.index + 1}구간 · ${distanceText(split.distanceMeters)} · ${paceText(split.paceSecPerKm)}")
        }
        LearnRunSecondaryButton("그래프 보기", { onOpenGraph(detail.runId) }, Modifier.testTag("record_open_graph"))
    }
    LearnRunCard {
        RecordsMessage(
            "목표 페이스로 달린 시간 ${detail.report?.inRangeTimeRatio?.let { "${InRangeRatioCalculator.displayPercent(it)}%" } ?: "측정 안 됨"}",
        )
        RecordsMessage(judgementText(detail.judgement.status))
        RecordsMessage("저장된 통과 ${detail.report?.passed?.let { if (it) "통과" else "미통과" } ?: "정보 없음"}")
        RecordsMessage(if (detail.judgement.promotionApplied) "승급 반영됨" else "승급 반영 안 됨")
        detail.targetDistance?.let { target ->
            val value =
                when (target) {
                    TargetDistanceState.Calculating -> "계산 중"
                    TargetDistanceState.Incomplete -> "미완주"
                    is TargetDistanceState.Measured -> durationText(target.movingMs)
                }
            RecordsMessage("목표 거리 실측 기록 $value")
        }
        detail.durationAxis?.let { duration ->
            RecordsMessage("전체 이동 ${durationText(duration.movingMs)}")
            RecordsMessage("최대 연속 ${duration.maxContinuousMovingMs?.let(::durationText) ?: "정보 없음"}")
            RecordsMessage("연속 시간 목표 ${duration.durationGoalAchieved?.let { if (it) "달성" else "미달" } ?: "정보 없음"}")
        }
    }
    when {
        detail.kind == RunKind.ASSESSMENT -> {
            if (assessment?.valid == true) {
                RecordsMessage("측정 체감 강도 ${assessmentExertion?.toString() ?: "정보 없음"}")
            }
            if (assessment?.valid == true && assessment.ladderChoice == null) {
                LearnRunSecondaryButton("측정 결과에서 이어 하기", { onContinueAssessment(detail.runId) })
            } else if (assessment == null) {
                LearnRunSecondaryButton("측정 결과 확인", { onContinueAssessment(detail.runId) })
            }
        }

        report != null -> {
            LearnRunCard { PerceivedExertionInput(report.perceivedExertion, saving, onSavePerceivedExertion) }
        }

        else -> {
            RecordsMessage("결과 계산 후 체감 강도를 고를 수 있어요")
        }
    }
    FeedbackContent(detail.feedback)
    LearnRunCard {
        SectionTitle("XP 적립 내역")
        if (detail.xpEntries.isEmpty()) RecordsMessage("적립 내역 정보 없음")
        detail.xpEntries.forEach {
            val reason =
                when (it.reason) {
                    RecordXpReason.MAINTENANCE_COMPLETE -> "기록 유지 완료"
                    RecordXpReason.CHALLENGE_COMPLETE -> "기록 도전 완료"
                    RecordXpReason.CHALLENGE_PASS_BONUS -> "승급 반영 통과 보너스"
                    RecordXpReason.INTERVAL_COMPLETE -> "인터벌 완료"
                    RecordXpReason.ASSESSMENT_COMPLETE -> "측정 완료"
                }
            RecordsMessage("$reason · ${it.amount}XP")
        }
    }
}

@Composable
private fun FeedbackContent(feedback: FeedbackView) {
    if (feedback is FeedbackView.Empty && feedback.reason == FeedbackEmptyReason.HIDDEN) return
    LearnRunCard {
        SectionTitle("AI 피드백")
        when (feedback) {
            is FeedbackView.Ready -> feedback.sentences.forEach { RecordsMessage(it) }
            FeedbackView.Waiting -> RecordsMessage("피드백을 기다리고 있어요")
            FeedbackView.ConsentOff -> RecordsMessage("AI 피드백 동의가 꺼져 있어요")
            is FeedbackView.Empty -> RecordsMessage("생성된 피드백이 없어요")
        }
    }
}

private fun stageText(stage: Int?): String = stage?.let { "${it}단계" } ?: "정보 없음"

@Composable
private fun MetricRow(
    first: Pair<String, String>,
    second: Pair<String, String>,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.lg)) {
        listOf(first, second).forEach { (label, value) ->
            Column(Modifier.weight(1f)) {
                RecordsMessage(label)
                Text(value, style = LearnRunTheme.typography.numberMedium, color = LearnRunTheme.colors.textPrimary)
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
}
