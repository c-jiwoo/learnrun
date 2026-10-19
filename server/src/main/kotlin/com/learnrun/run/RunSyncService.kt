package com.learnrun.run

import com.fasterxml.jackson.databind.ObjectMapper
import com.learnrun.shared.contract.ContractVersion
import com.learnrun.shared.error.ApiException
import com.learnrun.shared.error.ConflictException
import com.learnrun.shared.error.ErrorBody
import com.learnrun.shared.error.ErrorCodes
import com.learnrun.shared.error.ErrorResponse
import com.learnrun.shared.event.RunAreaApplied
import com.learnrun.shared.event.RunSection
import com.learnrun.shared.sync.ChangeEntityType
import com.learnrun.shared.sync.ChangeLogService
import com.learnrun.shared.sync.MutationLedger
import org.springframework.context.ApplicationEventPublisher
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * start를 처음 저장하기 직전에 다른 spec이 검증을 더하는 자리. 같은 트랜잭션 안에서 부른다.
 * US5 T123이 시작 snapshot의 동의 참조(aiConsentId·trainingConsentId)를 서버 이력으로 다시 확인하는 구현을 붙인다.
 * 거절하려면 ApiException(422·409 등)을 던진다. 그 항목만 실패하고 batch의 다른 항목은 계속 처리한다.
 */
interface RunStartVerifier {
    fun verify(
        userId: UUID,
        runId: UUID,
        start: RunStart,
    )
}

/**
 * `POST /me/runs:sync`(openapi RunBatch·BatchResult, data-model 16절).
 * 형식 오류는 batch 전체를 400으로 거절하고, 통과하면 입력 순서대로 항목마다 트랜잭션을 따로 연다.
 * 항목 하나는 멱등 확인 → 영역 revision 비교 → 전이 검사 → 저장 → changeSeq 발급 → RunAreaApplied 발행 순서다.
 * 항목 실패(409·404·422)는 HTTP 200 results에 CONFLICT·REJECTED로 남긴다.
 */
