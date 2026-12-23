package com.webmall.inventory.service;

import com.webmall.inventory.domain.Reception;
import com.webmall.inventory.domain.ReceptionLine;
import com.webmall.inventory.domain.ReceptionSource;
import com.webmall.inventory.domain.ReceptionStatus;
import com.webmall.inventory.repository.ReceptionRepository;
import com.webmall.shared.sequence.DocumentNumbers;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * How the system itself brings stock into a branch: the destination of a transfer and the surplus found by a stock
 * count. It records an already POSTED reception whose source says why the stock appeared, so stock can only ever
 * enter a branch through a reception line. Callers check permissions and business rules first; this only writes.
 */
@Service
public class GeneratedReceptions {

    /** One lot to create: where it came from is already known, so quantity and cost are taken as they are. */
    public record NewLot(Long productId, Long supplierId, BigDecimal quantity, BigDecimal unitCost, String lotCode,
                         LocalDate expiryDate) {
    }

    private static final String PREFIX = "RCV";

    private final ReceptionRepository receptions;
    private final DocumentNumbers numbers;

    public GeneratedReceptions(ReceptionRepository receptions, DocumentNumbers numbers) {
        this.receptions = receptions;
        this.numbers = numbers;
    }

    /** The created lots, in the same order as {@code lots}, with their ids assigned. */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<ReceptionLine> post(Long companyId, Long branchId, ReceptionSource source, String notes,
                                    List<NewLot> lots) {
        Reception reception = new Reception();
        reception.setCompanyId(companyId);
        reception.setBranchId(branchId);
        reception.setReference(numbers.next(companyId, PREFIX));
        reception.setSourceType(source);
        reception.setStatus(ReceptionStatus.POSTED);
        reception.setReceivedAt(Instant.now());
        reception.setNotes(notes);
        for (NewLot lot : lots) {
            ReceptionLine line = new ReceptionLine();
            line.setCompanyId(companyId);
            line.setBranchId(branchId);
            line.setProductId(lot.productId());
            line.setSupplierId(lot.supplierId());
            line.setQuantityReceived(lot.quantity());
            line.setUnitCost(lot.unitCost());
            line.setLotCode(lot.lotCode());
            line.setExpiryDate(lot.expiryDate());
            reception.addLine(line);
        }
        return receptions.saveAndFlush(reception).getLines();
    }
}
