package com.tomato.live.common.transaction;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * "Do this AFTER the database transaction has been committed."
 *
 * Use it for side effects that tell the outside world about a change (queue an
 * order for dispatch, push a live update to a customer). If we did them before
 * the commit, the other side could look at the database and still see the OLD
 * data. And if the transaction then failed, we would have announced a change
 * that never happened.
 *
 * With no transaction running (for example in a plain unit test) the action
 * simply runs straight away.
 */
public final class AfterCommit {

    private AfterCommit() {
    }

    public static void run(Runnable action) {

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            action.run();
                        }
                    });
        } else {
            action.run();
        }
    }
}
