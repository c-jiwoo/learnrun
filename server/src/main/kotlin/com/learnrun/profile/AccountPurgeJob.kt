package com.learnrun.profile

import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.ZoneOffset

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class SchedulingConfig

/**
 * purgeAt이 지난 삭제 대기 계정의 개인 데이터를 지운다(FR-004, data-model 1절).
 * users 행을 지우면 사용자 소유 표는 FK cascade로 함께 지워지고, 그 뒤로는 같은 Google subject로 새로 가입할 수 있다.
 * 백업·개인 로그 삭제는 운영 절차가 맡는다.
 */
@Component
class AccountPurgeJob(
    private val jdbc: JdbcTemplate,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(cron = "\${learnrun.account-purge.cron:0 0 * * * *}", zone = "UTC")
    @Transactional
    fun run() {
        val purged = purgeDue()
        if (purged > 0) log.info("삭제 기한이 지난 계정 {}개를 지웠어요", purged)
    }

    /** 지운 계정 수. 끝난 가입 challenge도 함께 정리한다. */
    @Transactional
    fun purgeDue(): Int {
        val now = clock.instant().atOffset(ZoneOffset.UTC)
        val purged = jdbc.update("DELETE FROM users WHERE status = 'DELETION_PENDING' AND purge_at <= ?", now)
        jdbc.update("DELETE FROM auth_challenges WHERE expires_at <= ?", now)
        jdbc.update("DELETE FROM deletion_challenges WHERE expires_at <= ?", now)
        return purged
    }
}
