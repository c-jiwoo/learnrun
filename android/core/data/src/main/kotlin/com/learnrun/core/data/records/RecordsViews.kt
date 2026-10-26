package com.learnrun.core.data.records

import androidx.room.Dao
import androidx.room.DatabaseView
import androidx.room.Embedded
import androidx.room.Query
import com.learnrun.core.data.db.entity.run.RunEntity
import kotlinx.coroutines.flow.Flow

internal const val COMPLETED_RECORDS_QUERY = "SELECT * FROM runs WHERE ended_at IS NOT NULL"

/** runs의 PK를 그대로 쓰므로 측정·미전송 기록도 id마다 한 행이다. 진행 중인 기록은 제외한다. */
@DatabaseView(value = COMPLETED_RECORDS_QUERY, viewName = "completed_records")
data class CompletedRecordView(
    @Embedded val run: RunEntity,
)

@Dao
interface CompletedRecordsDao {
    @Query("SELECT * FROM completed_records WHERE user_id = :userId ORDER BY started_at DESC, id DESC")
    suspend fun getAll(userId: String): List<CompletedRecordView>

    @Query("SELECT * FROM completed_records WHERE user_id = :userId ORDER BY started_at DESC, id DESC")
    fun observeAll(userId: String): Flow<List<CompletedRecordView>>
}
