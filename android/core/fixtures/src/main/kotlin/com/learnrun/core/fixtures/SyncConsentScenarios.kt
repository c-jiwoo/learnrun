package com.learnrun.core.fixtures

import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentSnapshot
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.SyncState

/** 001·010·011이 읽는 동기화·동의 표본. 멱등·충돌·유실 0과 과거 기록 비소급을 본다. */
internal object SyncConsentScenarios {
    // 아직 서버에 못 올린 run 두 개(하나는 재시도 대기)와 지금 달리는 중인 run 하나.
    fun offlinePending(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3)
        val first = maintenance(f, setup, dayOffset = 1)
        val second = maintenance(f, setup, dayOffset = 3).copy(syncState = SyncState.RETRY)
        val running =
            f.stageRun(
                setup,
                RunKind.MAINTENANCE,
                TrackSpec(
                    startedAt = f.now.minusSeconds(600),
                    distanceMeters = f.vary(850.0, 0.02),
                    paceSecPerKm = f.vary(420.0),
                    inProgress = true,
                ),
            )
        return f.stageBundle(setup, listOf(first, second, running.run))
    }

    // 같은 mutationId로 같은 body와 바뀐 body를 다시 보낸다. 앞은 원래 ack, 뒤는 409를 기대한다.
    fun duplicateMutation(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3)
        val run = maintenance(f, setup, dayOffset = 1).withSupplementGroups()
        val mutationId = f.newId()
        val changed = run.copy(report = run.report?.copy(perceivedExertion = 5))
        return f.stageBundle(setup, listOf(run)).copy(
            mutationReplays =
                listOf(
                    MutationReplay(mutationId, run, sameBody = true),
                    MutationReplay(mutationId, changed, sameBody = false),
                ),
        )
    }

    // 휴대폰과 워치에서 같은 시각에 시작한 run 두 개. id가 달라 둘 다 남는다.
    fun sameTimeDifferentIds(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3)
        val phone = maintenance(f, setup, dayOffset = 2)
        val watch = maintenance(f, setup, dayOffset = 2, mode = RunMode.PHONE_WATCH)
        return f.stageBundle(setup, listOf(phone, watch))
    }

    // 수요일에 AI 동의를 철회했다. 화요일 run의 동의 참조는 그대로, 목요일 run은 null이다.
    fun consentWithdrawn(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3)
        val (ai, training) = setup.consents
        val observedAt = f.at(f.lastMonday.plusDays(2), 12)
        val withdrawn = ai.copy(withdrawalObservedAt = observedAt, withdrawnAt = observedAt.plusSeconds(3))
        val before = maintenance(f, setup, dayOffset = 1)
        val after = maintenance(f, setup, dayOffset = 3, consent = ConsentSnapshot(null, training.id))
        return f.stageBundle(setup, listOf(before, after), consents = listOf(withdrawn, training))
    }

    // AI 동의 문구가 새 버전으로 바뀌었고 아직 다시 동의하지 않았다.
    fun consentVersionChanged(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3)
        val training = setup.consents.single { it.kind == ConsentKind.TRAINING }
        val before = maintenance(f, setup, dayOffset = 1)
        val after = maintenance(f, setup, dayOffset = 3, consent = ConsentSnapshot(null, training.id))
        return f.stageBundle(setup, listOf(before, after), consentVersions = versions(aiVersion = SampleVersions.CONSENT_V2))
    }

    // 새 버전에 다시 동의하면 새 id가 생긴다. 이전 run은 이전 동의 id를 그대로 둔다.
    fun reconsented(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3)
        val training = setup.consents.single { it.kind == ConsentKind.TRAINING }
        val renewed = f.consent(ConsentKind.AI_FEEDBACK, SampleVersions.CONSENT_V2, f.at(f.lastMonday.plusDays(2), 12))
        val before = maintenance(f, setup, dayOffset = 1)
        val after = maintenance(f, setup, dayOffset = 3, consent = ConsentSnapshot(renewed.id, training.id))
        return f.stageBundle(
            setup,
            listOf(before, after),
            consents = setup.consents + renewed,
            consentVersions = versions(aiVersion = SampleVersions.CONSENT_V2),
        )
    }

    private fun versions(aiVersion: String) = mapOf(ConsentKind.AI_FEEDBACK to aiVersion, ConsentKind.TRAINING to SampleVersions.CONSENT_V1)

    private fun maintenance(
        f: SampleFactory,
        setup: StageSetup,
        dayOffset: Long,
        mode: RunMode = RunMode.PHONE,
        consent: ConsentSnapshot = setup.consentSnapshot,
    ) = f
        .stageRun(
            setup,
            RunKind.MAINTENANCE,
            TrackSpec(
                startedAt = f.at(f.lastMonday.plusDays(dayOffset), 7),
                distanceMeters = f.vary(3_300.0, 0.03),
                paceSecPerKm = f.vary(425.0),
                cadence = if (mode == RunMode.PHONE_WATCH) CadenceSource.WATCH else CadenceSource.PHONE,
            ),
            mode = mode,
            consent = consent,
        ).run
}
