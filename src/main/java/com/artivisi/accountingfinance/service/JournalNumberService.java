package com.artivisi.accountingfinance.service;

import com.artivisi.accountingfinance.entity.TransactionSequence;
import com.artivisi.accountingfinance.repository.TransactionSequenceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The one source of {@code JE-YYYY-NNNN} numbers: the {@code JOURNAL} row of
 * {@code transaction_sequences} for the year, locked for the caller's transaction.
 */
@Service
@RequiredArgsConstructor
public class JournalNumberService {

    static final String SEQUENCE_TYPE = "JOURNAL";
    static final String PREFIX = "JE";

    private final TransactionSequenceRepository transactionSequenceRepository;

    /** Next number of the year the transaction is dated in. */
    @Transactional(propagation = Propagation.MANDATORY)
    public String next(int year) {
        TransactionSequence sequence = transactionSequenceRepository
                .findBySequenceTypeAndYearForUpdate(SEQUENCE_TYPE, year)
                .orElseGet(() -> {
                    TransactionSequence created = new TransactionSequence();
                    created.setSequenceType(SEQUENCE_TYPE);
                    created.setPrefix(PREFIX);
                    created.setYear(year);
                    created.setLastNumber(0);
                    return transactionSequenceRepository.save(created);
                });

        String number = sequence.getNextNumber();
        transactionSequenceRepository.save(sequence);
        return number;
    }
}
