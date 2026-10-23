package com.learnrun.core.domain.prerun

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.tracking.LocationFix
import kotlinx.coroutines.flow.Flow

/** 준비 화면의 GPS 판정과 마지막 fix. fix는 품질 확인용이며 시작 요청에 넣지 않는다. */
data class PreRunGpsReading(
    val status: GpsStatus,
    val lastFix: LocationFix? = null,
    val error: DomainError? = null,
)

/** 수집하는 동안만 준비 위치를 요청한다. 호출 측은 STARTED 수명과 시작 성공 후 수집 취소를 책임진다. */
interface PreRunGpsMonitor {
    fun observe(mode: RunMode): Flow<PreRunGpsReading>
}
