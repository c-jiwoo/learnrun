package com.learnrun.core.domain.engagement

import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.report.slot.XpBadge
import com.learnrun.core.domain.report.slot.XpSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * 009 결과 화면 XP 자리(contracts/android-interfaces.md "012가 구현하는 다른 spec의 port"). 009 `XpBadgeLabel`이 "+N XP"를 그리고
 * 적립이 없으면 null이라 자리를 비운다(US1-4).
 */
class XpRepositoryXpSource(
    private val xp: XpRepository,
) : XpSource {
    override fun observe(runId: RunId): Flow<XpBadge?> =
        xp
            .observeRunAward(runId)
            .map { award -> award?.amount?.takeIf { it > 0 }?.let(::XpBadge) }
            .distinctUntilChanged()
}
