package com.learnrun.core.data.onboarding

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.onboarding.remote.OnboardingApi
import com.learnrun.core.data.onboarding.remote.OnboardingProgressMutationDto
import com.learnrun.core.data.onboarding.remote.toFieldsDto
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.onboarding.OnboardingProgress
import com.learnrun.core.domain.onboarding.OnboardingRepository
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.onboarding.OnboardingStepInput
import com.learnrun.core.domain.onboarding.ReminderOutcome
import com.learnrun.core.domain.onboarding.RunAnswerChoice
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.records.ManualWeightInput
import com.learnrun.core.domain.records.WeightEntryPoint
import com.learnrun.core.domain.records.WeightRecordRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/**
 * 온보딩 진행 상태 저장소(002 data-model 2절, research R1).
 * 단계 저장은 프로필 값·`PATCH /me/profile` outbox·진행 상태를 한 Room 트랜잭션에 쓴다. 001 코드는 고치지 않고
 * 진행 상태는 001 RegisteredMutation으로 등록해 프로필 바로 뒤에 전송한다(T092).
 * 서버 revision은 첫 전송 때 확정하고, 복원 충돌과 완료 거절은 OnboardingMutation이 처리한다.
 * WEIGHT 목표의 현재 체중은 011 [WeightRecordRepository.addManual]이 같은 트랜잭션에서 체중 기록과 프로필에 쓴다(T066, R10).
 */
class OnboardingRepositoryImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val outbox: OutboxWriter,
        private val api: OnboardingApi,
        private val clock: Clock,
        private val weightRecords: WeightRecordRepository,
    ) : OnboardingRepository {
        // 복원에 실패해 아직 행을 만들지 않은 계정의 첫 화면 진입 시각(SC-001). 첫 단계 저장 때 startedAt으로 쓴다.
        private val unsavedStarts = ConcurrentHashMap<Id, Instant>()

        /**
         * 처음 관찰할 때 진행 상태가 없으면 서버 값으로 복원한다. 서버가 시작 전이라고 답하면 시작 행을 만들고,
         * 복원에 실패하면 행을 만들지 않고 시작 상태만 보여 준 뒤 다음 관찰 때 다시 복원한다.
         */
        override fun observe(): Flow<OnboardingProgress> =
            databases
                .observeAccount { db, userId ->
                    flow {
                        ensureStarted(db, userId)
                        emitAll(
                            db
                                .onboardingProgressDao()
                                .observe(userId.toString())
                                .map { it?.toDomain() ?: OnboardingProgress.start(userId, startedAt(userId)) },
                        )
                    }
                }.distinctUntilChanged()

        override fun observeCompleted(): Flow<Boolean> =
            databases
                .observeAccount { db, userId ->
                    db.onboardingProgressDao().observe(userId.toString()).map { it?.completedAt != null }
                }.distinctUntilChanged()

        override suspend fun saveStep(input: OnboardingStepInput): DomainResult<OnboardingProgress> =
            databases.write { db, userId ->
                db
                    .transact {
                        val now = clock.now()
                        val storedProfile = db.userProfileDao().get(userId.toString())
                        val profile = storedProfile?.toDomain() ?: UserProfile.initial(userId)
                        val storedProgress = db.onboardingProgressDao().get(userId.toString())
                        val progress = storedProgress?.toDomain() ?: OnboardingProgress.start(userId, unsavedStarts[userId] ?: now)

                        profilePatchFor(input, profile, progress.runAnswerChoice)
                            .flatMap { patch ->
                                writeProfile(db, userId, profile, storedProfile?.revision, storedProfile?.updatedAt, patch)
                            }.flatMap {
                                // 002가 위에서 쓴 프로필 행 위에 011이 currentWeightKg를 바꾸도록 프로필을 쓴 뒤에 부른다.
                                writeWeight(input, profile.currentWeightKg, now)
                            }.flatMap {
                                progress.advance(input.step, now).map { it.withAnswer(input) }
                            }.map { saved ->
                                db.onboardingProgressDao().upsert(saved.toEntity(storedProgress))
                                enqueue(db, saved)
                                saved
                            }
                    }.also { if (it is DomainResult.Success) unsavedStarts.remove(userId) }
            }

        /**
         * 프로필 필수 값을 검사하고 COMPLETED로 바꾼다(T053, data-model 2절). 서버 `PUT /me/onboarding`도 같은 조건으로 막는다.
         * 알림 단계 결과가 없으면(저장 실패·취소 뒤 완료) SKIPPED로 남긴다.
         */
        override suspend fun complete(): DomainResult<Unit> =
            databases.write { db, userId ->
                db
                    .transact {
                        val profile = db.userProfileDao().get(userId.toString())?.toDomain() ?: UserProfile.initial(userId)
                        completionViolation(profile)?.let { return@transact it }
                        val stored = db.onboardingProgressDao().get(userId.toString())
                        val progress = stored?.toDomain() ?: OnboardingProgress.start(userId, unsavedStarts[userId] ?: clock.now())
                        progress.advance(OnboardingStep.COMPLETED, clock.now()).map { completed ->
                            val saved = completed.copy(reminderOutcome = completed.reminderOutcome ?: ReminderOutcome.SKIPPED)
                            db.onboardingProgressDao().upsert(
                                saved.toEntity(stored),
                            )
                            enqueue(db, saved)
                        }
                    }.also { if (it is DomainResult.Success) unsavedStarts.remove(userId) }
            }

        private suspend fun enqueue(
            db: LearnRunDatabase,
            progress: OnboardingProgress,
        ) {
            outbox.registered(db, progress.userId, progress.userId, OnboardingMutation.TYPE) { mutationId ->
                NetworkJson.json.encodeToString(
                    OnboardingProgressMutationDto.serializer(),
                    OnboardingProgressMutationDto(mutationId.value, -1, progress.toFieldsDto()),
                )
            }
        }

        private suspend fun ensureStarted(
            db: LearnRunDatabase,
            userId: Id,
        ) {
            val dao = db.onboardingProgressDao()
            if (dao.get(userId.toString()) != null) return
            val entity =
                when (val restored = restore(userId)) {
                    is Restore.Found -> restored.entity

                    Restore.NotStarted -> OnboardingProgress.start(userId, startedAt(userId)).toEntity(null)

                    // 받지 못한 것을 '서버에 없음'으로 보면 로컬 새 행이 서버 진행 상태를 계속 가린다.
                    Restore.Failed -> return
                }
            db.transact {
                // 복원을 기다리는 동안 다른 화면이 먼저 만들었으면 그 값을 둔다.
                if (dao.get(userId.toString()) == null) dao.upsert(entity)
                DomainResult.Success(Unit)
            }
            unsavedStarts.remove(userId)
        }

        private fun startedAt(userId: Id): Instant = unsavedStarts.getOrPut(userId) { clock.now() }

        /** 재설치·다른 기기에서 `GET /me/onboarding`으로 복원한다(R1). 첫 화면이 오래 비지 않게 [RESTORE_TIMEOUT_MS]만 기다린다. */
        private suspend fun restore(userId: Id): Restore {
            val response =
                try {
                    withTimeoutOrNull(RESTORE_TIMEOUT_MS) { api.getOnboarding() }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                } ?: return Restore.Failed
            val body = response.body()?.takeIf { response.isSuccessful && it.userId == userId.value } ?: return Restore.Failed
            if (body.revision == 0L) return Restore.NotStarted
            val entity = body.toDomain()?.toEntity(null) ?: return Restore.Failed
            return Restore.Found(entity.copy(revision = body.revision, updatedAt = body.updatedAt, changeSeq = body.changeSeq))
        }

        private sealed interface Restore {
            data class Found(
                val entity: OnboardingProgressEntity,
            ) : Restore

            data object NotStarted : Restore

            data object Failed : Restore
        }

        private fun profilePatchFor(
            input: OnboardingStepInput,
            profile: UserProfile,
            answer: RunAnswerChoice?,
        ): DomainResult<ProfilePatch?> =
            when (input) {
                // 이미 저장한 맞춤 질문 답이 새 경험에서 허용되지 않으면(UNKNOWN은 NEW만) 프로필 분도 함께 비운다.
                is OnboardingStepInput.ExperienceAnswer -> {
                    val clearAnswer = answer != null && !answer.isAllowedFor(input.experience)
                    DomainResult.Success(
                        ProfilePatch(
                            experience = Patch.Set(input.experience),
                            continuousRunAnswerMinutes = if (clearAnswer) Patch.Set(null) else Patch.Keep,
                        ),
                    )
                }

                // UNKNOWN("잘 모르겠어요")은 NEW만 고를 수 있다(research R2). 서버도 422 RUN_ANSWER_INVALID로 막는다.
                is OnboardingStepInput.RunAnswer -> {
                    val experience = profile.experience ?: return validationFailure(ValidationCodes.REQUIRED, "experience")
                    input.choice.toMinutes(experience).map { ProfilePatch(continuousRunAnswerMinutes = Patch.Set(it)) }
                }

                // WEIGHT 현재 체중은 patch에 넣지 않고 writeWeight에서 011 addManual(..., ONBOARDING)로 저장한다(FR-010).
                is OnboardingStepInput.GoalAnswer -> {
                    if (input.axis == Axis.WEIGHT && input.currentWeightKg == null) {
                        validationFailure(ValidationCodes.REQUIRED, "currentWeightKg")
                    } else {
                        DomainResult.Success(input.goal)
                    }
                }

                is OnboardingStepInput.WeeklyFrequencyAnswer -> {
                    DomainResult.Success(ProfilePatch(weeklyFrequency = Patch.Set(input.count)))
                }

                is OnboardingStepInput.ReminderAnswer -> {
                    DomainResult.Success(null)
                }
            }

        private suspend fun writeProfile(
            db: LearnRunDatabase,
            userId: Id,
            profile: UserProfile,
            revision: Long?,
            updatedAt: Instant?,
            patch: ProfilePatch?,
        ): DomainResult<Unit> {
            if (patch == null) return DomainResult.Success(Unit)
            val year = RunCalendar.localDateOf(clock.now(), clock.zoneId()).year
            return profile.withOnboardingPatch(patch).validate(year).map { updated ->
                db.userProfileDao().upsert(updated.toEntity(revision, updatedAt))
                outbox.profile(db, userId, patch)
            }
        }

        /**
         * 바깥 [transact] 안에서 부르므로 011의 withTransaction도 같은 트랜잭션에 묶이고, 실패하면 목표·진행 상태도 되돌아간다.
         * 프로필 현재 체중과 같으면 기록을 새로 만들지 않는다. GOAL 단계를 다시 저장해도 같은 체중 기록이 쌓이지 않게 설정(GOAL_CHANGE)과 같은 규칙을 쓴다.
         */
        private suspend fun writeWeight(
            input: OnboardingStepInput,
            savedWeightKg: Double?,
            now: Instant,
        ): DomainResult<Unit> {
            if (input !is OnboardingStepInput.GoalAnswer || input.axis != Axis.WEIGHT) return DomainResult.Success(Unit)
            val weightKg = input.currentWeightKg ?: return validationFailure(ValidationCodes.REQUIRED, "currentWeightKg")
            if (weightKg == savedWeightKg) return DomainResult.Success(Unit)
            return weightRecords
                .addManual(ManualWeightInput(measuredAt = now, zoneId = clock.zoneId(), weightKg = weightKg), WeightEntryPoint.ONBOARDING)
                .map { }
        }

        companion object {
            /** contracts/onboarding-api.yaml. 완료에 필요한 프로필 값이 없다. */
            const val ONBOARDING_INCOMPLETE = "ONBOARDING_INCOMPLETE"

            /**
             * 이전 서버가 WEIGHT 완료를 거절하던 코드. 2026-10-29부터 쓰지 않지만 이미 받은 응답(outbox 거절)을 해석하려고 남긴다.
             */
            const val GOAL_AXIS_UNAVAILABLE = "GOAL_AXIS_UNAVAILABLE"

            private const val RESTORE_TIMEOUT_MS = 3_000L

            /**
             * 완료 조건(FR-024, SC-002). 첫 번째로 비어 있는 필드를 돌려준다.
             * 체중 줄이기는 스테이지에서 목표 없는 이어 달리는 시간으로 진행하므로 축으로 막지 않고 현재 체중만 더 본다(앱만 검사).
             */
            private fun completionViolation(profile: UserProfile): DomainResult.Failure? {
                val missing =
                    when {
                        profile.experience == null -> "experience"
                        profile.continuousRunAnswerMinutes == null -> "continuousRunAnswerMinutes"
                        profile.axis == null -> "axis"
                        profile.weeklyFrequency == null -> "weeklyFrequency"
                        profile.axis == Axis.RECORD && profile.targetDistanceMeters == null -> "targetDistanceMeters"
                        profile.axis == Axis.WEIGHT && profile.currentWeightKg == null -> "currentWeightKg"
                        else -> return null
                    }
                return validationFailure(ONBOARDING_INCOMPLETE, missing)
            }
        }
    }

