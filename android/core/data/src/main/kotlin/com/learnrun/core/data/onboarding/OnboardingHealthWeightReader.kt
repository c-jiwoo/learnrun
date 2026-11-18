package com.learnrun.core.data.onboarding

import com.learnrun.core.data.health.HealthConnectPermissionStore
import com.learnrun.core.data.health.HealthWeightChangesReader
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.onboarding.port.HealthWeightReader
import com.learnrun.core.domain.onboarding.port.WeightReading
import kotlinx.coroutines.CancellationException

/** 013의 최근 체중 조회를 002 기본값으로 전달한다. 동기화 토큰·체중 기록·프로필은 쓰지 않는다. */
class OnboardingHealthWeightReader(
    private val reader: HealthWeightChangesReader,
    private val permissions: HealthConnectPermissionStore,
    private val clock: Clock,
) : HealthWeightReader {
    override suspend fun latest(): WeightReading? =
        try {
            if (permissions.refresh().weight != GrantState.GRANTED) {
                null
            } else {
                // null 토큰 조회는 013의 초기 조회 기간(최근 30일)을 따른다. 앱 동기화의 저장된 토큰은 소비하지 않는다.
                reader.readSince(null).items.maxByOrNull { it.measuredAt }?.let {
                    WeightReading(it.weightKg, it.measuredAt.atZone(it.zoneOffset ?: clock.zoneId()).toLocalDate())
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 권한 철회·provider 오류는 수동 입력으로 이어 간다.
            null
        }
}
