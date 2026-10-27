package com.learnrun.core.data.records

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.records.CurrentWeightPolicy
import javax.inject.Inject

/** 체중 원본과 같은 트랜잭션 안에서만 호출한다. */
class WeightCurrentProfileUpdater
    @Inject
    constructor(
        private val outbox: OutboxWriter,
    ) {
        suspend fun update(
            db: LearnRunDatabase,
            userId: Id,
        ) {
            val weight = CurrentWeightPolicy.select(db.weightRecordDao().listAll(userId.toString()).map { it.toDomain() }) ?: return
            val stored = db.userProfileDao().get(userId.toString())
            if (stored?.currentWeightKg == weight) return
            val updated = (stored?.toDomain() ?: UserProfile.initial(userId)).copy(currentWeightKg = weight)
            db.userProfileDao().upsert(updated.toEntity(stored?.revision, stored?.updatedAt))
            outbox.profile(db, userId, ProfilePatch(currentWeightKg = Patch.Set(weight)))
        }
    }
