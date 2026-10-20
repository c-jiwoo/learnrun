package com.learnrun.support;

import com.learnrun.shared.event.AccountDeletionRequested;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.transaction.event.TransactionalEventListener;

/** 커밋 뒤 전달된 계정 삭제 이벤트를 모은다. */
public class DeletionEventCollector {
  private final List<AccountDeletionRequested> events = new CopyOnWriteArrayList<>();

  public List<AccountDeletionRequested> getEvents() {
    return events;
  }

  @TransactionalEventListener
  public void on(AccountDeletionRequested event) {
    events.add(event);
  }
}