@Service
class RunSyncService(
    private val validator: RunPayloadValidator,
    private val runs: RunEntityRepository,
    private val jdbc: JdbcTemplate,
    private val ledger: MutationLedger,
    private val changeLog: ChangeLogService,
    private val events: ApplicationEventPublisher,
    private val startVerifiers: List<RunStartVerifier>,
    private val objectMapper: ObjectMapper,
    private val clock: Clock,
    transactionManager: PlatformTransactionManager,
) {
    private val transactions = TransactionTemplate(transactionManager)

    fun sync(
        userId: UUID,
        batch: RunBatch,
        traceId: String,
    ): BatchResult {
        val parsed = validator.validate(batch)
        return BatchResult(parsed.map { syncItem(userId, batch.contractVersion, it, traceId) })
    }

    private fun syncItem(
        userId: UUID,
        contractVersion: String,
        item: ParsedMutation,
        traceId: String,
    ): BatchItemResult {
        val m = item.mutation
        return try {
            val result =
                try {
                    applyInTransaction(userId, contractVersion, item)
                } catch (e: DataIntegrityViolationException) {
                    // 같은 계정의 mutation은 MutationLedger가 계정 행을 잠가 차례로 처리한다.
                    // 다른 계정이 같은 runId로 동시에 start하면 둘 다 행이 없다고 읽고 INSERT해 PK가 겹친다.
                    // 한 번 더 처리하면 먼저 커밋된 행이 보여 다른 계정 run(404)이나 같은 값 확인으로 정리된다.
                    if (item.payload !is StartPayload) throw e
                    applyInTransaction(userId, contractVersion, item)
                }
            if (result.duplicate) result.response.copy(status = BatchItemStatus.DUPLICATE) else result.response
        } catch (e: ApiException) {
            val status = if (e.status == HttpStatus.CONFLICT) BatchItemStatus.CONFLICT else BatchItemStatus.REJECTED
            BatchItemResult(
                m.mutationId,
                m.runId,
                status,
                null,
                null,
                null,
                ErrorResponse(ErrorBody(e.code, e.message, traceId, e.details)),
            )
        }
    }

    private fun applyInTransaction(
        userId: UUID,
        contractVersion: String,
        item: ParsedMutation,
    ) = transactions.execute {
        ledger.execute(userId, item.mutation.mutationId, SCOPE, ledgerPayload(item.mutation), BatchItemResult::class.java) {
            apply(userId, contractVersion, item)
        }
    }!!

    // payload 키 순서가 달라도 같은 body로 보도록 Map으로 바꿔 넘긴다(MutationLedger가 키 순서로 정렬해 해시한다).
    private fun ledgerPayload(m: RunMutation): Any = objectMapper.convertValue(m, Map::class.java)

    private fun apply(
        userId: UUID,
        contractVersion: String,
        item: ParsedMutation,
    ): BatchItemResult {
        val m = item.mutation
        val existing = runs.findById(m.runId).orElse(null)
        // 다른 계정의 run은 있다는 것도 알리지 않는다.
        if (existing != null && existing.userId != userId) throw notFound()
        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        val payload = item.payload
        if (payload is StartPayload) return applyStart(userId, contractVersion, m, payload, existing, now)
        val run = existing ?: throw notFound()
        val current = run.sectionRevision(payload.section)
        if (m.baseRevision != current) {
            throw ConflictException(
                ErrorCodes.REVISION_CONFLICT,
                "달리기 기록이 먼저 바뀌었어요. 다시 받아서 합쳐 주세요.",
                mapOf("section" to payload.section.wire, "currentRevision" to current),
            )
        }
        val start = read(run.startSnapshot, RunStart::class.java)
        validator.checkAgainstStart(start, payload)
        val changed =
            when (payload) {
                is TrackingPayload -> applyTracking(run, payload)
                is ReportPayload -> applyReport(run, payload)
                is JudgementPayload -> applyJudgement(run, start, payload)
                is StartPayload -> error("handled above")
            }
        if (!changed) return ack(m, run, payload.section)
        if (contractVersion == ContractVersion.V1_1_0) run.contractVersion = ContractVersion.V1_1_0
        return commit(userId, m, run, payload.section, now)
    }

    private fun applyStart(
        userId: UUID,
        contractVersion: String,
        m: RunMutation,
        payload: StartPayload,
        existing: RunEntity?,
        now: Instant,
    ): BatchItemResult {
        if (existing != null) {
            val stored = read(existing.startSnapshot, RunStart::class.java)
            val start = if ("autoPause" in payload.present) payload.value else payload.value.copy(autoPause = stored.autoPause)
            if (start != stored) {
                throw ConflictException(
                    ErrorCodes.INVALID_TRANSITION,
                    "시작 조건은 처음 저장한 뒤 바꿀 수 없어요.",
                    mapOf("reason" to "START_IMMUTABLE"),
                )
            }
            return ack(m, existing, RunSection.START)
        }
        if (m.baseRevision != 0L) {
            throw ConflictException(
                ErrorCodes.REVISION_CONFLICT,
                "아직 서버에 없는 달리기 기록이에요.",
                mapOf("section" to RunSection.START.wire, "currentRevision" to 0),
            )
        }
        val start = payload.value
        startVerifiers.forEach { it.verify(userId, m.runId, start) }
        val run =
            RunEntity(
                id = m.runId,
                userId = userId,
                contractVersion = contractVersion,
                kind = start.kind.name,
                mode = start.mode.name,
                startedAt = start.startedAt,
                zoneId = start.zoneId,
                localDate = start.localDate,
                belongingWeek = start.belongingWeek,
                startSnapshot = write(start),
                updatedAt = now,
            )
        val result = commit(userId, m, run, RunSection.START, now)
        start.checkIn?.let { insertCheckIn(m.runId, it) }
        return result
    }

    private fun applyTracking(
        run: RunEntity,
        payload: TrackingPayload,
    ): Boolean {
        val before = run.tracking?.let { read(it, Tracking::class.java) }
        val after = keepStored(payload, before)
        val groups = run.supplementedGroups.map { SupplementGroup.valueOf(it) }.toSet()
        when (val change = validator.checkTrackingChange(before, after, groups)) {
            TrackingChange.Unchanged -> return false
            TrackingChange.Replaced -> Unit
            is TrackingChange.Supplemented -> run.supplementedGroups = (groups + change.group).map { it.name }.sorted().toTypedArray()
        }
        run.tracking = write(after)
        run.completed = after.completed
        run.endedAt = after.endedAt
        run.trackingRevision += 1
        return true
    }

    private fun applyReport(
        run: RunEntity,
        payload: ReportPayload,
    ): Boolean {
        val before = run.report?.let { read(it, Report::class.java) }
        val after = keepStored(payload, before)
        if (after == before) return false
        validator.checkReportChange(before, after)
        run.report = write(after)
        run.reportRevision += 1
        return true
    }

    private fun applyJudgement(
        run: RunEntity,
        start: RunStart,
        payload: JudgementPayload,
    ): Boolean {
        val before = run.judgement?.let { read(it, Judgement::class.java) }
        val after = payload.value
        validator.checkJudgementChange(start.kind, before, after)
        if (after == before) return false
        run.judgement = write(after)
        run.judgementStatus = after.status.name
        run.judgementRevision += 1
        return true
    }

    // 1.1.0 선택 필드가 payload에 없으면 저장된 값을 그대로 둔다. 1.0.0 클라이언트의 재전송이 1.1.0 값을 지우지 않게 한다.
    private fun keepStored(
        payload: TrackingPayload,
        before: Tracking?,
    ): Tracking {
        val t = payload.value
        if (before == null) return t

        fun absent(name: String) = name !in payload.present
        return t.copy(
            segments = if (absent("segments")) before.segments else t.segments,
            completed = if (absent("completed")) before.completed else t.completed,
            goalCompletedAt = if (absent("goalCompletedAt")) before.goalCompletedAt else t.goalCompletedAt,
            cadenceValid = if (absent("cadenceValid")) before.cadenceValid else t.cadenceValid,
            trackingRuleVersion = if (absent("trackingRuleVersion")) before.trackingRuleVersion else t.trackingRuleVersion,
            intervalSummary = if (absent("intervalSummary")) before.intervalSummary else t.intervalSummary,
            fatigueEvaluation = if (absent("fatigueEvaluation")) before.fatigueEvaluation else t.fatigueEvaluation,
        )
    }

    private fun keepStored(
        payload: ReportPayload,
        before: Report?,
    ): Report {
        val r = payload.value
        if (before == null) return r

        fun absent(name: String) = name !in payload.present
        return r.copy(
            splitPaceCv = if (absent("splitPaceCv")) before.splitPaceCv else r.splitPaceCv,
            improvement = if (absent("improvement")) before.improvement else r.improvement,
            gapSource = if (absent("gapSource")) before.gapSource else r.gapSource,
            elevationProfile = if (absent("elevationProfile")) before.elevationProfile else r.elevationProfile,
        )
    }

    private fun commit(
        userId: UUID,
        m: RunMutation,
        run: RunEntity,
        section: RunSection,
        now: Instant,
    ): BatchItemResult {
        if (section == RunSection.START) run.startRevision += 1
        run.revision += 1
        run.updatedAt = now
        // 하위 표가 FK로 runs를 참조하고 JDBC로 쓰므로 먼저 flush한다.
        runs.saveAndFlush(run)
        if (section == RunSection.REPORT) run.report?.let { upsertReportRows(run.id, read(it, Report::class.java)) }
        changeLog.append(userId, ChangeEntityType.RUN, run.id, run.revision, now)
        // 소비자는 AFTER_COMMIT으로만 받는다. 롤백되면 전달되지 않는다.
        events.publishEvent(RunAreaApplied(this, userId, run.id, section, run.revision))
        return ack(m, run, section)
    }

    private fun ack(
        m: RunMutation,
        run: RunEntity,
        section: RunSection,
    ) = BatchItemResult(m.mutationId, run.id, BatchItemStatus.APPLIED, run.revision, run.sectionRevision(section), run.updatedAt, null)

    // check_ins는 run과 1:1이고 start와 함께 한 번만 쓴다(data-model 12절).
    private fun insertCheckIn(
        runId: UUID,
        c: CheckIn,
    ) {
        jdbc.update(
            "INSERT INTO check_ins (run_id, pain, pain_area, pain_areas, fatigue, recorded_at) VALUES (?, ?, ?, ?, ?, ?)",
        ) { ps ->
            ps.setObject(1, runId)
            ps.setBoolean(2, c.pain)
            ps.setString(3, c.painArea)
            ps.setArray(4, ps.connection.createArrayOf("text", c.painAreas.toTypedArray()))
            ps.setInt(5, c.fatigue)
            ps.setObject(6, c.recordedAt.atOffset(ZoneOffset.UTC))
        }
    }

    // 칼로리 근거·목표 거리 실측은 계산했을 때만 행이 있다(data-model 7·8절). report는 비어 있던 값만 채우므로 지우지 않는다.
    private fun upsertReportRows(
        runId: UUID,
        r: Report,
    ) {
        r.calories?.let { c ->
            jdbc.update(
                """
                INSERT INTO run_calorie_estimates
                    (run_id, weight_kg, weight_source, moving_ms, pace_sec_per_km, met_version, calories_kcal, calculated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (run_id) DO UPDATE SET
                    weight_kg = EXCLUDED.weight_kg, weight_source = EXCLUDED.weight_source, moving_ms = EXCLUDED.moving_ms,
                    pace_sec_per_km = EXCLUDED.pace_sec_per_km, met_version = EXCLUDED.met_version,
                    calories_kcal = EXCLUDED.calories_kcal, calculated_at = EXCLUDED.calculated_at
                """.trimIndent(),
                runId,
                c.weightKg.toBigDecimal(),
                c.weightSource.name,
                c.movingMs,
                c.paceSecPerKm,
                c.metVersion,
                c.caloriesKcal,
                c.calculatedAt.atOffset(ZoneOffset.UTC),
            )
        }
        r.targetDistanceMeasurement?.let { t ->
            jdbc.update(
                """
                INSERT INTO run_target_distance_measurements
                    (run_id, target_distance_meters, moving_ms, reached_at, calculated_at, rule_version)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (run_id) DO UPDATE SET
                    target_distance_meters = EXCLUDED.target_distance_meters, moving_ms = EXCLUDED.moving_ms,
                    reached_at = EXCLUDED.reached_at, calculated_at = EXCLUDED.calculated_at, rule_version = EXCLUDED.rule_version
                """.trimIndent(),
                runId,
                t.targetDistanceMeters,
                t.movingMs,
                t.reachedAt.atOffset(ZoneOffset.UTC),
                t.calculatedAt.atOffset(ZoneOffset.UTC),
                t.ruleVersion,
            )
        }
    }

    private fun write(value: Any): String = objectMapper.writeValueAsString(value)

    private fun <T> read(
        json: String,
        type: Class<T>,
    ): T = objectMapper.readValue(json, type)

    private fun notFound() = ApiException(HttpStatus.NOT_FOUND, ErrorCodes.NOT_FOUND, "달리기 기록을 찾을 수 없어요.")

    companion object {
        const val SCOPE = "runs:sync"
    }
}
