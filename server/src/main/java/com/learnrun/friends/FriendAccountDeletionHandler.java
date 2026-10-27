package com.learnrun.friends;

import com.learnrun.shared.event.AccountDeletionRequested;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 계정 삭제 요청 즉시 친구 데이터를 지운다(T033, research R11). 30일 뒤 purge를 기다리면 상대 목록에 그동안 남기 때문이다. 친구 관계·요청·차단은
 * 양방향 모두, 코드와 push 기기는 그 사용자 것만 지운다. 이 처리가 실패해도 모든 친구 조회가 ACTIVE 계정만 보므로 목록과 알림에서는 빠진다. 남은 알림 판정
 * 기록은 purge의 FK cascade가 지운다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FriendAccountDeletionHandler {
  private final JdbcTemplate jdbc;

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void onDeletionRequested(AccountDeletionRequested event) {
    UUID userId = event.getUserId();
    jdbc.update("DELETE FROM friendships WHERE user_a = ? OR user_b = ?", userId, userId);
    jdbc.update(
        "DELETE FROM friend_requests WHERE requester_id = ? OR addressee_id = ?", userId, userId);
    jdbc.update("DELETE FROM friend_blocks WHERE blocker_id = ? OR blocked_id = ?", userId, userId);
    jdbc.update("DELETE FROM friend_codes WHERE user_id = ?", userId);
    // 삭제 대기 계정의 기기로 친구 알림이 가지 않게 한다(Phase 6).
    jdbc.update("DELETE FROM push_devices WHERE user_id = ?", userId);
    log.info("friend data deleted for account deletion");
  }
}
