package com.learnrun.core.domain.report.slot

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.model.run.IntervalSummary
import com.learnrun.core.domain.port.ReportSections

// 009 결과 화면 자리 모델(contracts/screen-slots.md 1.0.0). 다른 스펙은 이 모델만 넘기고 배치·순서는 009가 정한다.
// 008·010·012 코드가 아직 없어 계약에 적힌 모양 그대로 여기에 둔다. 각 스펙이 들어오면 자기 모델로 바꾸고 이 파일의 해당 타입을 지운다.

/** 다른 스펙이 내용을 채우는 자리. */
enum class ResultSlot {
    INTERVAL,
    FATIGUE,
    AI_FEEDBACK,
    XP,
}

/** 자리 모델 표지. 결과 화면과 011 상세가 같은 모델을 그린다. */
interface SlotModel

/**
 * 007 인터벌 결과(`INTERVAL`). 판정 줄은 [passed]와 [fastAverageAchievement](내림 정수 %)만 쓰고, 구간별 값은 이 자리에서만 보인다.
 * 007 화면(`IntervalResultSection`)이 그대로 그릴 수 있게 저장된 [intervals]·[summary]도 같이 둔다.
 */
data class IntervalSectionModel(
    val segments: List<IntervalBar>,
    val fastAverageAchievement: Double?,
    val recoveryAverageAchievement: Double?,
    val passed: Boolean?,
    val adjustments: List<String>,
    val intervals: List<Interval>,
    val summary: IntervalSummary,
) : SlotModel

/** 인터벌 구간 하나. [achievement]는 0~1 달성률이다. */
data class IntervalBar(
    val index: Int,
    val kind: IntervalKind,
    val achievement: Double?,
    val excluded: Boolean,
)

/** 010 AI 한 줄 피드백 자리 상태. CONSENT_OFF는 설정 안내이며 HIDDEN·EXPIRED는 블록을 그리지 않는다. */
enum class AiFeedbackState {
    HIDDEN,
    CONSENT_OFF,
    WAITING,
    READY,
    EXPIRED,
}

/** 010 AI 피드백(`AI_FEEDBACK`). 018 세 칸 결과면 [sections]가 있고 [sentences]는 비어 있다. */
data class AiFeedbackSlot(
    val state: AiFeedbackState,
    val sentences: List<String>,
    val feedbackId: Id?,
    val helpful: Boolean = false,
    val sections: ReportSections? = null,
) : SlotModel {
    companion object {
        val HIDDEN = AiFeedbackSlot(AiFeedbackState.HIDDEN, emptyList(), null)
    }
}

/** 012 XP 적립(`XP`). 적립이 있을 때만 판정 줄 오른쪽에 "+N XP". */
data class XpBadge(
    val amount: Int,
) : SlotModel
