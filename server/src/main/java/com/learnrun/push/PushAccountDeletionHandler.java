package com.learnrun.push;

import com.learnrun.shared.event.AccountDeletionRequested;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** 계정 삭제 요청 즉시 그 사용자의 push 기기를 지운다. 30일 뒤 purge 전까지 삭제 대기 계정으로 알림이 가지 않게 한다. */
@Component
@RequiredArgsConstructor
public class PushAccountDeletionHandler {
  private final JdbcTemplate jdbc;

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void onDeletionRequested(AccountDeletionRequested event) {
    jdbc.update("DELETE FROM push_devices WHERE user_id = ?", event.getUserId());
  }
}
