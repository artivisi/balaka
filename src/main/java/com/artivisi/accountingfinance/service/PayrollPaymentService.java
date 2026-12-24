package com.artivisi.accountingfinance.service;

import com.artivisi.accountingfinance.entity.BankStatementItem;
import com.artivisi.accountingfinance.entity.ChartOfAccount;
import com.artivisi.accountingfinance.entity.JournalEntry;
import com.artivisi.accountingfinance.enums.JournalPosition;
import com.artivisi.accountingfinance.entity.JournalTemplate;
import com.artivisi.accountingfinance.entity.JournalTemplateLine;
import com.artivisi.accountingfinance.entity.PayrollLiability;
import com.artivisi.accountingfinance.entity.PayrollPayment;
import com.artivisi.accountingfinance.entity.PayrollPaymentKind;
import com.artivisi.accountingfinance.entity.PayrollRun;
import com.artivisi.accountingfinance.entity.PayrollStatus;
import com.artivisi.accountingfinance.entity.Transaction;
import com.artivisi.accountingfinance.enums.TransactionStatus;
import com.artivisi.accountingfinance.repository.ChartOfAccountRepository;
import com.artivisi.accountingfinance.repository.JournalTemplateRepository;
import com.artivisi.accountingfinance.repository.PayrollPaymentRepository;
import com.artivisi.accountingfinance.repository.PayrollRunRepository;
import com.artivisi.accountingfinance.repository.TransactionRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Payments of a posted payroll run's liabilities (#63). Each payment is one "Jurnal Manual" transaction with
 * its lines composed here: DRAFT unless autoPost, so accounting posts it like any other draft. Paid counts
 * POSTED journals, pending counts DRAFT ones; both count against the outstanding amount so a second payment
 * of the same liability is refused instead of drafted twice.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class PayrollPaymentService {

    static final String MANUAL_ENTRY_TEMPLATE_NAME = RequiredTemplates.MANUAL_ENTRY;
    public static final String SOURCE_DOCUMENT_TYPE = "PAYROLL_PAYMENT";

    private final PayrollRunRepository payrollRunRepository;
    private final PayrollPaymentRepository payrollPaymentRepository;
    private final PayrollReconciliationService payrollReconciliationService;
    private final ChartOfAccountRepository chartOfAccountRepository;
    private final JournalTemplateRepository journalTemplateRepository;
    private final TransactionRepository transactionRepository;
    private final TransactionService transactionService;
    private final BankReconciliationService bankReconciliationService;

    // ==================== Inputs and results ====================

    /**
     * @param feeAccountCode required when feeAmount is above zero
     */
    public record PaymentInput(PayrollLiability liability, LocalDate paymentDate, String bankAccountCode,
                               BigDecimal amount, BigDecimal feeAmount, String feeAccountCode,
                               String notes, boolean autoPost) {}

    /**
     * @param expenseAccountCode the account the source journal debited; may be null when the source debits
     *                           exactly one account the payroll template debits
     */
    public record ReclassifyInput(UUID sourceTransactionId, PayrollLiability liability, BigDecimal amount,
                                  String expenseAccountCode, String notes, boolean autoPost) {}

    /** The amount is the line's debit minus the fee; date and bank account come from the line. */
    public record BankLineInput(UUID reconciliationId, UUID statementItemId, PayrollLiability liability,
                                BigDecimal feeAmount, String feeAccountCode, String notes, boolean autoPost) {}

    /**
     * @param accrued     net credit of the run's posted journal on the liability account
     * @param paid        payments whose journal is POSTED
     * @param pending     payments whose journal is DRAFT
     * @param outstanding accrued - paid - pending
     */
    public record LiabilityBalance(PayrollLiability liability, String accountCode, String accountName,
                                   BigDecimal accrued, BigDecimal paid, BigDecimal pending,
                                   BigDecimal outstanding) {}

    public record RunPayments(PayrollRun run, List<LiabilityBalance> liabilities, List<PayrollPayment> payments) {

        public LiabilityBalance balance(PayrollLiability liability) {
            return liabilities.stream().filter(b -> b.liability() == liability).findFirst()
                    .orElseThrow(() -> new IllegalStateException("Liability not computed: " + liability));
        }
    }

    /** @param created false when the bank line already backed a payment and that payment is returned */
    public record PaymentResult(PayrollPayment payment, boolean created, RunPayments run) {}

    // ==================== Queries ====================

    @Transactional(readOnly = true)
    public RunPayments payments(UUID runId) {
        return summary(findRun(runId));
    }

    /**
     * Payments of POSTED runs, or empty for a run that is not posted (nothing accrued yet). A POSTED run without a
     * journal (imported from 21_payroll_runs.csv, which carries no transaction) has no liability in the ledger:
     * accrued and outstanding are zero.
     */
    @Transactional(readOnly = true)
    public RunPayments summarize(PayrollRun run) {
        return summary(run);
    }

    private RunPayments summary(PayrollRun run) {
        if (run.getStatus() != PayrollStatus.POSTED) {
            return new RunPayments(run, List.of(), List.of());
        }
        List<PayrollPayment> payments = payrollPaymentRepository.findByRunId(run.getId());
        List<JournalEntry> entries = run.getTransaction() == null ? List.of() : run.getTransaction().getJournalEntries();
        List<LiabilityBalance> balances = new ArrayList<>();
        for (Map.Entry<PayrollLiability, ChartOfAccount> e : liabilityAccounts().entrySet()) {
            ChartOfAccount account = e.getValue();
            BigDecimal accrued = entries.stream().filter(entry -> entry.getAccount().getId().equals(account.getId()))
                    .map(entry -> entry.getCreditAmount().subtract(entry.getDebitAmount()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal paid = paymentTotal(payments, e.getKey(), TransactionStatus.POSTED);
            BigDecimal pending = paymentTotal(payments, e.getKey(), TransactionStatus.DRAFT);
            balances.add(new LiabilityBalance(e.getKey(), account.getAccountCode(), account.getAccountName(),
                    accrued, paid, pending, accrued.subtract(paid).subtract(pending)));
        }
        return new RunPayments(run, balances, payments);
    }

    private static BigDecimal paymentTotal(List<PayrollPayment> payments, PayrollLiability liability, TransactionStatus status) {
        return payments.stream()
                .filter(p -> p.getLiability() == liability && p.getTransaction().getStatus() == status)
                .map(PayrollPayment::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Transactional(readOnly = true)
    public List<PayrollRun> postedRuns() {
        return payrollRunRepository.findByStatusOrderByPayrollPeriodDesc(PayrollStatus.POSTED);
    }

    /** POSTED runs whose net pay is not fully paid or pending, newest period first. */
    @Transactional(readOnly = true)
    public List<PayrollRun> runsWithOutstandingNetPay() {
        return payrollRunRepository.findByStatusOrderByPayrollPeriodDesc(PayrollStatus.POSTED).stream()
                .filter(run -> summary(run).balance(PayrollLiability.NET_PAY).outstanding().signum() > 0)
                .toList();
    }

    /** Payment rows created from this journal (reclassifications), for the transaction and reconciliation pages. */
    @Transactional(readOnly = true)
    public List<PayrollPayment> reclassificationsOf(UUID sourceTransactionId) {
        return payrollPaymentRepository.findBySourceTransactionId(sourceTransactionId);
    }

    /** Accounts of the source journal that a reclassification may credit: debited by it and by the payroll template. */
    @Transactional(readOnly = true)
    public List<ChartOfAccount> reclassifiableAccounts(UUID sourceTransactionId) {
        return expenseAccountsOf(sourceTransactionId);
    }

    private List<ChartOfAccount> expenseAccountsOf(UUID sourceTransactionId) {
        Transaction source = transactionRepository.findById(sourceTransactionId)
                .orElseThrow(() -> new EntityNotFoundException("Transaksi tidak ditemukan: " + sourceTransactionId));
        Set<UUID> templateDebits = new LinkedHashSet<>();
        for (JournalTemplateLine line : payrollReconciliationService.resolvePayrollTemplate().getLines()) {
            if (line.getPosition() == JournalPosition.DEBIT && line.getAccount() != null) {
                templateDebits.add(line.getAccount().getId());
            }
        }
        Map<UUID, ChartOfAccount> debited = new java.util.LinkedHashMap<>();
        for (JournalEntry entry : source.getJournalEntries()) {
            if (entry.getDebitAmount().signum() > 0 && templateDebits.contains(entry.getAccount().getId())) {
                debited.putIfAbsent(entry.getAccount().getId(), entry.getAccount());
            }
        }
        return List.copyOf(debited.values());
    }

    // ==================== Commands ====================

    public PaymentResult pay(UUID runId, PaymentInput input, String username) {
        return pay(runId, input, null, username);
    }

    private PaymentResult pay(UUID runId, PaymentInput input, BankStatementItem bankItem, String username) {
        requireValue(input.liability(), "liability");
        requireValue(input.paymentDate(), "paymentDate");
        requirePositive(input.amount(), "amount");
        BigDecimal fee = requireValue(input.feeAmount(), "feeAmount");
        if (fee.signum() < 0) {
            throw new IllegalArgumentException("feeAmount tidak boleh negatif");
        }
        PayrollRun run = lockPostedRun(runId);
        LiabilityBalance balance = summary(run).balance(input.liability());
        requireWithinOutstanding(balance, input.amount());

        ChartOfAccount bank = postingAccount(input.bankAccountCode(), "bankAccountCode");
        if (!Boolean.TRUE.equals(bank.getIsCashBank())) {
            throw new IllegalArgumentException("Akun " + bank.getAccountCode() + " bukan akun kas/bank");
        }
        ChartOfAccount feeAccount = null;
        if (fee.signum() > 0) {
            feeAccount = postingAccount(input.feeAccountCode(), "feeAccountCode");
        } else if (input.feeAccountCode() != null && !input.feeAccountCode().isBlank()) {
            throw new IllegalArgumentException("feeAccountCode diisi tanpa feeAmount");
        }
        ChartOfAccount liabilityAccount = liabilityAccounts().get(input.liability());

        Transaction transaction = newTransaction(input.paymentDate(),
                "Pembayaran " + input.liability().getLabel() + " payroll " + run.getPayrollPeriod(),
                input.notes(), username);
        addLine(transaction, liabilityAccount, input.amount(), BigDecimal.ZERO);
        if (feeAccount != null) {
            addLine(transaction, feeAccount, fee, BigDecimal.ZERO);
        }
        addLine(transaction, bank, BigDecimal.ZERO, input.amount().add(fee));

        PayrollPayment payment = new PayrollPayment();
        payment.setPayrollRun(run);
        payment.setLiability(input.liability());
        payment.setKind(PayrollPaymentKind.PAYMENT);
        payment.setPaymentDate(input.paymentDate());
        payment.setAmount(input.amount());
        payment.setFeeAmount(fee);
        payment.setBankAccount(bank);
        payment.setFeeAccount(feeAccount);
        payment.setBankStatementItem(bankItem);
        payment.setNotes(input.notes());
        payment.setCreatedBy(username);
        return save(run, payment, transaction, input.autoPost(), username);
    }

    public PaymentResult reclassify(UUID runId, ReclassifyInput input, String username) {
        requireValue(input.sourceTransactionId(), "sourceTransactionId");
        requireValue(input.liability(), "liability");
        requirePositive(input.amount(), "amount");
        PayrollRun run = lockPostedRun(runId);

        Transaction source = transactionRepository.findById(input.sourceTransactionId())
                .orElseThrow(() -> new EntityNotFoundException("Transaksi tidak ditemukan: " + input.sourceTransactionId()));
        if (source.getStatus() != TransactionStatus.POSTED) {
            throw new IllegalStateException("Transaksi " + label(source) + " belum diposting atau sudah dibatalkan");
        }
        if (isPayrollJournal(source)) {
            throw new IllegalArgumentException("Transaksi " + label(source)
                    + " adalah jurnal payroll atau pembayaran payroll, bukan beban gaji di luar payroll");
        }

        List<ChartOfAccount> candidates = expenseAccountsOf(source.getId());
        ChartOfAccount expense = chooseExpenseAccount(source, candidates, input.expenseAccountCode());
        BigDecimal debited = BigDecimal.ZERO;
        for (JournalEntry entry : source.getJournalEntries()) {
            if (entry.getAccount().getId().equals(expense.getId())) {
                debited = debited.add(entry.getDebitAmount()).subtract(entry.getCreditAmount());
            }
        }
        BigDecimal reclassified = BigDecimal.ZERO;
        for (PayrollPayment existing : payrollPaymentRepository.findBySourceTransactionId(source.getId())) {
            if (existing.getExpenseAccount().getId().equals(expense.getId())
                    && existing.getTransaction().getStatus() != TransactionStatus.VOID) {
                reclassified = reclassified.add(existing.getAmount());
            }
        }
        BigDecimal available = debited.subtract(reclassified);
        if (input.amount().compareTo(available) > 0) {
            throw new IllegalStateException("Reklasifikasi " + input.amount() + " melebihi sisa beban "
                    + expense.getAccountCode() + " di transaksi " + label(source) + ": " + available
                    + " (didebit " + debited + ", sudah direklasifikasi " + reclassified + ")");
        }
        LiabilityBalance balance = summary(run).balance(input.liability());
        requireWithinOutstanding(balance, input.amount());

        ChartOfAccount liabilityAccount = liabilityAccounts().get(input.liability());
        Transaction transaction = newTransaction(source.getTransactionDate(),
                "Reklasifikasi " + label(source) + " sebagai pembayaran " + input.liability().getLabel()
                        + " payroll " + run.getPayrollPeriod(),
                input.notes(), username);
        addLine(transaction, liabilityAccount, input.amount(), BigDecimal.ZERO);
        addLine(transaction, expense, BigDecimal.ZERO, input.amount());

        PayrollPayment payment = new PayrollPayment();
        payment.setPayrollRun(run);
        payment.setLiability(input.liability());
        payment.setKind(PayrollPaymentKind.RECLASSIFY);
        payment.setPaymentDate(source.getTransactionDate());
        payment.setAmount(input.amount());
        payment.setFeeAmount(BigDecimal.ZERO);
        payment.setExpenseAccount(expense);
        payment.setSourceTransaction(source);
        payment.setNotes(input.notes());
        payment.setCreatedBy(username);
        return save(run, payment, transaction, input.autoPost(), username);
    }

    /** Idempotent per bank line: a line that already backs a payment returns that payment. */
    public PaymentResult payFromBankLine(UUID runId, BankLineInput input, String username) {
        requireValue(input.reconciliationId(), "reconciliationId");
        requireValue(input.statementItemId(), "statementItemId");
        var existing = payrollPaymentRepository.findByBankStatementItemId(input.statementItemId());
        if (existing.isPresent()) {
            PayrollPayment payment = existing.get();
            if (!payment.getPayrollRun().getId().equals(runId) || payment.getLiability() != input.liability()) {
                throw new IllegalStateException("Mutasi ini sudah dipakai untuk pembayaran "
                        + payment.getLiability().getLabel() + " payroll " + payment.getPayrollRun().getPayrollPeriod());
            }
            return new PaymentResult(payment, false, summary(payment.getPayrollRun()));
        }
        BankStatementItem item = bankReconciliationService.findUnmatchedItem(input.reconciliationId(), input.statementItemId());
        if (item.getDebitAmount() == null || item.getDebitAmount().signum() <= 0) {
            throw new IllegalArgumentException("Mutasi baris " + item.getLineNumber() + " bukan uang keluar");
        }
        BigDecimal fee = requireValue(input.feeAmount(), "feeAmount");
        BigDecimal amount = item.getDebitAmount().subtract(fee);
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("Biaya " + fee + " tidak lebih kecil dari mutasi " + item.getDebitAmount());
        }
        ChartOfAccount bank = item.getBankStatement().getBankAccount().getGlAccount();
        if (bank == null) {
            throw new IllegalStateException("Rekening bank mutasi ini belum terhubung ke akun bagan akun");
        }
        PaymentResult result = pay(runId, new PaymentInput(input.liability(), item.getTransactionDate(),
                bank.getAccountCode(), amount, fee, input.feeAccountCode(), input.notes(), input.autoPost()),
                item, username);
        bankReconciliationService.matchCreatedTransaction(input.reconciliationId(), item,
                result.payment().getTransaction(), username);
        return result;
    }

    /** Deletes a DRAFT payment and its journal; a matched bank line returns to unmatched. */
    public RunPayments deletePending(UUID runId, UUID paymentId) {
        PayrollPayment payment = payrollPaymentRepository.findById(paymentId)
                .filter(p -> p.getPayrollRun().getId().equals(runId))
                .orElseThrow(() -> new EntityNotFoundException("Pembayaran tidak ditemukan: " + paymentId));
        Transaction transaction = payment.getTransaction();
        if (transaction.getStatus() != TransactionStatus.DRAFT) {
            throw new IllegalStateException("Hanya pembayaran yang belum diposting yang bisa dihapus; "
                    + "batalkan (void) transaksi " + label(transaction) + " untuk pembayaran yang sudah diposting");
        }
        if (payment.getBankStatementItem() != null) {
            bankReconciliationService.releaseItem(payment.getBankStatementItem());
        }
        PayrollRun run = payment.getPayrollRun();
        payrollPaymentRepository.delete(payment);
        payrollPaymentRepository.flush();
        transactionService.delete(transaction.getId());
        return summary(run);
    }

    // ==================== Helpers ====================

    private PaymentResult save(PayrollRun run, PayrollPayment payment, Transaction transaction,
                               boolean autoPost, String username) {
        Transaction saved = transactionService.saveDirectly(transaction);
        payment.setTransaction(saved);
        PayrollPayment stored = payrollPaymentRepository.saveAndFlush(payment);
        saved.setSourceDocumentType(SOURCE_DOCUMENT_TYPE);
        saved.setSourceDocumentId(stored.getId());
        transactionService.saveDirectly(saved);
        if (autoPost) {
            transactionService.post(saved.getId(), username);
        }
        log.info("Payroll payment {} {} {} for run {} ({}), transaction {}", stored.getKind(), stored.getLiability(),
                stored.getAmount(), run.getPayrollPeriod(), autoPost ? "posted" : "draft", saved.getId());
        return new PaymentResult(stored, true, summary(run));
    }

    private Transaction newTransaction(LocalDate date, String description, String notes, String username) {
        JournalTemplate template = journalTemplateRepository.findByTemplateNameAndIsCurrentVersionTrue(MANUAL_ENTRY_TEMPLATE_NAME)
                .orElseThrow(() -> new IllegalStateException("Template '" + MANUAL_ENTRY_TEMPLATE_NAME + "' tidak ditemukan"));
        Transaction transaction = new Transaction();
        transaction.setTransactionDate(date);
        transaction.setJournalTemplate(template);
        transaction.setDescription(description);
        transaction.setNotes(notes);
        transaction.setAmount(BigDecimal.ZERO);
        transaction.setCreatedBy(username);
        return transaction;
    }

    private static void addLine(Transaction transaction, ChartOfAccount account, BigDecimal debit, BigDecimal credit) {
        JournalEntry entry = new JournalEntry();
        entry.setAccount(account);
        entry.setDebitAmount(debit);
        entry.setCreditAmount(credit);
        entry.setLineOrder(transaction.getJournalEntries().size() + 1);
        transaction.addJournalEntry(entry);
        transaction.setAmount(transaction.getAmount().add(debit));
    }

    private PayrollRun findRun(UUID runId) {
        return payrollRunRepository.findById(runId)
                .orElseThrow(() -> new EntityNotFoundException("Payroll tidak ditemukan: " + runId));
    }

    private PayrollRun lockPostedRun(UUID runId) {
        PayrollRun run = payrollRunRepository.findByIdForUpdate(runId)
                .orElseThrow(() -> new EntityNotFoundException("Payroll tidak ditemukan: " + runId));
        if (run.getStatus() != PayrollStatus.POSTED) {
            throw new IllegalStateException("Payroll " + run.getPayrollPeriod()
                    + " belum diposting; hanya payroll POSTED yang punya hutang untuk dibayar");
        }
        return run;
    }

    private static void requireWithinOutstanding(LiabilityBalance balance, BigDecimal amount) {
        if (amount.compareTo(balance.outstanding()) > 0) {
            throw new IllegalStateException("Pembayaran " + balance.liability().getLabel() + " " + amount
                    + " melebihi sisa " + balance.outstanding() + " (terutang " + balance.accrued()
                    + ", sudah dibayar " + balance.paid() + ", menunggu posting " + balance.pending() + ")");
        }
    }

    /** Liability accounts from the payroll template's credit lines: netPay, totalBpjs*, pph21. */
    private Map<PayrollLiability, ChartOfAccount> liabilityAccounts() {
        JournalTemplate template = payrollReconciliationService.resolvePayrollTemplate();
        Map<PayrollLiability, ChartOfAccount> accounts = new EnumMap<>(PayrollLiability.class);
        for (PayrollLiability liability : PayrollLiability.values()) {
            Pattern formula = Pattern.compile(liability.getFormula());
            Map<UUID, ChartOfAccount> found = new java.util.LinkedHashMap<>();
            for (JournalTemplateLine line : template.getLines()) {
                if (line.getPosition() == JournalPosition.CREDIT && line.getAccount() != null
                        && formula.matcher(line.getFormula().trim()).find()) {
                    found.put(line.getAccount().getId(), line.getAccount());
                }
            }
            if (found.size() != 1) {
                throw new IllegalStateException("Template payroll \"" + template.getTemplateName() + "\" harus punya tepat satu "
                        + "akun kredit untuk " + liability.getLabel() + " (formula " + liability.getFormula() + "), ditemukan "
                        + found.size());
            }
            ChartOfAccount account = found.values().iterator().next();
            if (accounts.containsValue(account)) {
                throw new IllegalStateException("Template payroll memakai akun " + account.getAccountCode()
                        + " untuk lebih dari satu hutang payroll");
            }
            accounts.put(liability, account);
        }
        return accounts;
    }

    private boolean isPayrollJournal(Transaction transaction) {
        if (SOURCE_DOCUMENT_TYPE.equals(transaction.getSourceDocumentType())) {
            return true;
        }
        JournalTemplate payroll = payrollReconciliationService.resolvePayrollTemplate();
        return transaction.getJournalTemplate() != null
                && transaction.getJournalTemplate().getId().equals(payroll.getId());
    }

    private static ChartOfAccount chooseExpenseAccount(Transaction source, List<ChartOfAccount> candidates, String code) {
        if (code != null && !code.isBlank()) {
            return candidates.stream().filter(a -> a.getAccountCode().equals(code)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Transaksi " + label(source)
                            + " tidak mendebit akun " + code + " yang juga didebit template payroll"));
        }
        if (candidates.size() == 1) {
            return candidates.get(0);
        }
        if (candidates.isEmpty()) {
            throw new IllegalArgumentException("Transaksi " + label(source)
                    + " tidak mendebit akun beban yang didebit template payroll");
        }
        throw new IllegalArgumentException("Transaksi " + label(source) + " mendebit beberapa akun beban payroll ("
                + candidates.stream().map(ChartOfAccount::getAccountCode).toList() + "); isi expenseAccountCode");
    }

    private ChartOfAccount postingAccount(String code, String field) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException(field + " wajib diisi");
        }
        ChartOfAccount account = chartOfAccountRepository.findByAccountCode(code)
                .orElseThrow(() -> new IllegalArgumentException("Akun " + code + " tidak ditemukan"));
        if (Boolean.TRUE.equals(account.getIsHeader()) || !Boolean.TRUE.equals(account.getActive())) {
            throw new IllegalArgumentException("Akun " + code + " adalah akun induk atau tidak aktif");
        }
        return account;
    }

    private static String label(Transaction transaction) {
        return transaction.getTransactionNumber() != null ? transaction.getTransactionNumber() : transaction.getId().toString();
    }

    private static <T> T requireValue(T value, String field) {
        if (value == null) {
            throw new IllegalArgumentException(field + " wajib diisi");
        }
        return value;
    }

    private static void requirePositive(BigDecimal value, String field) {
        if (requireValue(value, field).signum() <= 0) {
            throw new IllegalArgumentException(field + " harus lebih dari nol");
        }
    }
}
