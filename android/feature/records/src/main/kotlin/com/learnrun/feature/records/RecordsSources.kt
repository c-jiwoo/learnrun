package com.learnrun.feature.records

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.records.ResultSeenRepository
import dagger.BindsOptionalOf
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow

/** 012가 제공할 조회 값. 없으면 결측으로 표시하며 011에서 계산하지 않는다. */
data class RecordsRewards(
    val userId: Id,
    val totalXp: Int?,
    val currentStreak: Int?,
    val bestStreak: Int?,
)

fun interface RecordsRewardSource {
    fun observe(): Flow<RecordsRewards?>
}

/** 독립 data 그룹 통합 전에는 저장소가 없음을 명시한다. 실제 binding이 들어오면 같은 port를 쓴다. */
@Module
@InstallIn(SingletonComponent::class)
abstract class RecordsSources {
    @BindsOptionalOf
    abstract fun records(): RecordsReadRepository

    @BindsOptionalOf
    abstract fun seen(): ResultSeenRepository

    @BindsOptionalOf
    abstract fun rewards(): RecordsRewardSource
}
