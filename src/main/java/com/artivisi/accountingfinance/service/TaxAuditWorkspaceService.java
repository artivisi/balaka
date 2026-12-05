package com.artivisi.accountingfinance.service;

import com.artivisi.accountingfinance.entity.AlertRule;
import com.artivisi.accountingfinance.entity.ArchiveDocument;
import com.artivisi.accountingfinance.entity.BankStatementItem;
import com.artivisi.accountingfinance.entity.JournalEntry;
import com.artivisi.accountingfinance.entity.TaxDocument;
import com.artivisi.accountingfinance.entity.TaxFiling;
import com.artivisi.accountingfinance.entity.TaxInquiryCase;
import com.artivisi.accountingfinance.entity.TaxInquiryDisclosure;
import com.artivisi.accountingfinance.entity.TaxTransactionDetail;
import com.artivisi.accountingfinance.entity.Transaction;
import com.artivisi.accountingfinance.enums.AlertType;
import com.artivisi.accountingfinance.enums.SelfTestLine;
import com.artivisi.accountingfinance.repository.AlertRuleRepository;
import com.artivisi.accountingfinance.repository.TaxFilingRepository;
import com.artivisi.accountingfinance.service.AssetRegisterQueryService.CostMovement;
import com.artivisi.accountingfinance.service.BankStatementArchiveService.MissingStatement;
import com.artivisi.accountingfinance.service.CloseCheckService.CloseChecklist;
import com.artivisi.accountingfinance.service.EvidenceQueryService.ContractSummary;
import com.artivisi.accountingfinance.service.EvidenceQueryService.TransactionEvidence;
import com.artivisi.accountingfinance.service.PayrollReconciliationService.YearReconciliation;
import com.artivisi.accountingfinance.service.SalesTaxChainService.InvoiceChain;
import com.artivisi.accountingfinance.service.SelfTestService.Trace;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Month;
import java.time.ZoneId;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Tax audit workspace (issue #51): one view per tax year and per self-test line, and the drill-down from a ledger line
 * to its invoice, faktur, bupot, contract, evidence, bank line, tax filing and inquiry cases. Read-only; every figure
 * comes from the service that owns it (#43-#50).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TaxAuditWorkspaceService {

    private final SelfTestService selfTestService;
    private final EvidenceQueryService evidenceQueryService;
    private final BankStatementArchiveService bankStatementArchiveService;
    private final CloseCheckService closeCheckService;
    private final AssetRegisterQueryService assetRegisterQueryService;
    private final PayrollReconciliationService payrollReconciliationService;
    private final TaxInquiryService taxInquiryService;
    private final DocumentArchiveService documentArchiveService;
    private final TaxFilingRepository taxFilingRepository;
    private final AlertRuleRepository alertRuleRepository;
    private final TaxAuditLedgerService ledgerService;
    private final TaxAuditTraceService traceService;

    public record FilingView(TaxFiling filing, List<TaxDocument> documents) {}

    public record YearView(int year, SelfTestService.Report selfTest, long postedTransactions,
                           List<TransactionEvidence> evidenceGaps, List<MissingStatement> missingStatements,
                           CloseChecklist closeChecks, CostMovement assets, YearReconciliation payroll,
                           List<FilingView> filings, List<TaxInquiryCase> cases, long archiveCount) {}

    /** Trace rows of one self-test row, with each row's evidence state and the payroll run behind payroll rows. */
    public record TraceView(Trace trace, Map<UUID, TransactionEvidence> evidenceByTransaction,
                            Map<UUID, UUID> payrollRunByDetail) {

        public long gapCount() {
            return evidenceByTransaction.values().stream().filter(e -> !e.complete()).count();
        }
    }

    public record LedgerView(Transaction transaction, List<JournalEntry> lines, UUID selectedLineId,
                             TransactionEvidence evidence, List<InvoiceChain> invoices, List<TaxTransactionDetail> taxDetails,
                             List<ContractSummary> contracts, List<BankStatementItem> bankLines, List<FilingView> filings,
                             List<TaxInquiryCase> cases, List<ArchiveDocument> archiveDocuments,
                             List<TaxInquiryDisclosure> disclosures) {}

    // ==================== year ====================

    public YearView year(int year) {
        LocalDate from = LocalDate.of(year, Month.JANUARY, 1);
        LocalDate to = LocalDate.of(year, Month.DECEMBER, 31);
        List<TransactionEvidence> index = evidenceQueryService.index(from, to);
        List<MissingStatement> missing = bankStatementArchiveService.missingStatements(LocalDate.now(ZoneId.systemDefault()), statementGraceDays())
                .stream().filter(m -> m.month().getYear() == year).toList();
        return new YearView(year, selfTestService.report(year), index.size(),
                index.stream().filter(e -> !e.complete()).toList(), missing,
                closeCheckService.checklistForYear(year), assetRegisterQueryService.costMovement(year),
                payrollReconciliationService.reconcileYear(year), filings(taxFilingRepository.findByFilters(null, year)),
                taxInquiryService.findByYear(year), documentArchiveService.countForYear(year));
    }

    public TraceView trace(int year, SelfTestLine line, int month) {
        return traceService.trace(year, line, month);
    }

    // ==================== ledger line ====================

    public LedgerView ledger(UUID transactionId, UUID selectedLineId) {
        return ledgerService.ledger(transactionId, selectedLineId);
    }

    // ==================== helpers ====================

    private List<FilingView> filings(List<TaxFiling> filings) {
        return ledgerService.filings(filings);
    }

    /** The grace period of the bank statement check is the BANK_STATEMENT_MISSING alert threshold (#48). */
    private int statementGraceDays() {
        AlertRule rule = alertRuleRepository.findByAlertType(AlertType.BANK_STATEMENT_MISSING)
                .orElseThrow(() -> new IllegalStateException("Aturan peringatan BANK_STATEMENT_MISSING tidak ditemukan"));
        return rule.getThreshold().intValue();
    }
}
