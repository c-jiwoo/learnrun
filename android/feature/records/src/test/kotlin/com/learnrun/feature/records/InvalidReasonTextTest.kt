package com.learnrun.feature.records

import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.records.RecordAssessment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

// 기록 목록·상세에 003 무효 사유 코드(SHORT_MOVING_TIME 등)가 그대로 나오지 않게 한다(QA F28·F29).
class InvalidReasonTextTest {
    @Test
    fun `003 무효 사유 코드를 사용자 말로 바꾼다`() {
        assertEquals("위치 권한 꺼짐", invalidReasonText("PERMISSION_REVOKED"))
        assertEquals("위치 신호 약함", invalidReasonText("POOR_GPS"))
        assertEquals("달린 시간 10분 미만", invalidReasonText("SHORT_MOVING_TIME"))
        assertEquals("달린 거리 300m 미만", invalidReasonText("SHORT_DISTANCE"))
    }

    @Test
    fun `모르는 코드는 원인을 단정하지 않는 문구로, 값이 없으면 사유 정보 없음으로 보인다`() {
        assertEquals("기타 사유", invalidReasonText("APP_EXIT"))
        assertEquals("사유 정보 없음", invalidReasonText(null))
    }

    @Test
    fun `무효 측정 줄에 코드가 그대로 남지 않는다`() {
        val text = assessmentText(sample(invalidReason = "SHORT_MOVING_TIME"))

        assertEquals("무효 · 달린 시간 10분 미만", text)
        assertFalse(text.orEmpty().contains("SHORT_MOVING_TIME"))
    }

    @Test
    fun `유효 측정은 종류 표시와 겹치는 줄을 두지 않는다`() {
        val valid = RecordAssessment(type = MeasurementType.FIRST, valid = true, invalidReason = null, ladderChoice = null)

        assertNull(assessmentText(valid))
    }

    private fun sample(invalidReason: String?) =
        RecordAssessment(type = MeasurementType.FIRST, valid = false, invalidReason = invalidReason, ladderChoice = null)
}
