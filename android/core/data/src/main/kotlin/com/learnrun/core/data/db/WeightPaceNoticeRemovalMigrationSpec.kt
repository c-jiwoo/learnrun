package com.learnrun.core.data.db

import androidx.room.DeleteTable
import androidx.room.migration.AutoMigrationSpec

/**
 * 29→30: 나의 기록 주간 감량 속도 안내(011 FR-026) 제거(S15P31E104-622). 안내를 보여 준 주를 남기던 weight_pace_notices 표를 지운다.
 * 체중 기록 원본(weight_records)과 추이 그래프는 그대로다.
 */
@DeleteTable.Entries(
    DeleteTable(tableName = "weight_pace_notices"),
)
class WeightPaceNoticeRemovalMigrationSpec : AutoMigrationSpec
