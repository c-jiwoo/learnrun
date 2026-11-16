package com.learnrun.core.data.db

import androidx.room.DeleteColumn
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 30→31: 온보딩 맞춤 질문("쉬지 않고 얼마나 달릴 수 있어요?") 제거(S15P31E104-622). 프로필의 답(분)과 진행 상태의 선택지 열을 지운다.
 * 질문 단계(RUN_ANSWER)가 없어져 그 단계까지 저장한 진행 상태는 경험 단계까지 저장한 것으로 바꾼다. 다시 들어오면 목표부터 이어 간다.
 * 보내지 않은 온보딩 outbox 본문의 lastSavedStep도 같이 바꾼다. runAnswerChoice 키는 보낼 때 다시 직렬화하며 빠지고,
 * 프로필 patch에 남은 continuousRunAnswerMinutes는 서버(V55)가 받아서 버린다.
 */
@DeleteColumn.Entries(
    DeleteColumn(tableName = "user_profiles", columnName = "continuous_run_answer_minutes"),
    DeleteColumn(tableName = "onboarding_progress", columnName = "run_answer_choice"),
)
class RunAnswerRemovalMigrationSpec : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE onboarding_progress SET last_saved_step = 'EXPERIENCE' WHERE last_saved_step = 'RUN_ANSWER'")
        db.execSQL(
            """
            UPDATE outbox SET payload = REPLACE(payload, '"lastSavedStep":"RUN_ANSWER"', '"lastSavedStep":"EXPERIENCE"')
            WHERE kind = 'REGISTERED' AND section = 'ONBOARDING_PROGRESS'
            """.trimIndent(),
        )
    }
}
