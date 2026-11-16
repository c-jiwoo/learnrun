package com.learnrun.core.data.db

import androidx.room.DeleteColumn
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 32→33: 맞바람 구간(006 FR-035 HEADWIND) 저장 제거(S15P31E104-622). 구간 표의 맞바람 전용 열을 지우고 이미 저장된 HEADWIND 구간을 지운다.
 * 맞바람 구간은 이동 시간·거리·판정에 쓰이지 않아 지워도 기록 값은 그대로다. 달리는 중 맞바람 음성 안내는 남는다.
 * 보내지 않은 run outbox 본문에 HEADWIND 구간이 남아 있어도 서버(V59)가 받아서 버리므로 본문은 고치지 않는다.
 */
@DeleteColumn.Entries(
    DeleteColumn(tableName = "run_segments", columnName = "heading_degrees"),
    DeleteColumn(tableName = "run_segments", columnName = "headwind_mps"),
    DeleteColumn(tableName = "run_segments", columnName = "announced"),
)
class HeadwindSegmentRemovalMigrationSpec : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.execSQL("DELETE FROM run_segments WHERE kind = 'HEADWIND'")
    }
}
