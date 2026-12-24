package com.artivisi.accountingfinance.service;

import com.artivisi.accountingfinance.entity.FiscalPeriod;
import com.artivisi.accountingfinance.enums.FiscalPeriodStatus;
import com.artivisi.accountingfinance.enums.TransactionStatus;
import com.artivisi.accountingfinance.repository.FiscalPeriodRepository;
import com.artivisi.accountingfinance.repository.TransactionRepository;
import com.artivisi.accountingfinance.security.CurrentUser;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneId;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FiscalPeriodService {

    private final FiscalPeriodRepository fiscalPeriodRepository;
    private final TransactionRepository transactionRepository;

    public FiscalPeriod findById(UUID id) {
        return fiscalPeriodRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Fiscal period not found with id: " + id));
    }

    public Optional<FiscalPeriod> findByYearAndMonth(Integer year, Integer month) {
        return fiscalPeriodRepository.findByYearAndMonth(year, month);
    }

    public Optional<FiscalPeriod> findByDate(LocalDate date) {
        return fiscalPeriodRepository.findByDate(date);
    }

    public Page<FiscalPeriod> findAll(Pageable pageable) {
        return fiscalPeriodRepository.findAllOrderByYearMonthDesc(pageable);
    }

    public Page<FiscalPeriod> findByFilters(Integer year, FiscalPeriodStatus status, Pageable pageable) {
        return fiscalPeriodRepository.findByFilters(year, status, pageable);
    }

    public List<FiscalPeriod> findByYear(Integer year) {
        return fiscalPeriodRepository.findByYear(year);
    }

    public List<FiscalPeriod> findOpenPeriods() {
        return fiscalPeriodRepository.findOpenPeriods();
    }

    public List<Integer> findDistinctYears() {
        return fiscalPeriodRepository.findDistinctYears();
    }

    @Transactional
    public FiscalPeriod create(Integer year, Integer month) {
        if (fiscalPeriodRepository.existsByYearAndMonth(year, month)) {
            throw new IllegalArgumentException(String.format("Periode fiskal %04d-%02d sudah ada", year, month));
        }

        FiscalPeriod period = new FiscalPeriod();
        period.setYear(year);
        period.setMonth(month);
        period.setStatus(FiscalPeriodStatus.OPEN);

        return fiscalPeriodRepository.save(period);
    }

    @Transactional
    public FiscalPeriod getOrCreate(Integer year, Integer month) {
        return fiscalPeriodRepository.findByYearAndMonth(year, month)
                .orElseGet(() -> {
                    FiscalPeriod period = new FiscalPeriod();
                    period.setYear(year);
                    period.setMonth(month);
                    period.setStatus(FiscalPeriodStatus.OPEN);
                    return fiscalPeriodRepository.save(period);
                });
    }

    @Transactional
    public FiscalPeriod closeMonth(UUID id, String notes) {
        FiscalPeriod period = findById(id);

        if (!period.canCloseMonth()) {
            throw new IllegalStateException("Cannot close month for period with status: " + period.getStatus());
        }

        long draftCount = transactionRepository.countByStatusAndTransactionDateBetween(
                TransactionStatus.DRAFT, period.getStartDate(), period.getEndDate());
        if (draftCount > 0) {
            throw new IllegalStateException("Tidak dapat menutup periode " + period.getPeriodDisplayName() +
                    ". Masih ada " + draftCount + " transaksi draft yang belum diposting.");
        }

        period.setStatus(FiscalPeriodStatus.MONTH_CLOSED);
        period.setMonthClosedAt(LocalDateTime.now(ZoneId.systemDefault()));
        period.setMonthClosedBy(getCurrentUsername());
        if (notes != null && !notes.isBlank()) {
            period.setNotes(notes);
        }

        return fiscalPeriodRepository.save(period);
    }

    @Transactional
    public FiscalPeriod fileTax(UUID id, String notes) {
        FiscalPeriod period = findById(id);

        if (!period.canFileTax()) {
            throw new IllegalStateException("Cannot file tax for period with status: " + period.getStatus() +
                    ". Period must be in MONTH_CLOSED status.");
        }

        period.setStatus(FiscalPeriodStatus.TAX_FILED);
        period.setTaxFiledAt(LocalDateTime.now(ZoneId.systemDefault()));
        period.setTaxFiledBy(getCurrentUsername());
        if (notes != null && !notes.isBlank()) {
            period.setNotes(notes);
        }

        return fiscalPeriodRepository.save(period);
    }

    @Transactional
    public FiscalPeriod reopen(UUID id, String reason) {
        FiscalPeriod period = findById(id);

        if (!period.canReopen()) {
            throw new IllegalStateException("Cannot reopen period with status: " + period.getStatus() +
                    ". Only MONTH_CLOSED periods can be reopened.");
        }

        period.setStatus(FiscalPeriodStatus.OPEN);
        period.setMonthClosedAt(null);
        period.setMonthClosedBy(null);
        period.setNotes(reason);

        return fiscalPeriodRepository.save(period);
    }

    /** False when the month is closed or filed, and when it has no fiscal period. */
    public boolean isPeriodOpenForPosting(LocalDate date) {
        return findByDate(date).filter(FiscalPeriod::canPostJournalEntry).isPresent();
    }

    /** The month's fiscal period must exist and be open; a month without a period is refused. */
    public void validatePeriodOpenForPosting(LocalDate date) {
        FiscalPeriod period = requirePeriod(date);
        if (!period.canPostJournalEntry()) {
            throw new IllegalStateException("Cannot post journal entry. Fiscal period " +
                    period.getPeriodDisplayName() + " is " + period.getStatus().getIndonesianName());
        }
    }

    public FiscalPeriod requirePeriod(LocalDate date) {
        return findByDate(date).orElseThrow(() -> new IllegalStateException(missingPeriodMessage(date)));
    }

    public static String missingPeriodMessage(LocalDate date) {
        FiscalPeriod missing = new FiscalPeriod();
        missing.setYear(date.getYear());
        missing.setMonth(date.getMonthValue());
        return "Periode fiskal " + missing.getPeriodDisplayName()
                + " belum dibuat. Buat di Master Data > Periode Fiskal, lalu ulangi.";
    }

    /**
     * A void removes the transaction from every report of its period, so it is refused once
     * that period is closed or filed. The correction is a new journal in an open period.
     */
    public void validatePeriodOpenForVoid(LocalDate date) {
        Optional<FiscalPeriod> period = findByDate(date);
        if (period.isPresent() && !period.get().canPostJournalEntry()) {
            throw new IllegalStateException("Transaksi tidak dapat dibatalkan: periode "
                    + period.get().getPeriodDisplayName() + " berstatus "
                    + period.get().getStatus().getIndonesianName()
                    + ". Catat jurnal koreksi di periode yang masih terbuka.");
        }
    }

    public long countByStatus(FiscalPeriodStatus status) {
        return fiscalPeriodRepository.countByStatus(status);
    }

    private String getCurrentUsername() {
        return CurrentUser.name();
    }
}
