package com.learnrun.shared.sync;

import org.springframework.transaction.support.TransactionSynchronizationManager;

final class Transactions {
  private Transactions() {}

  static void requireTransaction() {
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException("must run inside a transaction");
    }
  }
}
