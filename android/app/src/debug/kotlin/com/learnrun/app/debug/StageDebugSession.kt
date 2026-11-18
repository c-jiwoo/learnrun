package com.learnrun.app.debug

import com.learnrun.app.simulator.storage.SimulatorStorage
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.debug.RoomFoundationSeedWriter
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.onboarding.OnboardingRepository
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.fixtures.SampleRepositories
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.stage.StageDebugClockActions
import com.learnrun.core.simulator.inputs.SwitchableTrackingInputs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Activity가 가려져도 유지한다. 종료 버튼으로 자신이 연 테스트 공간만 복원한다.
 * 004 엔진 기준으로 만든 `STAGE_*` 샘플은 앱과 같은 [stages](판정을 엔진으로 다시 계산)로 넣는다.
 * 판정이 미리 정해진 옛 001 샘플은 과거 주 안내가 없어 엔진 재계산이 Unavailable이므로, 엔진 없이 판정을 그대로 저장하는
 * [legacyStages]로 넣는다(S15P31E104-424). 이 경로는 주간 안내의 인정 기록을 만들지 않는다.
 */
@Singleton
class StageDebugSession
    @Inject
    constructor(
        private val storage: SimulatorStorage,
        private val databases: UserDatabaseProvider,
        val clock: StageDebugClockActions,
        profiles: ProfileRepository,
        stages: StageRepository,
        @LegacyJudgementStages legacyStages: StageRepository,
        runs: RunRepository,
        consents: ConsentRepository,
        outbox: OutboxWriter,
        private val onboarding: OnboardingRepository,
        private val plans: TodayRunPlanReader,
    ) {
        private val mutex = Mutex()
        private var namespace: String? = null
        private val readyState = MutableStateFlow(false)
        val ready = readyState.asStateFlow()
        private val repositories = SampleRepositories(profiles, stages, runs, consents, RoomFoundationSeedWriter(databases, outbox))
        private val legacyRepositories = repositories.copy(stage = legacyStages)

        suspend fun seed(
            scenario: SampleScenario,
            seed: Long,
        ) = withContext(Dispatchers.IO) {
            mutex.withLock {
                check(SwitchableTrackingInputs.current() == null) { "015 시뮬레이션을 먼저 종료해 주세요" }
                check(storage.currentNamespace == null || ownsStorage()) { "다른 테스트 세션을 먼저 종료해 주세요" }
                val owner = checkNotNull(databases.currentUserId()) { "로그인 후 샘플을 앱에 넣을 수 있습니다. 요약 생성은 로그인 없이 가능합니다" }
                if (ownsStorage()) restore()
                val next = "stage-debug-${UUID.randomUUID()}"
                storage.enter(next, fresh = true)
                namespace = next
                try {
                    clock.baseline()
                    val bundle = SampleRunGenerator.generate(scenario, seed, clock, owner)
                    requireSuccess(bundle.validate())
                    requireSuccess(bundle.seedInto(if (scenario.usesStageRules) repositories else legacyRepositories))
                    requireSuccess(onboarding.complete())
                    plans.observe().first()
                    readyState.value = true
                } catch (failure: Throwable) {
                    withContext(NonCancellable) { restore() }
                    throw failure
                }
            }
        }

        suspend fun baseline() = changeClock { baseline() }

        suspend fun nextMonday() = changeClock { nextMonday() }

        suspend fun changeZone(zone: ZoneId) = changeClock { changeZone(zone) }

        suspend fun resetClock() = changeClock { reset() }

        private suspend fun changeClock(change: StageDebugClockActions.() -> Unit) =
            withContext(Dispatchers.IO) {
                mutex.withLock {
                    check(readyState.value && ownsStorage()) { "먼저 샘플을 테스트 공간에 넣어 주세요" }
                    clock.change()
                    // 새 구독의 첫 tick이 주간 평가를 저장하고 기존 홈 구독에도 Room 변경을 알린다.
                    plans.observe().first()
                }
            }

        suspend fun end() = withContext(Dispatchers.IO + NonCancellable) { mutex.withLock { restore() } }

        private fun ownsStorage(): Boolean = namespace != null && storage.currentNamespace == namespace

        private suspend fun restore() {
            readyState.value = false
            if (ownsStorage()) {
                clock.reset()
                storage.leave()
            }
            namespace = null
        }

        private fun requireSuccess(result: DomainResult<*>) {
            check(result is DomainResult.Success) { "샘플 준비 실패: $result" }
        }
    }

/** 004 엔진 기준으로 만든 샘플(주간 안내·인정 기록까지 갖춤). 나머지는 판정이 미리 정해진 옛 001 샘플이다. */
private val SampleScenario.usesStageRules: Boolean
    get() = name.startsWith("STAGE_")
