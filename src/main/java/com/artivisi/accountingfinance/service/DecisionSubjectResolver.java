package com.artivisi.accountingfinance.service;

import com.artivisi.accountingfinance.entity.ChartOfAccount;
import com.artivisi.accountingfinance.entity.FiscalAdjustment;
import com.artivisi.accountingfinance.entity.TaxFiling;
import com.artivisi.accountingfinance.entity.Transaction;
import com.artivisi.accountingfinance.enums.DecisionSubjectType;
import com.artivisi.accountingfinance.repository.ChartOfAccountRepository;
import com.artivisi.accountingfinance.repository.FiscalAdjustmentRepository;
import com.artivisi.accountingfinance.repository.TaxFilingRepository;
import com.artivisi.accountingfinance.repository.TransactionRepository;
import com.artivisi.accountingfinance.service.TaxFilingCheckService.LineCode;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves the subject of a decision request (issue #69): its label, a link to it and a fingerprint of its state. A
 * request records the fingerprint when created or revised; an answer is refused when the subject's current
 * fingerprint differs, because the consultant answered against data that has since changed.
 */
@Component
@RequiredArgsConstructor
public class DecisionSubjectResolver {

    private static final Pattern CHECK_LINE_REF = Pattern.compile("^(\\d{4}-\\d{2})/([A-Z0-9_]+)$");

    private final TransactionRepository transactionRepository;
    private final ChartOfAccountRepository chartOfAccountRepository;
    private final FiscalAdjustmentRepository fiscalAdjustmentRepository;
    private final TaxFilingRepository taxFilingRepository;
    private final TaxFilingCheckService taxFilingCheckService;

    public record Subject(String label, String url, String fingerprint) {}

    public Subject resolve(DecisionSubjectType type, UUID id, String ref) {
        if (type == null) {
            throw new IllegalArgumentException("subjectType wajib diisi");
        }
        if (type == DecisionSubjectType.TAX_CHECK_LINE) {
            if (ref == null || ref.isBlank() || id != null) {
                throw new IllegalArgumentException("Subjek TAX_CHECK_LINE menggunakan subjectRef YYYY-MM/LINE_CODE, tanpa subjectId");
            }
            return checkLine(ref.trim());
        }
        if (id == null || (ref != null && !ref.isBlank())) {
            throw new IllegalArgumentException("Subjek " + type + " menggunakan subjectId, tanpa subjectRef");
        }
        return switch (type) {
            case TRANSACTION -> transaction(id);
            case ACCOUNT -> account(id);
            case FISCAL_ADJUSTMENT -> fiscalAdjustment(id);
            case TAX_FILING -> taxFiling(id);
            case TAX_CHECK_LINE -> throw new IllegalStateException("unreachable");
        };
    }

    private Subject transaction(UUID id) {
        Transaction t = transactionRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Transaksi tidak ditemukan: " + id));
        String number = t.getTransactionNumber() != null ? t.getTransactionNumber() : "Draft " + t.getTransactionDate();
        return new Subject(number + " - " + t.getDescription(), "/transactions/" + id,
                "TRANSACTION|" + t.getStatus() + "|" + t.getRowVersion());
    }

    private Subject account(UUID id) {
        ChartOfAccount a = chartOfAccountRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Akun tidak ditemukan: " + id));
        return new Subject(a.getAccountCode() + " " + a.getAccountName(), "/accounts/" + id,
                "ACCOUNT|" + a.getActive() + "|" + a.getRowVersion());
    }

    private Subject fiscalAdjustment(UUID id) {
        FiscalAdjustment f = fiscalAdjustmentRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Koreksi fiskal tidak ditemukan: " + id));
        return new Subject("Koreksi fiskal " + f.getYear() + " - " + f.getDescription(),
                "/reports/rekonsiliasi-fiskal?year=" + f.getYear(),
                "FISCAL_ADJUSTMENT|" + f.getStatus() + "|" + plain(f.getAmount()) + "|" + f.getUpdatedAt());
    }

    private Subject taxFiling(UUID id) {
        TaxFiling f = taxFilingRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Pelaporan pajak tidak ditemukan: " + id));
        String period = f.getPeriodMonth() == null ? String.valueOf(f.getPeriodYear())
                : YearMonth.of(f.getPeriodYear(), f.getPeriodMonth()).toString();
        return new Subject("SPT " + f.getTaxType() + " " + period + " pembetulan " + f.getPembetulanNo(),
                "/reports/spt-checklist?year=" + f.getPeriodYear(),
                "TAX_FILING|" + f.getStatus() + "|" + f.getUpdatedAt());
    }

    /** The line's status and its three amounts: a new journal, filing or Coretax import that moves them changes it. */
    private Subject checkLine(String ref) {
        Matcher m = CHECK_LINE_REF.matcher(ref);
        if (!m.matches()) {
            throw new IllegalArgumentException("subjectRef harus YYYY-MM/LINE_CODE: " + ref);
        }
        YearMonth period;
        LineCode code;
        try {
            period = YearMonth.parse(m.group(1));
            code = LineCode.valueOf(m.group(2));
        } catch (DateTimeParseException | IllegalArgumentException e) {
            throw new IllegalArgumentException("subjectRef tidak dikenal: " + ref, e);
        }
        TaxFilingCheckService.Line line = taxFilingCheckService.check(period).lines().stream()
                .filter(l -> l.code() == code).findFirst()
                .orElseThrow(() -> new IllegalStateException("Baris " + code + " tidak ada pada pemeriksaan " + period));
        return new Subject("Pemeriksaan pajak " + period + " - " + line.label(),
                "/reports/tax-check?period=" + period + "#line-" + code.name(),
                "TAX_CHECK_LINE|" + line.status() + "|" + plain(line.bookAmount()) + "|" + plain(line.reportedAmount())
                        + "|" + plain(line.djpAmount()));
    }

    private static String plain(BigDecimal value) {
        return value == null ? "-" : value.stripTrailingZeros().toPlainString();
    }
}
