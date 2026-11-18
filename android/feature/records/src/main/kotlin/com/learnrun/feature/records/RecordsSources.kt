package com.learnrun.feature.records

import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.records.ResultSeenRepository
import dagger.BindsOptionalOf
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** 독립 data 그룹 통합 전에는 저장소가 없음을 명시한다. 실제 binding이 들어오면 같은 port를 쓴다. */
@Module
@InstallIn(SingletonComponent::class)
abstract class RecordsSources {
    @BindsOptionalOf
    abstract fun records(): RecordsReadRepository

    @BindsOptionalOf
    abstract fun seen(): ResultSeenRepository
}
