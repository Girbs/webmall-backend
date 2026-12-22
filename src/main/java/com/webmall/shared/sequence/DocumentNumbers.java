package com.webmall.shared.sequence;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * Human-readable document numbers such as RCV-2026-000001, one counter per company, type and year. The counter row
 * is locked until the caller's transaction ends, so numbers are unique, increasing and never skipped (a rolled back
 * document gives its number back).
 */
@Service
public class DocumentNumbers {

    private final DocumentSequenceRepository sequences;

    public DocumentNumbers(DocumentSequenceRepository sequences) {
        this.sequences = sequences;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public String next(Long companyId, String prefix) {
        int year = LocalDate.now(ZoneOffset.UTC).getYear();
        sequences.insertIfAbsent(companyId, prefix, year);
        DocumentSequence sequence = sequences.findForUpdate(companyId, prefix, year).orElseThrow();
        sequence.setCurrentNumber(sequence.getCurrentNumber() + 1);
        sequences.saveAndFlush(sequence);
        return String.format("%s-%d-%06d", prefix, year, sequence.getCurrentNumber());
    }
}
