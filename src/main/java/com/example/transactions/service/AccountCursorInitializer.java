package com.example.transactions.service;

import com.example.transactions.model.SequenceCursor;
import com.example.transactions.repository.SequenceCursorRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Creates the account mutex row in an independent transaction so concurrent first submissions can race safely. */
@Service
public class AccountCursorInitializer {
    private final SequenceCursorRepository cursors;

    public AccountCursorInitializer(SequenceCursorRepository cursors) {
        this.cursors = cursors;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void ensureExists(String accountId) {
        if (!cursors.existsById(accountId)) {
            cursors.saveAndFlush(new SequenceCursor(accountId));
        }
    }
}
