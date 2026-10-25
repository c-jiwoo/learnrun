package com.learnrun.core.data.health

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.UserId
import com.learnrun.core.domain.onboarding.OnboardingRules
import com.learnrun.core.domain.records.WeightRecordRepository
import kotlinx.coroutines.CancellationException
import java.util.logging.Logger

enum class WeightImportOutcome {
    // 새 체중을 추이와 프로필에 넣었다.
    IMPORTED,

    NOTHING_NEW,

    // Health Connect 체중 읽기 권한이 없다. 설정 화면이 안내한다(US4-4).
    NO_PERMISSION,

    // Health Connect 조회나 저장이 실패했다. 토큰을 남기지 않아 다음 앱 실행 때 같은 구간을 다시 읽는다.
    FAILED,

    // 011 체중 기록 저장소가 아직 연결되지 않아 가져오지 않았다. 새 체중이 없는 것(NOTHING_NEW)과 구분한다.
    UNAVAILABLE,
}

/**
 * Health Connect 체중을 011 추이 입력 경계에 넘긴다(013 US4, T029, FR-027~030).
 *
 * - 권한을 다시 읽어 체중 읽기가 허용된 때만 진행한다. 심박 권한과는 따로 본다.
 * - 30~200kg 밖은 여기서 거르고(FR-030), 같은 원본은 [WeightRecordRepository]가 `externalRecordId`로 거른다(FR-029).
 * - 프로필 현재 체중은 직접 바꾸지 않는다. 011 `CurrentWeightPolicy`가 같은 날 직접 입력을 우선해 맞춘다(FR-028, 011 data-model 1절).
 * - 저장이 끝난 뒤에만 동기화 토큰을 남긴다. 실패하면 다음에 같은 구간을 다시 읽는다.
 */
class HealthWeightImportCoordinator(
    private val reader: HealthWeightChangesReader,
    private val store: HealthConnectSyncStore,
    private val records: WeightRecordRepository,
    private val permissions: HealthConnectPermissionStore,
) {
    suspend fun import(userId: UserId): WeightImportOutcome {
        if (permissions.refresh().weight != GrantState.GRANTED) return WeightImportOutcome.NO_PERMISSION
        val changes =
            try {
                reader.readSince(store.weightToken(userId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warning("Health Connect 체중 읽기 실패: ${e.javaClass.simpleName}")
                return WeightImportOutcome.FAILED
            }
        val valid = changes.items.filter { it.weightKg in OnboardingRules.WEIGHT_KG }
        val result = records.upsertFromHealthConnect(valid)
        if (result is DomainResult.Failure) {
            logger.warning("Health Connect 체중 저장 실패: ${result.error}")
            return WeightImportOutcome.FAILED
        }
        store.saveWeightToken(userId, changes.nextToken)
        val imported = (result as DomainResult.Success).value.imported
        return if (imported > 0) WeightImportOutcome.IMPORTED else WeightImportOutcome.NOTHING_NEW
    }

    private companion object {
        val logger: Logger = Logger.getLogger(HealthWeightImportCoordinator::class.java.name)
    }
}
