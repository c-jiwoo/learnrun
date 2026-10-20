package com.learnrun.core.data.onboarding

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.onboarding.remote.OnboardingApi
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.onboarding.OnboardingProgress
import com.learnrun.core.domain.onboarding.OnboardingRepository
import com.learnrun.core.domain.onboarding.OnboardingRules
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.onboarding.OnboardingStepInput
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import javax.inject.Inject

/**
 * 온보딩 진행 상태 저장소(002 data-model 2절, research R1).
 * 단계 저장은 프로필 값·`PATCH /me/profile` outbox·진행 상태를 한 Room 트랜잭션에 쓴다. 001 코드는 고치지 않고
 * 001 ProfileRepository.patch 대신 같은 트랜잭션에서 프로필을 직접 쓴다. 001 클라이언트 잠금(주간 빈도가 있으면 예약만)이
 * 온보딩 중 목표 재저장을 막기 때문이다. 서버는 스테이지가 있을 때만 막는다(research R5).
 * 진행 상태 전송(`PUT /me/onboarding`)은 001 T152 등록 지점이 생기면 T092에서 붙인다. 그 전에는 Room에만 있다.
 */
class OnboardingRepositoryImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val outbox: OutboxWriter,
        private val api: OnboardingApi,
        private val clock: Clock,
    ) : OnboardingRepository {
        /** 처음 관찰할 때 진행 상태가 없으면 서버 값으로 복원하고, 서버에도 없으면 지금을 시작 시각으로 남긴다. */
        override fun observe(): Flow<OnboardingProgress> =
            databases
                .observeAccount { db, userId ->
                    flow {
                        ensureStarted(db, userId)
                        emitAll(
                            db
                                .onboardingProgressDao()
                                .observe(userId.toString())
                                .filterNotNull()
                                .map { it.toDomain() },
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
                db.transact {
                    val now = clock.now()
                    val storedProfile = db.userProfileDao().get(userId.toString())
                    val profile = storedProfile?.toDomain() ?: UserProfile.initial(userId)
                    val storedProgress = db.onboardingProgressDao().get(userId.toString())
                    val progress = storedProgress?.toDomain() ?: OnboardingProgress.start(userId, now)

                    profilePatchFor(input)
                        .flatMap { patch ->
                            writeProfile(db, userId, profile, storedProfile?.revision, storedProfile?.updatedAt, patch)
                        }.flatMap {
                            progress.advance(input.step, now).map { it.withAnswer(input) }
                        }.map { saved ->
                            db.onboardingProgressDao().upsert(saved.toEntity(storedProgress))
                            saved
                        }
                }
            }

        // 완료 조건(프로필 필수 값) 검사는 US3 T053에서 더한다.
        override suspend fun complete(): DomainResult<Unit> =
            databases.write { db, userId ->
                db.transact {
                    val stored = db.onboardingProgressDao().get(userId.toString())
                    val progress = stored?.toDomain() ?: OnboardingProgress.start(userId, clock.now())
                    progress.advance(OnboardingStep.COMPLETED, clock.now()).map { completed ->
                        db.onboardingProgressDao().upsert(completed.toEntity(stored))
                    }
                }
            }

        private suspend fun ensureStarted(
            db: LearnRunDatabase,
            userId: Id,
        ) {
            val dao = db.onboardingProgressDao()
            if (dao.get(userId.toString()) != null) return
            val restored = restore(userId)
            db.transact {
                // 복원을 기다리는 동안 다른 화면이 먼저 만들었으면 그 값을 둔다.
                if (dao.get(userId.toString()) == null) {
                    dao.upsert(restored ?: OnboardingProgress.start(userId, clock.now()).toEntity(null))
                }
                DomainResult.Success(Unit)
            }
        }

        /** 재설치·다른 기기에서 `GET /me/onboarding`으로 복원한다(R1). 시작 전(revision 0)이거나 받지 못하면 null이다. */
        private suspend fun restore(userId: Id): OnboardingProgressEntity? {
            val body = runCatching { api.getOnboarding() }.getOrNull()?.takeIf { it.isSuccessful }?.body() ?: return null
            if (body.revision == 0L || body.userId != userId.value) return null
            return body.toDomain()?.toEntity(null)?.copy(revision = body.revision, updatedAt = body.updatedAt)
        }

        private fun profilePatchFor(input: OnboardingStepInput): DomainResult<ProfilePatch?> =
            when (input) {
                is OnboardingStepInput.ExperienceAnswer -> {
                    DomainResult.Success(ProfilePatch(experience = Patch.Set(input.experience)))
                }

                // 경험과 맞지 않는 답(UNKNOWN은 NEW만) 거절은 US1 RunAnswerChoice.toMinutes로 붙인다.
                is OnboardingStepInput.RunAnswer -> {
                    DomainResult.Success(
                        ProfilePatch(continuousRunAnswerMinutes = Patch.Set(OnboardingRules.RUN_ANSWER_MINUTES.getValue(input.choice))),
                    )
                }

                // WEIGHT 현재 체중은 011 addManual(..., ONBOARDING)로 저장한다. 011 port가 들어오면 붙인다(T091).
                is OnboardingStepInput.GoalAnswer -> {
                    DomainResult.Success(input.goal)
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
            this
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
