package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.tracking.RunStartRequest

/** 출발 또는 워치 전달 성공 뒤에만 호출한다. 워치 방식은 기존 휴대폰 위치 기본값을 지우지 않는다. */
internal suspend fun ProfileRepository.saveRunModeDefault(request: RunStartRequest): DomainError? =
    patch(
        ProfilePatch(
            defaultRunMode = Patch.Set(request.start.mode),
            defaultPhonePosition = if (request.start.mode == RunMode.PHONE) Patch.Set(request.start.phonePosition) else Patch.Keep,
        ),
    ).errorOrNull()