/** 온보딩이 쓰는 프로필 필드만 반영한다. 나머지 필드는 001 ProfileRepository가 바꾼다. */
private fun UserProfile.withOnboardingPatch(patch: ProfilePatch): UserProfile =
    copy(
        experience = patch.experience.or(experience),
        continuousRunAnswerMinutes = patch.continuousRunAnswerMinutes.or(continuousRunAnswerMinutes),
        axis = patch.axis.or(axis),
        targetDistanceMeters = patch.targetDistanceMeters.or(targetDistanceMeters),
        goal = patch.goal.or(goal),
        weeklyFrequency = patch.weeklyFrequency.or(weeklyFrequency),
    )

private fun <T> Patch<T>.or(current: T): T =
    when (this) {
        Patch.Keep -> current
        is Patch.Set -> value
    }

/** 단계 값 중 진행 상태에 남기는 것(SC-003 집계용 추천 유지 여부 포함). */
private fun OnboardingProgress.withAnswer(input: OnboardingStepInput): OnboardingProgress =
    when (input) {
        is OnboardingStepInput.ExperienceAnswer -> {
            copy(runAnswerChoice = runAnswerChoice?.takeIf { it.isAllowedFor(input.experience) })
        }

        is OnboardingStepInput.RunAnswer -> {
            copy(runAnswerChoice = input.choice)
        }

        is OnboardingStepInput.GoalAnswer -> {
            copy(recommendedAxis = input.recommendedAxis, axisKeptDefault = input.axis == input.recommendedAxis)
        }

        is OnboardingStepInput.WeeklyFrequencyAnswer -> {
            copy(recommendedWeeklyFrequency = input.recommended, weeklyFrequencyKeptDefault = input.count == input.recommended)
        }

        is OnboardingStepInput.ReminderAnswer -> {
            copy(reminderOutcome = input.outcome)
        }
    }
