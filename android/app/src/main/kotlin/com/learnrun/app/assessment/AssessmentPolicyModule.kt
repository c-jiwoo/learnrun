package com.learnrun.app.assessment

import com.learnrun.core.domain.assessment.AssessmentRunPolicy
import com.learnrun.core.domain.tracking.RunPolicy
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoMap
import dagger.multibindings.StringKey

/** Hilt를 쓰지 않는 003 모듈과 006 정책 레지스트리를 app 조립 지점에서 연결한다. */
@Module
@InstallIn(SingletonComponent::class)
object AssessmentPolicyModule {
    @Provides
    @IntoMap
    @StringKey("ASSESSMENT")
    fun assessmentPolicy(): RunPolicy = AssessmentRunPolicy
}
