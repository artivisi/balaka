package com.artivisi.accountingfinance.service;

import com.artivisi.accountingfinance.entity.ChartOfAccount;
import com.artivisi.accountingfinance.entity.CompanyConfig;
import com.artivisi.accountingfinance.entity.Invoice;
import com.artivisi.accountingfinance.entity.JournalEntry;
import com.artivisi.accountingfinance.entity.JournalTemplate;
import com.artivisi.accountingfinance.entity.JournalTemplateLine;
import com.artivisi.accountingfinance.entity.TaxCheckExplanation;
import com.artivisi.accountingfinance.entity.TaxFiling;
import com.artivisi.accountingfinance.entity.TaxReferenceImport;
import com.artivisi.accountingfinance.entity.TaxReferenceRow;
import com.artivisi.accountingfinance.enums.JournalPosition;
import com.artivisi.accountingfinance.enums.SelfTestRole;
import com.artivisi.accountingfinance.enums.TaxFilingStatus;
import com.artivisi.accountingfinance.enums.TaxFilingType;
import com.artivisi.accountingfinance.enums.TaxReferenceType;
import com.artivisi.accountingfinance.repository.ChartOfAccountRepository;
import com.artivisi.accountingfinance.repository.InvoiceRepository;
import com.artivisi.accountingfinance.repository.JournalEntryRepository;
import com.artivisi.accountingfinance.repository.TaxCheckExplanationRepository;
import com.artivisi.accountingfinance.repository.TaxFilingRepository;
import com.artivisi.accountingfinance.repository.TaxReferenceImportRepository;
import com.artivisi.accountingfinance.repository.TaxTransactionDetailRepository;
import com.artivisi.accountingfinance.entity.TaxTransactionDetail;
import com.artivisi.accountingfinance.enums.TaxType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZoneId;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Monthly tax check (issue #67): per masa, the ledger against the figures in the filing register and the lists
 * imported from Coretax. Each line reports the book, reported and DJP amounts, a status, how the figures were
 * taken, and the user's explanation of a known difference.
 */
@Service
@Transactional(readOnly = true)
public class TaxFilingCheckService {

    static final String KAP_PPN = "411211";
    static final String KAP_PPH21 = "411121";
    static final String KAP_PPH25 = "411126";
    static final String KJS_MASA = "100";
    static final String KAP_PPH4A2 = "411128";
    static final String KJS_SEWA = "403";
    private static final BigDecimal PPH4A2_SEWA_RATE = new BigDecimal("0.10");
    private static final String PPH4A2_PAYABLE = "Hutang PPh 4(2)";
    private static final BigDecimal PPH23_RATE = new BigDecimal("0.02");
    private static final String STATUS = "status";
    private static final String NOMOR_BUPOT = "nomorBupot";
    private static final String NOMOR_FAKTUR = "nomorFaktur";
    private static final String DPP_FP03 = "dppFp03";
    private static final String DJP_LEDGER_OF_MASA = " buku besar Coretax untuk masa ini";
    /** Faktur rows: AMENDED/diganti is the replaced faktur, not valid. */
    private static final Pattern VOID_STATUS = Pattern.compile("(?i).*(cancel|batal|amend|ganti|reject|tolak).*");
    /**
     * Bupot rows: Coretax uses NORMAL and AMENDMENT, where AMENDMENT is the pembetulan that replaces the earlier bupot
     * and is the valid one. Only cancelled/rejected/replaced statuses are dropped.
     */
    private static final Pattern BUPOT_VOID_STATUS = Pattern.compile("(?i).*(cancel|batal|reject|tolak|amended|diganti).*");
    private static final Pattern BUPOT_AMENDMENT = Pattern.compile("(?i)amendment|pembetulan");
    private static final List<String> PPN_DPP_KEYS = List.of("dppFp01", "dppFp02", DPP_FP03, "dppFp04", "dppFp07",
            "dppFp08", "dppEksporJasa", "dppTidakDipungut");
    private static final List<String> PPN_FAKTUR_DPP_KEYS = List.of("dppFp01", "dppFp02", DPP_FP03, "dppFp04",
            "dppFp07", "dppFp08");

    public enum LineCode {
        PPN_DPP("PPN: harga jual vs pendapatan"),
        PPN_FP03("PPN: faktur kode 03 (pemungut)"),
        PPN_PAYABLE("PPN: kurang bayar"),
        PPH21("PPh 21"),
        PPH23_CREDIT("Kredit PPh 23 (bukti potong diterima)"),
        PPH25("Angsuran PPh 25"),
        PPH4A2_SEWA("PPh Final 4(2): sewa tanah/bangunan");

        private final String label;

        LineCode(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    public enum Status {
        MATCHED("Sesuai"),
        DIFFERENCE("Ada selisih"),
        NOT_FILED("Belum dilaporkan"),
        NOT_IMPORTED("Belum diimpor"),
        NOT_CONFIGURED("Belum dikonfigurasi");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    /** One document behind a line (faktur, bupot): our side against the DJP side. */
    public record Item(String invoiceNumber, String documentNumber, BigDecimal bookAmount, BigDecimal djpAmount,
                       BigDecimal difference, String note) {}

    /**
     * @param difference reportedAmount - bookAmount when both exist, else djpAmount - bookAmount, else null
     * @param basis      how the three amounts were taken
     * @param explanation the user's explanation for the masa, or null
     */
    public record Line(LineCode code, String label, Status status, BigDecimal bookAmount, BigDecimal reportedAmount,
                       BigDecimal djpAmount, BigDecimal difference, String basis, String explanation, List<Item> items) {

        /** A line that is not matched and has no explanation yet. */
        @com.fasterxml.jackson.annotation.JsonProperty("open")
        public boolean isOpen() {
            return status != Status.MATCHED && (explanation == null || explanation.isBlank());
        }
    }

    public record PeriodCheck(YearMonth period, List<Line> lines) {
        @com.fasterxml.jackson.annotation.JsonProperty("openCount")
        public long openCount() {
            return lines.stream().filter(Line::isOpen).count();
        }
    }

    private final TaxFilingRepository taxFilingRepository;
    private final TaxReferenceImportRepository importRepository;
    private final TaxCheckExplanationRepository explanationRepository;
    private final JournalEntryRepository journalEntryRepository;
    private final ChartOfAccountRepository chartOfAccountRepository;
    private final InvoiceRepository invoiceRepository;
    private final TaxTransactionDetailRepository taxDetailRepository;
    private final CompanyConfigService companyConfigService;
    private final SalesTaxChainService salesTaxChainService;
    private final WithholdingAccountResolver withholdingAccountResolver;
    private final PayrollReconciliationService payrollReconciliationService;
    private final BigDecimal tolerance;

    public TaxFilingCheckService(TaxFilingRepository taxFilingRepository,
                                 TaxReferenceImportRepository importRepository,
                                 TaxCheckExplanationRepository explanationRepository,
                                 JournalEntryRepository journalEntryRepository,
                                 ChartOfAccountRepository chartOfAccountRepository,
                                 InvoiceRepository invoiceRepository,
                                 TaxTransactionDetailRepository taxDetailRepository,
                                 CompanyConfigService companyConfigService,
                                 SalesTaxChainService salesTaxChainService,
                                 WithholdingAccountResolver withholdingAccountResolver,
                                 PayrollReconciliationService payrollReconciliationService,
                                 @Value("${app.tax-check.tolerance}") BigDecimal tolerance) {
        this.taxFilingRepository = taxFilingRepository;
        this.importRepository = importRepository;
        this.explanationRepository = explanationRepository;
        this.journalEntryRepository = journalEntryRepository;
        this.chartOfAccountRepository = chartOfAccountRepository;
        this.invoiceRepository = invoiceRepository;
        this.taxDetailRepository = taxDetailRepository;
        this.companyConfigService = companyConfigService;
        this.salesTaxChainService = salesTaxChainService;
        this.withholdingAccountResolver = withholdingAccountResolver;
        this.payrollReconciliationService = payrollReconciliationService;
        this.tolerance = tolerance;
    }

    @jakarta.annotation.PostConstruct
    void validateTolerance() {
        if (tolerance.signum() < 0) {
            throw new IllegalStateException("app.tax-check.tolerance tidak boleh negatif: " + tolerance);
        }
    }

    public BigDecimal tolerance() {
        return tolerance;
    }

    public List<PeriodCheck> checkYear(int year) {
        List<PeriodCheck> periods = new ArrayList<>();
        for (int month = 1; month <= 12; month++) {
            periods.add(check(YearMonth.of(year, month)));
        }
        return periods;
    }

    public PeriodCheck check(YearMonth period) {
        Map<String, String> explanations = explanationRepository
                .findByPeriodYearAndPeriodMonth(period.getYear(), period.getMonthValue()).stream()
                .collect(Collectors.toMap(TaxCheckExplanation::getLineCode, TaxCheckExplanation::getExplanation));
        Ledger ledger = new Ledger(period);
        List<Line> lines = List.of(
                ppnDpp(period, explanations),
                ppnFp03(period, explanations),
                ppnPayable(period, ledger, explanations),
                pph21(period, ledger, explanations),
                pph23Credit(period, explanations),
                pph25(period, ledger, explanations),
                pph4a2Sewa(period, explanations));
        return new PeriodCheck(period, lines);
    }

    @Transactional
    public TaxCheckExplanation explain(YearMonth period, LineCode code, String explanation, String username) {
        TaxCheckExplanation row = explanationRepository
                .findByPeriodYearAndPeriodMonthAndLineCode(period.getYear(), period.getMonthValue(), code.name())
                .orElseGet(TaxCheckExplanation::new);
        if (explanation == null || explanation.isBlank()) {
            if (row.getId() != null) {
                explanationRepository.delete(row);
            }
            return null;
        }
        row.setPeriodYear(period.getYear());
        row.setPeriodMonth(period.getMonthValue());
        row.setLineCode(code.name());
        row.setExplanation(explanation.trim());
        row.setUpdatedAt(LocalDateTime.now(ZoneId.systemDefault()));
        row.setUpdatedBy(username);
        return explanationRepository.save(row);
    }

    // ==================== Lines ====================

    private Line ppnDpp(YearMonth period, Map<String, String> explanations) {
        BigDecimal book = salesTaxChainService.getReconciliation(period.getYear(), period.getMonthValue()).bookedRevenue();
        Optional<TaxFiling> filing = filing(TaxFilingType.PPN, period);
        BigDecimal reported = filing.map(f -> sumLines(f, PPN_DPP_KEYS)).orElse(null);
        BigDecimal reportedFaktur = filing.map(f -> sumLines(f, PPN_FAKTUR_DPP_KEYS)).orElse(null);
        Optional<TaxReferenceImport> fakturs = imported(TaxReferenceType.FAKTUR_KELUARAN, period);
        BigDecimal djp = fakturs.map(i -> sum(validRows(i), "dpp")).orElse(null);

        String basis = "Buku: pendapatan posted masa ini (sama dengan Rantai Pajak Penjualan). Dilaporkan: jumlah baris DPP "
                + "SPT Masa PPN termasuk ekspor jasa dan penyerahan tanpa PPN. DJP: harga jual (dpp) faktur keluaran "
                + "Coretax yang tidak batal/diganti, dibandingkan dengan DPP berfaktur yang dilaporkan (kode 01-08).";
        Status status;
        if (filing.isEmpty()) {
            status = Status.NOT_FILED;
        } else if (fakturs.isEmpty()) {
            status = Status.NOT_IMPORTED;
        } else {
            status = differs(reported, book) || differs(djp, reportedFaktur) ? Status.DIFFERENCE : Status.MATCHED;
        }
        return line(LineCode.PPN_DPP, status, new Amounts(book, reported, djp), basis, explanations, List.of());
    }

    private Line ppnFp03(YearMonth period, Map<String, String> explanations) {
        List<SalesTaxChainService.FakturLink> ours = salesTaxChainService.sptFakturs(period.getYear(), period.getMonthValue())
                .stream().filter(f -> "03".equals(f.transactionCode())).toList();
        // Harga jual on every side: the faktur detail holds DPP nilai lain (11/12), Coretax dpp and SPT dppFp03 hold
        // harga jual. The book harga jual of a faktur is the posted revenue of its transaction.
        Map<UUID, BigDecimal> revenue = journalEntryRepository.findPostedRevenueByTransaction().stream()
                .collect(Collectors.toMap(JournalEntryRepository.TransactionAmount::transactionId,
                        JournalEntryRepository.TransactionAmount::amount, BigDecimal::add));
        Map<UUID, Long> fakturCount = ours.stream()
                .collect(Collectors.groupingBy(SalesTaxChainService.FakturLink::transactionId, Collectors.counting()));
        Optional<TaxFiling> filing = filing(TaxFilingType.PPN, period);
        BigDecimal reported = filing.map(f -> f.reported(DPP_FP03)).orElse(null);
        Optional<TaxReferenceImport> fakturs = imported(TaxReferenceType.FAKTUR_KELUARAN, period);
        List<Map<String, Object>> djpRows = fakturs.map(i -> validRows(i).stream()
                .filter(r -> "03".equals(text(r, "kodeTransaksi"))).toList()).orElse(List.of());
        BigDecimal djp = fakturs.map(i -> sum(djpRows, "dpp")).orElse(null);

        List<Item> items = new ArrayList<>();
        Set<String> matched = new HashSet<>();
        for (SalesTaxChainService.FakturLink faktur : ours) {
            Map<String, Object> row = djpRows.stream()
                    .filter(r -> digits(text(r, NOMOR_FAKTUR)).equals(digits(faktur.fakturNumber()))).findFirst().orElse(null);
            if (row != null) {
                matched.add(digits(text(row, NOMOR_FAKTUR)));
            }
            items.add(fp03Item(faktur, row, fakturCount.get(faktur.transactionId()) > 1, revenue, fakturs.isPresent()));
        }
        BigDecimal book = items.stream().map(Item::bookAmount).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        djpRows.stream().filter(r -> !matched.contains(digits(text(r, NOMOR_FAKTUR))))
                .map(TaxFilingCheckService::coretaxOnlyFp03Item).forEach(items::add);
        String basis = "Harga jual di semua sisi. Per faktur: nomor faktur kode 03 di Rantai Pajak Penjualan (tanggal faktur "
                + "masa ini) dicocokkan dengan faktur keluaran Coretax kode 03; buku = pendapatan posted transaksinya, DJP = "
                + "harga jual (dpp) Coretax. Dilaporkan: dppFp03 SPT Masa PPN.";
        boolean anyFp03 = !ours.isEmpty() || !djpRows.isEmpty() || (reported != null && reported.signum() != 0);
        Amounts amounts = new Amounts(book, reported, djp);
        Status status = fp03Status(anyFp03, ours.isEmpty(), filing.isPresent(), fakturs.isPresent(), amounts, items);
        return line(LineCode.PPN_FP03, status, amounts, basis, explanations, items);
    }

    /** One faktur kode 03 of Balaka; row is the Coretax faktur with the same number, null when there is none. */
    private static Item fp03Item(SalesTaxChainService.FakturLink faktur, Map<String, Object> row, boolean shared,
                                 Map<UUID, BigDecimal> revenue, boolean imported) {
        BigDecimal djpDpp = row == null ? null : amount(row, "dpp");
        BigDecimal hargaJual = shared ? null : revenue.getOrDefault(faktur.transactionId(), BigDecimal.ZERO);
        String note = null;
        if (shared) {
            note = "Transaksi memuat lebih dari satu faktur kode 03; harga jual per faktur tidak bisa dipisahkan dari pendapatan";
        } else if (row == null && imported) {
            note = "Tidak ada di faktur keluaran Coretax";
        }
        BigDecimal difference = djpDpp == null || hargaJual == null ? null : djpDpp.subtract(hargaJual);
        return new Item(faktur.transactionNumber(), faktur.fakturNumber(), hargaJual, djpDpp, difference, note);
    }

    private static Item coretaxOnlyFp03Item(Map<String, Object> row) {
        String reference = text(row, "referensi");
        return new Item(reference, text(row, NOMOR_FAKTUR), null, amount(row, "dpp"), null,
                "Ada di Coretax, tidak tercatat sebagai faktur kode 03 di Balaka"
                        + (reference == null ? "" : " (referensi " + reference + ")"));
    }

    private Status fp03Status(boolean anyFp03, boolean noneInBalaka, boolean filed, boolean imported, Amounts amounts,
                              List<Item> items) {
        if (!anyFp03 && imported) {
            return Status.MATCHED;
        }
        if (!filed && anyFp03) {
            return Status.NOT_FILED;
        }
        if (!imported) {
            return noneInBalaka && filed && amounts.reported() == null ? Status.MATCHED : Status.NOT_IMPORTED;
        }
        boolean itemDiff = items.stream().anyMatch(i -> i.bookAmount() == null || i.djpAmount() == null
                || i.difference().abs().compareTo(tolerance) > 0);
        return itemDiff || differs(amounts.reported(), amounts.book()) || differs(amounts.djp(), amounts.book())
                ? Status.DIFFERENCE : Status.MATCHED;
    }

    private Line ppnPayable(YearMonth period, Ledger ledger, Map<String, String> explanations) {
        CompanyConfig config = companyConfigService.getConfig();
        if (config.getOutputTaxAccount() == null || config.getInputTaxAccount() == null) {
            return line(LineCode.PPN_PAYABLE, Status.NOT_CONFIGURED, new Amounts(null, null, null),
                    "Akun PPN keluaran dan PPN masukan belum diisi di Pengaturan Perusahaan.", explanations, List.of());
        }
        BigDecimal book = ledger.credits(config.getOutputTaxAccount()).subtract(ledger.debits(config.getInputTaxAccount()));
        Optional<TaxFiling> filing = filing(TaxFilingType.PPN, period);
        BigDecimal reported = filing.map(TaxFilingCheckService::netPayable).orElse(null);
        LedgerRows djpLedger = ledgerRows(period);
        BigDecimal djp = djpLedger.imported() ? djpLedger.taxReturn(KAP_PPN).negate() : null;
        BigDecimal paid = djpLedger.payments(KAP_PPN, KJS_MASA);

        String basis = "Buku: kredit akun PPN keluaran " + config.getOutputTaxAccount().getAccountCode()
                + " dikurangi debit akun PPN masukan " + config.getInputTaxAccount().getAccountCode()
                + " masa ini. Dilaporkan: ppnKeluaran - ppnMasukanDikreditkan bila diisi, selain itu kurang bayar - "
                + "lebih bayar. DJP: baris TaxReturn KAP " + KAP_PPN + DJP_LEDGER_OF_MASA
                + (djpLedger.imported() ? "; pembayaran KJS " + KJS_MASA + ": " + paid : "") + ".";
        Status status;
        if (filing.isEmpty()) {
            status = Status.NOT_FILED;
        } else if (!djpLedger.imported()) {
            status = Status.NOT_IMPORTED;
        } else {
            BigDecimal kurangBayar = Objects.requireNonNullElse(filing.get().getKurangBayar(), BigDecimal.ZERO);
            boolean unpaid = kurangBayar.subtract(paid).compareTo(tolerance) > 0;
            BigDecimal djpPayable = kurangBayar.subtract(Objects.requireNonNullElse(filing.get().getLebihBayar(), BigDecimal.ZERO));
            status = differs(reported, book) || differs(djp, djpPayable) || unpaid ? Status.DIFFERENCE : Status.MATCHED;
        }
        return line(LineCode.PPN_PAYABLE, status, new Amounts(book, reported, djp), basis, explanations, List.of());
    }

    private Line pph21(YearMonth period, Ledger ledger, Map<String, String> explanations) {
        JournalTemplate template;
        try {
            template = payrollReconciliationService.resolvePayrollTemplate();
        } catch (IllegalStateException e) {
            return line(LineCode.PPH21, Status.NOT_CONFIGURED, new Amounts(null, null, null), e.getMessage(), explanations, List.of());
        }
        Optional<ChartOfAccount> account = template.getLines().stream()
                .filter(l -> l.getPosition() == JournalPosition.CREDIT && l.getAccount() != null && l.getFormula() != null
                        && "pph21".equals(l.getFormula().trim()))
                .map(JournalTemplateLine::getAccount).findFirst();
        if (account.isEmpty()) {
            return line(LineCode.PPH21, Status.NOT_CONFIGURED, new Amounts(null, null, null),
                    "Template payroll tidak punya baris kredit berakun tetap dengan formula pph21.", explanations, List.of());
        }
        UUID payrollTemplateId = template.getId();
        BigDecimal book = ledger.credits(account.get()).subtract(ledger.debits(account.get(),
                e -> e.getTransaction().getJournalTemplate() != null
                        && payrollTemplateId.equals(e.getTransaction().getJournalTemplate().getId())));
        Optional<TaxFiling> filing = filing(TaxFilingType.PPH21, period);
        BigDecimal reported = filing.map(f -> sumLines(f, List.of("pph21Pegawai", "pph21BukanPegawai"))).orElse(null);
        LedgerRows djpLedger = ledgerRows(period);
        BigDecimal djp = djpLedger.imported() ? djpLedger.taxReturn(KAP_PPH21).negate() : null;
        String basis = "Buku: kredit akun hutang PPh 21 " + account.get().getAccountCode()
                + " masa ini, dikurangi debit dari jurnal payroll (kelebihan potong Desember). Dilaporkan: pph21Pegawai + "
                + "pph21BukanPegawai. DJP: baris TaxReturn KAP " + KAP_PPH21 + DJP_LEDGER_OF_MASA + ".";
        Status status;
        if (filing.isEmpty()) {
            status = Status.NOT_FILED;
        } else if (!djpLedger.imported()) {
            status = Status.NOT_IMPORTED;
        } else {
            status = differs(reported, book) || differs(djp, reported) ? Status.DIFFERENCE : Status.MATCHED;
        }
        return line(LineCode.PPH21, status, new Amounts(book, reported, djp), basis, explanations, List.of());
    }

    private Line pph23Credit(YearMonth period, Map<String, String> explanations) {
        ChartOfAccount account;
        try {
            account = withholdingAccountResolver.taxCreditPph23Account();
        } catch (IllegalStateException e) {
            return line(LineCode.PPH23_CREDIT, Status.NOT_CONFIGURED, new Amounts(null, null, null), e.getMessage(), explanations, List.of());
        }
        BigDecimal book = new Ledger(period).debits(account);
        Optional<TaxReferenceImport> bupots = imported(TaxReferenceType.BUPOT_DITERIMA, period);
        List<Map<String, Object>> rows = bupots.map(i -> validBupotRows(i).stream()
                .filter(r -> "PPH23".equalsIgnoreCase(text(r, "jenisPajak").replace(" ", ""))).toList()).orElse(List.of());
        BigDecimal djp = bupots.map(i -> sum(rows, "pph")).orElse(null);
        Map<UUID, JournalEntryRepository.TransactionAmount> revenue = journalEntryRepository.findPostedRevenueByTransaction()
                .stream().collect(Collectors.toMap(JournalEntryRepository.TransactionAmount::transactionId, r -> r));
        List<TaxTransactionDetail> counterpartyDetails = rows.isEmpty() ? List.of()
                : java.util.stream.Stream.of(TaxType.PPN_KELUARAN, TaxType.PPH_23)
                        .flatMap(t -> taxDetailRepository.findAllByTaxTypeWithTransaction(t).stream())
                        .filter(d -> d.getCounterpartyNpwp() != null)
                        .toList();
        // Recurring invoices of equal value: each transaction backs at most one bupot of the masa, earliest bupot first.
        Set<UUID> used = new HashSet<>();
        List<Item> items = rows.stream()
                .sorted(Comparator.comparing((Map<String, Object> r) -> text(r, "tanggalBupot"))
                        .thenComparing(r -> text(r, NOMOR_BUPOT)))
                .map(r -> withMasaSource(bupotItem(r, revenue, counterpartyDetails, used), r)).toList();

        String basis = "Buku: debit akun " + account.getAccountCode() + " masa ini. DJP: PPh bukti potong PPh 23 diterima "
                + "(Coretax) dengan masaPajak masa ini, atau tanggal bupot masa ini bila masaPajak kosong; AMENDMENT "
                + "menggantikan bupot bernomor sama. Per bupot: invoice "
                + "dicari dari referensiNomor, lalu dari NPWP pemotong + DPP di invoice, lalu di transaksi pendapatan posted "
                + "dengan NPWP lawan transaksi yang sama dan pendapatan = DPP; PPh seharusnya = 2% x nilai tersebut.";
        Status status;
        if (bupots.isEmpty()) {
            status = Status.NOT_IMPORTED;
        } else {
            boolean itemDiff = items.stream().anyMatch(i -> i.bookAmount() == null
                    || i.difference().abs().compareTo(tolerance) > 0);
            status = itemDiff || differs(djp, book) ? Status.DIFFERENCE : Status.MATCHED;
        }
        return line(LineCode.PPH23_CREDIT, status, new Amounts(book, null, djp), basis, explanations, items);
    }

    private Line pph25(YearMonth period, Ledger ledger, Map<String, String> explanations) {
        List<ChartOfAccount> accounts = chartOfAccountRepository.findBySelfTestRoleOrderByAccountCodeAsc(SelfTestRole.PREPAID_PPH25);
        if (accounts.isEmpty()) {
            return line(LineCode.PPH25, Status.NOT_CONFIGURED, new Amounts(null, null, null),
                    "Belum ada akun dengan peran \"" + SelfTestRole.PREPAID_PPH25.getIndonesianName()
                            + "\" di bagan akun.", explanations, List.of());
        }
        BigDecimal book = accounts.stream().map(ledger::debits).reduce(BigDecimal.ZERO, BigDecimal::add);
        Optional<TaxFiling> filing = filing(TaxFilingType.PPH25, period);
        BigDecimal expected = filing.map(f -> f.reported("angsuran")).orElse(null);
        LedgerRows djpLedger = ledgerRows(period);
        BigDecimal djp = djpLedger.imported() ? djpLedger.payments(KAP_PPH25, KJS_MASA) : null;
        String basis = "Buku: debit akun " + accounts.stream().map(ChartOfAccount::getAccountCode).collect(Collectors.joining(", "))
                + " masa ini. Seharusnya: angsuran di register Angsuran PPh 25. DJP: pembayaran KAP " + KAP_PPH25 + " KJS "
                + KJS_MASA + DJP_LEDGER_OF_MASA + ".";
        Status status;
        if (expected == null) {
            status = Status.NOT_FILED;
        } else if (djp == null) {
            status = Status.NOT_IMPORTED;
        } else {
            boolean missingPayment = expected.signum() > 0 && djp.signum() == 0;
            status = missingPayment || differs(djp, expected) || differs(book, expected) ? Status.DIFFERENCE : Status.MATCHED;
        }
        return line(LineCode.PPH25, status, new Amounts(book, expected, djp), basis, explanations, List.of());
    }

    /**
     * PPh Final 4(2) on rent of land/buildings. A rent journal debits an account with role RENT_PPH42 or
     * PREPAID_RENT_PPH42 and credits only cash/bank or liability accounts: a payment, or an accrual. The amortisation
     * of prepaid rent (credit to the prepaid asset) and opening balances (credit to equity) are not rent journals.
     */
    private static boolean cashBankOrLiability(JournalEntry j) {
        return Boolean.TRUE.equals(j.getAccount().getIsCashBank())
                || j.getAccount().getAccountType() == com.artivisi.accountingfinance.enums.AccountType.LIABILITY;
    }

    private Line pph4a2Sewa(YearMonth period, Map<String, String> explanations) {
        List<ChartOfAccount> rentAccounts = new ArrayList<>(
                chartOfAccountRepository.findBySelfTestRoleOrderByAccountCodeAsc(SelfTestRole.RENT_PPH42));
        rentAccounts.addAll(chartOfAccountRepository.findBySelfTestRoleOrderByAccountCodeAsc(SelfTestRole.PREPAID_RENT_PPH42));
        if (rentAccounts.isEmpty()) {
            return line(LineCode.PPH4A2_SEWA, Status.NOT_CONFIGURED, new Amounts(null, null, null),
                    "Belum ada akun dengan peran \"" + SelfTestRole.RENT_PPH42.getIndonesianName() + "\" atau \""
                            + SelfTestRole.PREPAID_RENT_PPH42.getIndonesianName() + "\" di bagan akun.",
                    explanations, List.of());
        }
        List<ChartOfAccount> payables = chartOfAccountRepository.findByAccountName(PPH4A2_PAYABLE).stream()
                .filter(a -> a.getAccountType() == com.artivisi.accountingfinance.enums.AccountType.LIABILITY
                        && !Boolean.TRUE.equals(a.getIsHeader()))
                .toList();
        if (payables.size() != 1) {
            return line(LineCode.PPH4A2_SEWA, Status.NOT_CONFIGURED, new Amounts(null, null, null),
                    "Bagan akun harus memuat tepat satu akun kewajiban bernama '" + PPH4A2_PAYABLE + "', ditemukan "
                            + payables.size(), explanations, List.of());
        }
        ChartOfAccount payable = payables.get(0);
        Set<UUID> rentIds = rentAccounts.stream().map(ChartOfAccount::getId).collect(Collectors.toSet());

        Map<UUID, com.artivisi.accountingfinance.entity.Transaction> journals = new java.util.LinkedHashMap<>();
        journalEntryRepository.findPostedLinesByAccountsExcludingClosing(rentIds, period.atDay(1), period.atEndOfMonth())
                .forEach(j -> journals.putIfAbsent(j.getTransaction().getId(), j.getTransaction()));
        List<RentJournal> rent = journals.values().stream().map(t -> rentJournal(t, rentIds, payable))
                .flatMap(Optional::stream).toList();
        List<Item> items = rent.stream().map(RentJournal::item).toList();
        BigDecimal grossTotal = rent.stream().map(RentJournal::gross).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal book = items.stream().map(Item::bookAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        Optional<TaxFiling> filing = filing(TaxFilingType.PPH23_UNIFIKASI, period);
        BigDecimal reported = filing.map(f -> f.reported("pph4a2")).orElse(null);
        LedgerRows djpLedger = ledgerRows(period);
        BigDecimal djp = djpLedger.imported() ? djpLedger.payments(KAP_PPH4A2, KJS_SEWA) : null;

        String basis = "Buku: sewa tanah/bangunan yang dibayar atau diakru masa ini (debit akun "
                + rentAccounts.stream().map(ChartOfAccount::getAccountCode).collect(Collectors.joining(", "))
                + " dengan kredit kas/bank atau kewajiban; amortisasi sewa dibayar di muka tidak dihitung; reklasifikasi keluar dari akun sewa masa ini mengurangi bruto), PPh = 10% x "
                + "bruto " + grossTotal.toPlainString() + ". Per transaksi: PPh yang dipotong = kredit akun "
                + payable.getAccountCode() + ". Dilaporkan: pph4a2 SPT Masa PPh Unifikasi. DJP: pembayaran KAP "
                + KAP_PPH4A2 + " KJS " + KJS_SEWA + DJP_LEDGER_OF_MASA + ".";
        BigDecimal withheldTotal = items.stream().map(Item::djpAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        Amounts amounts = new Amounts(book, reported, djp);
        Status status = pph4a2Status(amounts, withheldTotal, djpLedger.imported(), filing.isPresent());
        return line(LineCode.PPH4A2_SEWA, status, amounts, basis, explanations, items);
    }

    private record RentJournal(Item item, BigDecimal gross) {}

    /**
     * A transaction touching the rent accounts: a rent journal (net debit, every credit on cash/bank or a liability),
     * a reclass out of the rent accounts (net credit, no cash/bank or liability debit; reduces the masa base), or
     * neither (amortisation, opening balance, refund, accrual reversal).
     */
    private Optional<RentJournal> rentJournal(com.artivisi.accountingfinance.entity.Transaction t, Set<UUID> rentIds,
                                                     ChartOfAccount payable) {
        BigDecimal gross = t.getJournalEntries().stream().filter(j -> rentIds.contains(j.getAccount().getId()))
                .map(j -> j.getDebitAmount().subtract(j.getCreditAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (gross.signum() < 0) {
            boolean reclass = t.getJournalEntries().stream().filter(j -> j.getDebitAmount().signum() > 0)
                    .noneMatch(TaxFilingCheckService::cashBankOrLiability);
            if (!reclass) {
                return Optional.empty();
            }
            BigDecimal expected = gross.multiply(PPH4A2_SEWA_RATE).setScale(0, RoundingMode.HALF_UP);
            return Optional.of(new RentJournal(new Item(t.getTransactionNumber(), t.getDescription(), expected,
                    BigDecimal.ZERO, expected.negate(), "Reklasifikasi keluar dari akun sewa " + gross.negate().toPlainString()
                            + "; mengurangi bruto masa ini, PPh " + expected.toPlainString()), gross));
        }
        boolean paidOrAccrued = t.getJournalEntries().stream()
                .filter(j -> j.getCreditAmount().signum() > 0)
                .allMatch(TaxFilingCheckService::cashBankOrLiability);
        if (!paidOrAccrued || gross.signum() == 0) {
            return Optional.empty();
        }
        BigDecimal withheld = t.getJournalEntries().stream().filter(j -> j.getAccount().getId().equals(payable.getId()))
                .map(j -> j.getCreditAmount().subtract(j.getDebitAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal expected = gross.multiply(PPH4A2_SEWA_RATE).setScale(0, RoundingMode.HALF_UP);
        String counterparty = taxDetailRepository.findAllByTransactionIdOrderByTaxTypeAsc(t.getId()).stream()
                .filter(d -> d.getTaxType() == TaxType.PPH_42 && d.getCounterpartyName() != null)
                .map(TaxTransactionDetail::getCounterpartyName).findFirst().orElse(t.getDescription());
        return Optional.of(new RentJournal(new Item(t.getTransactionNumber(), counterparty, expected, withheld,
                withheld.subtract(expected), "Sewa bruto " + gross.toPlainString() + "; PPh 10% = " + expected.toPlainString()
                        + "; dipotong (kredit " + payable.getAccountCode() + ") " + withheld.toPlainString()), gross));
    }

    private Status pph4a2Status(Amounts amounts, BigDecimal withheldTotal, boolean ledgerImported, boolean filed) {
        BigDecimal book = amounts.book();
        BigDecimal reported = amounts.reported();
        BigDecimal djp = amounts.djp();
        boolean anyRent = book.signum() != 0 || withheldTotal.signum() != 0
                || (reported != null && reported.signum() != 0) || (djp != null && djp.signum() != 0);
        boolean itemDiff = withheldTotal.subtract(book).abs().compareTo(tolerance) > 0;
        if (!anyRent) {
            return Status.MATCHED;
        }
        if (!ledgerImported) {
            return Status.NOT_IMPORTED;
        }
        if (!filed) {
            // Rent without withholding and without setoran is a difference, not only a missing filing
            return itemDiff || differs(djp, book) ? Status.DIFFERENCE : Status.NOT_FILED;
        }
        // The filing exists; a missing pph4a2 line means nothing was reported
        BigDecimal reportedPph = reported == null ? BigDecimal.ZERO : reported;
        return itemDiff || differs(reportedPph, book) || differs(djp, book) ? Status.DIFFERENCE : Status.MATCHED;
    }

    // ==================== Helpers ====================

    private Item bupotItem(Map<String, Object> row, Map<UUID, JournalEntryRepository.TransactionAmount> revenue,
                           List<TaxTransactionDetail> counterpartyDetails, Set<UUID> used) {
        BigDecimal dpp = amount(row, "dpp");
        BigDecimal pph = amount(row, "pph");
        String reference = text(row, "referensiNomor");
        String bupotNumber = text(row, NOMOR_BUPOT);
        Optional<Invoice> invoice = Optional.empty();
        if (reference != null) {
            invoice = invoiceRepository.findByInvoiceNumber(reference.trim());
        }
        if (invoice.isPresent()) {
            return bupotItem(invoice.get().getInvoiceNumber(), bupotNumber, invoice.get().getAmount(), pph, null);
        }
        String npwp = npwp16(text(row, "npwpPemotong"));
        if (npwp.isEmpty()) {
            return new Item(reference, bupotNumber, null, pph, null, "Bupot tanpa NPWP pemotong");
        }
        LocalDate date = LocalDate.parse(text(row, "tanggalBupot"));
        invoice = invoiceRepository.findIssuedWithPayments().stream()
                .filter(i -> i.getClient() != null && npwp16(i.getClient().getNpwp()).equals(npwp))
                .filter(i -> withinTolerance(i.getAmount(), dpp))
                .filter(i -> !i.getInvoiceDate().isAfter(date))
                .max(Comparator.comparing(Invoice::getInvoiceDate));
        if (invoice.isPresent()) {
            return bupotItem(invoice.get().getInvoiceNumber(), bupotNumber, invoice.get().getAmount(), pph,
                    "Dicocokkan dari NPWP pemotong dan DPP invoice");
        }
        Optional<JournalEntryRepository.TransactionAmount> transaction = counterpartyDetails.stream()
                .filter(d -> npwp16(d.getCounterpartyNpwp()).equals(npwp))
                .map(d -> revenue.get(d.getTransaction().getId()))
                .filter(Objects::nonNull)
                .distinct()
                .filter(r -> !used.contains(r.transactionId()))
                .filter(r -> withinTolerance(r.amount(), dpp))
                .filter(r -> !r.transactionDate().isAfter(date))
                .max(Comparator.comparing(JournalEntryRepository.TransactionAmount::transactionDate));
        if (transaction.isPresent()) {
            used.add(transaction.get().transactionId());
            return bupotItem(transaction.get().transactionNumber(), bupotNumber, transaction.get().amount(), pph,
                    "Dicocokkan dari NPWP lawan transaksi dan pendapatan = DPP");
        }
        return new Item(reference, bupotNumber, null, pph, null,
                "Tidak ada invoice atau transaksi pendapatan dengan NPWP " + npwp + " dan nilai " + dpp);
    }

    /** Appends to the item note whether the bupot's masa came from masaPajak or from tanggalBupot (issue #68). */
    private static Item withMasaSource(Item item, Map<String, Object> row) {
        String masaPajak = text(row, TaxReferenceService.MASA_PAJAK);
        String source = masaPajak != null
                ? "Masa dari masaPajak " + masaPajak
                : "Masa dari tanggalBupot " + text(row, "tanggalBupot") + " (masaPajak kosong)";
        String note = item.note() == null ? source : item.note() + "; " + source;
        return new Item(item.invoiceNumber(), item.documentNumber(), item.bookAmount(), item.djpAmount(),
                item.difference(), note);
    }

    private static Item bupotItem(String source, String bupotNumber, BigDecimal base, BigDecimal pph, String note) {
        BigDecimal expected = base.multiply(PPH23_RATE).setScale(0, RoundingMode.HALF_UP);
        return new Item(source, bupotNumber, expected, pph, pph.subtract(expected), note);
    }

    private boolean withinTolerance(BigDecimal a, BigDecimal b) {
        return a.subtract(b).abs().compareTo(tolerance) <= 0;
    }

    /** NPWP as 16 digits: a 15-digit NPWP gets the leading 0 of the 16-digit form. Empty when absent. */
    static String npwp16(String value) {
        String d = digits(value);
        return d.length() == 15 ? "0" + d : d;
    }

    /**
     * Bupot rows that count: cancelled/rejected/replaced dropped; then one row per nomorBupot + NPWP pemotong. The
     * AMENDMENT (pembetulan) wins over the NORMAL row it replaces, which Coretax keeps in the list with the same
     * number; identical duplicates (migrated legacy bupot listed several times) count once.
     */
    private static List<Map<String, Object>> validBupotRows(TaxReferenceImport batch) {
        Map<String, Map<String, Object>> byNumber = new java.util.LinkedHashMap<>();
        batch.getRows().stream().map(TaxReferenceRow::getData)
                .filter(r -> r.get(STATUS) == null || !BUPOT_VOID_STATUS.matcher(String.valueOf(r.get(STATUS))).matches())
                .forEach(r -> byNumber.merge(text(r, NOMOR_BUPOT) + "|" + npwp16(text(r, "npwpPemotong")), r,
                        (kept, next) -> !isAmendment(kept) && isAmendment(next) ? next : kept));
        return List.copyOf(byNumber.values());
    }

    private static boolean isAmendment(Map<String, Object> row) {
        return row.get(STATUS) != null && BUPOT_AMENDMENT.matcher(String.valueOf(row.get(STATUS)).trim()).matches();
    }

    /** Book, reported (SPT) and DJP (Coretax) amounts of a line; each null when not available. */
    private record Amounts(BigDecimal book, BigDecimal reported, BigDecimal djp) {}

    private Line line(LineCode code, Status status, Amounts amounts, String basis, Map<String, String> explanations,
                      List<Item> items) {
        BigDecimal book = amounts.book();
        BigDecimal reported = amounts.reported();
        BigDecimal djp = amounts.djp();
        BigDecimal difference = null;
        if (book != null && reported != null) {
            difference = reported.subtract(book);
        } else if (book != null && djp != null) {
            difference = djp.subtract(book);
        }
        return new Line(code, code.getLabel(), status, book, reported, djp, difference, basis,
                explanations.get(code.name()), items);
    }

    private boolean differs(BigDecimal a, BigDecimal b) {
        return a != null && b != null && a.subtract(b).abs().compareTo(tolerance) > 0;
    }

    /** The latest pembetulan that was reported (not NOT_FILED) for the masa. */
    private Optional<TaxFiling> filing(TaxFilingType type, YearMonth period) {
        return taxFilingRepository.findByFilters(type, period.getYear()).stream()
                .filter(f -> f.getPeriodMonth() != null && f.getPeriodMonth() == period.getMonthValue())
                .filter(f -> f.getStatus() != TaxFilingStatus.NOT_FILED)
                .max(Comparator.comparing(TaxFiling::getPembetulanNo));
    }

    private static BigDecimal netPayable(TaxFiling filing) {
        BigDecimal output = filing.reported("ppnKeluaran");
        BigDecimal input = filing.reported("ppnMasukanDikreditkan");
        if (output != null && input != null) {
            return output.subtract(input);
        }
        return Objects.requireNonNullElse(filing.getKurangBayar(), BigDecimal.ZERO)
                .subtract(Objects.requireNonNullElse(filing.getLebihBayar(), BigDecimal.ZERO));
    }

    private static BigDecimal sumLines(TaxFiling filing, List<String> keys) {
        return keys.stream().map(filing::reported).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private Optional<TaxReferenceImport> imported(TaxReferenceType type, YearMonth period) {
        return importRepository.findWithRows(type, period.getYear(), period.getMonthValue());
    }

    private static List<Map<String, Object>> validRows(TaxReferenceImport batch) {
        return batch.getRows().stream().map(TaxReferenceRow::getData)
                .filter(r -> r.get(STATUS) == null || !VOID_STATUS.matcher(String.valueOf(r.get(STATUS))).matches())
                .toList();
    }

    private static BigDecimal sum(List<Map<String, Object>> rows, String field) {
        return rows.stream().map(r -> amount(r, field)).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    static BigDecimal amount(Map<String, Object> row, String field) {
        Object value = row.get(field);
        if (value == null) {
            return BigDecimal.ZERO;
        }
        return new BigDecimal(value.toString());
    }

    private static String text(Map<String, Object> row, String field) {
        Object value = row.get(field);
        return value == null ? null : value.toString();
    }

    private static String digits(String value) {
        return value == null ? "" : value.replaceAll("\\D", "");
    }

    /** Buku besar rows of a masa, from the imports of that month onwards (DJP posts a masa in later months). */
    private LedgerRows ledgerRows(YearMonth period) {
        List<TaxReferenceImport> imports = importRepository.findFrom(TaxReferenceType.BUKU_BESAR,
                period.getYear() * 12 + period.getMonthValue());
        boolean imported = imports.stream()
                .anyMatch(i -> YearMonth.of(i.getPeriodYear(), i.getPeriodMonth()).isAfter(period));
        String start = period.atDay(1).toString();
        String end = period.atEndOfMonth().toString();
        List<Map<String, Object>> rows = imports.stream().flatMap(i -> i.getRows().stream()).map(TaxReferenceRow::getData)
                .filter(r -> start.equals(r.get("periodStart")) && end.equals(r.get("periodEnd")))
                .filter(r -> !Boolean.parseBoolean(String.valueOf(r.get("isCancelled"))))
                .toList();
        return new LedgerRows(imported, rows);
    }

    private record LedgerRows(boolean imported, List<Map<String, Object>> rows) {

        BigDecimal taxReturn(String kap) {
            return rows.stream().filter(r -> kap.equals(String.valueOf(r.get("revenueCode"))))
                    .filter(r -> "TaxReturn".equalsIgnoreCase(String.valueOf(r.get("accountingTypeCode"))))
                    .map(r -> amount(r, "amount")).reduce(BigDecimal.ZERO, BigDecimal::add);
        }

        BigDecimal payments(String kap, String kjs) {
            return rows.stream().filter(r -> kap.equals(String.valueOf(r.get("revenueCode"))))
                    .filter(r -> kjs.equals(String.valueOf(r.get("paymentCode"))))
                    .filter(r -> "Payment".equalsIgnoreCase(String.valueOf(r.get("accountingTypeCode"))))
                    .map(r -> amount(r, "amount")).reduce(BigDecimal.ZERO, BigDecimal::add);
        }
    }

    /** Posted, non-closing journal lines of the masa, loaded per account on first use. */
    private final class Ledger {
        private final YearMonth period;
        private final Map<UUID, List<JournalEntry>> byAccount = new java.util.HashMap<>();

        Ledger(YearMonth period) {
            this.period = period;
        }

        private List<JournalEntry> lines(ChartOfAccount account) {
            return byAccount.computeIfAbsent(account.getId(), id -> journalEntryRepository
                    .findPostedLinesByAccountsExcludingClosing(Set.of(id), period.atDay(1), period.atEndOfMonth()));
        }

        BigDecimal credits(ChartOfAccount account) {
            return lines(account).stream().map(JournalEntry::getCreditAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        }

        BigDecimal debits(ChartOfAccount account) {
            return debits(account, e -> true);
        }

        BigDecimal debits(ChartOfAccount account, Predicate<JournalEntry> filter) {
            return lines(account).stream().filter(filter).map(JournalEntry::getDebitAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
        }
    }
}
