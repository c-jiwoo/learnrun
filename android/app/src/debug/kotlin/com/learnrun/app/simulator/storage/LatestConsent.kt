package com.learnrun.app.simulator.storage

import com.learnrun.core.data.db.entity.ConsentRecordEntity
import com.learnrun.core.domain.model.consent.ConsentKind
import java.time.Instant

/**
 * 반영 모드 가상 시작 시각의 하한(015 T131). 서버가 run 시작 시각과 비교하는 AI 리포트·학습 동의 가운데 철회하지 않은 것의
 * 가장 늦은 동의 시각이다. 없으면 null이다.
 */
internal fun latestActiveConsentAt(records: List<ConsentRecordEntity>): Instant? =
    records
        .filter { it.kind in START_CHECKED && it.withdrawnAt == null }
        .maxOfOrNull { it.agreedAt }

private val START_CHECKED = setOf(ConsentKind.AI_FEEDBACK, ConsentKind.TRAINING)
