package com.learnrun.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.learnrun.core.data.db.entity.ConsentRecordEntity
import com.learnrun.core.data.db.entity.GoalChangeReservationEntity
import com.learnrun.core.data.db.entity.PermissionStateEntity
import com.learnrun.core.data.db.entity.UserEntity
import com.learnrun.core.data.db.entity.UserProfileEntity
import com.learnrun.core.domain.model.GoalChangeField
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.consent.ConsentKind
import kotlinx.coroutines.flow.Flow
import java.time.Instant

@Dao
interface UserDao {
    @Upsert
    suspend fun upsert(user: UserEntity)

    @Query("SELECT * FROM users WHERE id = :id")
    suspend fun get(id: String): UserEntity?

    @Query("SELECT * FROM users WHERE id = :id")
    fun observe(id: String): Flow<UserEntity?>
}

@Dao
interface UserProfileDao {
    @Upsert
    suspend fun upsert(profile: UserProfileEntity)

    @Query("SELECT * FROM user_profiles WHERE user_id = :userId")
    suspend fun get(userId: String): UserProfileEntity?

    @Query("SELECT * FROM user_profiles WHERE user_id = :userId")
    fun observe(userId: String): Flow<UserProfileEntity?>
}

@Dao
interface GoalChangeReservationDao {
    @Upsert
    suspend fun upsert(reservation: GoalChangeReservationEntity)

    @Upsert
    suspend fun upsertAll(reservations: List<GoalChangeReservationEntity>)

    @Query("SELECT * FROM goal_change_reservations WHERE id = :id")
    suspend fun get(id: String): GoalChangeReservationEntity?

    /** 같은 항목의 대기 예약. 새로 예약하면 이 예약을 취소한다(data-model 3절). */
    @Query("SELECT * FROM goal_change_reservations WHERE user_id = :userId AND field = :field AND status = 'PENDING'")
    suspend fun pendingFor(
        userId: String,
        field: GoalChangeField,
    ): List<GoalChangeReservationEntity>

    @Query("SELECT * FROM goal_change_reservations WHERE user_id = :userId AND status = 'PENDING' ORDER BY changed_at, id")
    suspend fun listPending(userId: String): List<GoalChangeReservationEntity>

    @Query("SELECT * FROM goal_change_reservations WHERE user_id = :userId ORDER BY changed_at, id")
    suspend fun listAll(userId: String): List<GoalChangeReservationEntity>

    @Query("SELECT * FROM goal_change_reservations WHERE user_id = :userId ORDER BY changed_at, id")
    fun observeAll(userId: String): Flow<List<GoalChangeReservationEntity>>
}

@Dao
interface ConsentRecordDao {
    @Upsert
    suspend fun upsert(record: ConsentRecordEntity)

    @Upsert
    suspend fun upsertAll(records: List<ConsentRecordEntity>)

    @Query("SELECT * FROM consent_records WHERE id = :id")
    suspend fun get(id: String): ConsentRecordEntity?

    @Query("SELECT * FROM consent_records WHERE user_id = :userId AND kind = :kind ORDER BY agreed_at, server_received_at")
    suspend fun listByKind(
        userId: String,
        kind: ConsentKind,
    ): List<ConsentRecordEntity>

    @Query("SELECT * FROM consent_records WHERE user_id = :userId ORDER BY agreed_at, server_received_at")
    suspend fun listAll(userId: String): List<ConsentRecordEntity>

    @Query("DELETE FROM consent_records WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT * FROM consent_records WHERE user_id = :userId ORDER BY agreed_at, server_received_at")
    fun observeAll(userId: String): Flow<List<ConsentRecordEntity>>
}

@Dao
interface PermissionStateDao {
    @Upsert
    suspend fun upsert(state: PermissionStateEntity)

    @Query("SELECT * FROM permission_states WHERE device_id = :deviceId")
    fun observe(deviceId: String): Flow<PermissionStateEntity?>

    @Query("SELECT * FROM permission_states WHERE device_id = :deviceId")
    suspend fun get(deviceId: String): PermissionStateEntity?

    /** 계정 DB를 다시 받을 때 기기 전용 값을 옮겨 두려고 읽는다(S15P31E104-415). */
    @Query("SELECT * FROM permission_states")
    suspend fun all(): List<PermissionStateEntity>

    @Query(
        "UPDATE permission_states SET location = :location, activity = :activity, notification = :notification, " +
            "location_can_request = :locationCanRequest, activity_applicable = :activityApplicable, " +
            "notification_applicable = :notificationApplicable, observed_at = :observedAt WHERE device_id = :deviceId",
    )
    suspend fun updateObserved(
        deviceId: String,
        location: LocationPermission,
        activity: GrantState,
        notification: GrantState,
        locationCanRequest: Boolean,
        activityApplicable: Boolean,
        notificationApplicable: Boolean,
        observedAt: Instant,
    ): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(state: PermissionStateEntity): Long

    @Query("UPDATE permission_states SET battery_guide_seen = 1 WHERE device_id = :deviceId")
    suspend fun markBatteryGuideSeen(deviceId: String): Int

    /**
     * OS에서 읽은 권한 열만 쓰고 저장된 행을 돌려준다. battery_guide_seen은 배터리 안내(US3)가 따로 쓰므로 행이 있으면 건드리지 않는다.
     */
    @Transaction
    suspend fun saveObserved(state: PermissionStateEntity): PermissionStateEntity? {
        val updated =
            with(state) {
                updateObserved(
                    deviceId,
                    location,
                    activity,
                    notification,
                    locationCanRequest,
                    activityApplicable,
                    notificationApplicable,
                    observedAt,
                )
            }
        if (updated == 0) insertIfAbsent(state)
        return get(state.deviceId)
    }
}
