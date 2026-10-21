package com.learnrun.feature.interval.run

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.Instant

/**
 * 종료 제안 카드를 "계속"으로 닫았는지 기억한다. 패널 composition 밖에 두어, 006 화면이 패널을 뺐다가 다시 꽂아도
 * 닫은 카드가 다시 뜨지 않게 한다. 키는 [com.learnrun.core.domain.interval.IntervalView.finishSuggestedAt]이다.
 * 정책은 달리기마다 종료를 한 번만 제안하므로 마지막으로 닫은 키 하나만 둔다.
 *
 * 메모리에만 있으므로 프로세스가 죽었다 복구되면 닫힘 여부는 사라진다.
 */
class IntervalFinishCards {
    private var closed by mutableStateOf<Closed?>(null)

    fun isClosed(finishSuggestedAt: Instant?): Boolean = closed == Closed(finishSuggestedAt)

    fun close(finishSuggestedAt: Instant?) {
        closed = Closed(finishSuggestedAt)
    }

    private data class Closed(
        val key: Instant?,
    )

    companion object {
        /** 앱 전체에서 쓰는 하나. Hilt(IntervalModule)도 이 값을 내준다. */
        val Shared = IntervalFinishCards()
    }
}
