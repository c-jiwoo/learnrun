package com.learnrun.run

import com.learnrun.shared.event.RunSection
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * `runs` 행(V2·V4·V20). 조회 키·상태는 열, 영역 값은 [RunPayloadValidator]를 통과한 JSONB 문자열이다.
 * completed·ended_at·judgement_status는 JSONB에서 뽑은 조회용 사본이라 영역을 쓸 때 함께 맞춘다.
 */
@Entity
@Table(name = "runs")
class RunEntity(
    @Id
    val id: UUID,
    @Column(name = "user_id", nullable = false, updatable = false)
    val userId: UUID,
    @Column(name = "contract_version", nullable = false)
    var contractVersion: String,
    @Column(nullable = false, updatable = false)
    val kind: String,
    @Column(nullable = false, updatable = false)
    val mode: String,
    @Column(name = "started_at", nullable = false, updatable = false)
    val startedAt: Instant,
    @Column(name = "zone_id", nullable = false, updatable = false)
    val zoneId: String,
    @Column(name = "local_date", nullable = false, updatable = false)
    val localDate: LocalDate,
    @Column(name = "belonging_week", nullable = false, updatable = false)
    val belongingWeek: LocalDate,
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "start_snapshot", nullable = false, updatable = false)
    val startSnapshot: String,
    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant,
) {
    @Column(name = "judgement_status", nullable = false)
    var judgementStatus: String = JudgementStatus.PENDING.name

    @JdbcTypeCode(SqlTypes.JSON)
    var tracking: String? = null

    @JdbcTypeCode(SqlTypes.JSON)
    var report: String? = null

    @JdbcTypeCode(SqlTypes.JSON)
    var judgement: String? = null

    @Column(name = "start_revision", nullable = false)
    var startRevision: Long = 0

    @Column(name = "tracking_revision", nullable = false)
    var trackingRevision: Long = 0

    @Column(name = "report_revision", nullable = false)
    var reportRevision: Long = 0

    @Column(name = "judgement_revision", nullable = false)
    var judgementRevision: Long = 0

    @Column(nullable = false)
    var revision: Long = 0

    var completed: Boolean? = null

    @Column(name = "ended_at")
    var endedAt: Instant? = null

    // 종료 뒤 적용한 tracking 보충 묶음(SupplementGroup 이름).
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "supplemented_groups", nullable = false)
    var supplementedGroups: Array<String> = emptyArray()

    fun sectionRevision(section: RunSection): Long =
        when (section) {
            RunSection.START -> startRevision
            RunSection.TRACKING -> trackingRevision
            RunSection.REPORT -> reportRevision
            RunSection.JUDGEMENT -> judgementRevision
        }
}

interface RunEntityRepository : JpaRepository<RunEntity, UUID> {
    fun findByIdAndUserId(
        id: UUID,
        userId: UUID,
    ): RunEntity?

    fun findByUserIdAndIdIn(
        userId: UUID,
        ids: Collection<UUID>,
    ): List<RunEntity>
}
