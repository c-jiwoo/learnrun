package com.learnrun.core.domain.coach

import com.learnrun.core.domain.assessment.AssessmentPhrases
import com.learnrun.core.domain.engagement.ReminderPhrases
import com.learnrun.core.domain.fatigue.FatiguePhrases
import com.learnrun.core.domain.friends.FriendPhrases
import com.learnrun.core.domain.interval.IntervalPhrases
import com.learnrun.core.domain.port.PhraseRegistry
import com.learnrun.core.domain.prerun.PreRunPhrases
import com.learnrun.core.domain.report.coaching.ReportPhrases
import com.learnrun.core.domain.tracking.TrackingPhrases

/*
 * 코치 문구 등록 방법 (checkCoachPhrases가 읽는 곳)
 * 1. core:domain에 spec별 PhraseSource를 만든다. 예: domain/tracking/TrackingPhrases.kt의 object TrackingPhrases.
 *    registerTo 안에서 registry.register(phraseKey, text, channel)로 문구를 전부 등록한다.
 *    숫자가 들어가는 문구는 "{distance}km 왔어요"처럼 자리표시자를 둔 원형을 등록한다.
 * 2. 아래 ALL 목록에 그 PhraseSource를 한 줄 더한다. 목록에 없으면 checkCoachPhrases가 검사하지 않는다.
 * phraseKey는 spec 접두어(tracking., pace., fatigue., interval., assessment. 등)를 붙여 전체에서 겹치지 않게 한다.
 */
object CoachPhraseSources {
    val ALL: List<PhraseSource> =
        listOf(
            AssessmentPhrases,
            FatiguePhrases,
            FriendPhrases,
            IntervalPhrases,
            PreRunPhrases,
            ReportPhrases,
            TrackingPhrases,
            ReminderPhrases,
        )

    fun registry(sources: List<PhraseSource> = ALL): PhraseRegistry =
        InMemoryPhraseRegistry().also { registry -> sources.forEach { it.registerTo(registry) } }
}
