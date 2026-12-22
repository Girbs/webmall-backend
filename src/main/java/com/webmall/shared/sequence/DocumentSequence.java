package com.webmall.shared.sequence;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Last number issued for one document type of one company in one year. Changed only under a row lock. */
@Entity
@Table(name = "document_sequence")
@Getter
@Setter
@NoArgsConstructor
public class DocumentSequence {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Column(name = "doc_type", nullable = false, updatable = false, length = 10)
    private String docType;

    @Column(name = "seq_year", nullable = false, updatable = false)
    private int seqYear;

    @Column(name = "current_number", nullable = false)
    private long currentNumber;
}
