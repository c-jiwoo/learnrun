package com.learnrun.feature.report.usecase

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.report.PendingReportFinalizer
import com.learnrun.feature.report.di.ReportBackgroundScope
import com.learnrun.feature.report.navigation.ReportEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [FinalizeRunResultUseCase]를 앱 범위 scope에서 돌린다. 결과 화면을 닫거나 화면 ViewModel이 사라져도 DEM 조회·report 저장이 끊기지 않는다.
 * 같은 run을 처리 중이면 새로 시작하지 않고 그 처리를 함께 기다린다. 결과 화면과 앱 시작 마무리([PendingReportFinalizer])가 같이 쓴다.
 * 프로세스가 죽어 끊긴 처리는 다음 앱 시작 때 core:data `PendingReportStartup`이 이 클래스로 다시 한다.
 */
@Singleton
class RunResultFinalizer
    @Inject
    constructor(
        private val finalize: FinalizeRunResultUseCase,
        @param:ReportBackgroundScope private val scope: CoroutineScope,
    ) : PendingReportFinalizer {
        private val running = HashMap<RunId, Deferred<FinalizeOutcome>>()

        /** 종료 처리를 시작하거나 이미 도는 처리를 돌려준다. 돌려받은 쪽이 기다리기를 멈춰도 처리는 계속된다. */
        fun start(
            runId: RunId,
            entry: ReportEntry,
        ): Deferred<FinalizeOutcome> =
            synchronized(running) {
                running[runId]?.let { return it }
                val job =
                    scope.async(start = CoroutineStart.LAZY) {
                        try {
                            finalize(runId, entry)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            FinalizeOutcome.Failed(DomainError.Unavailable())
                        }
                    }
                running[runId] = job
                job.invokeOnCompletion { synchronized(running) { if (running[runId] === job) running.remove(runId) } }
                job.start()
                job
            }

        /** 앱 시작 마무리. 종료 직후와 같은 순서로 처리하고, report가 이미 있으면 아무것도 하지 않는다. */
        override suspend fun finalize(runId: RunId) {
            start(runId, ReportEntry.FINISH).await()
        }
    }
