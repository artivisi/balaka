package com.artivisi.accountingfinance.functional;

import com.artivisi.accountingfinance.entity.BankStatementItem;
import com.artivisi.accountingfinance.entity.ChartOfAccount;
import com.artivisi.accountingfinance.entity.CompanyBankAccount;
import com.artivisi.accountingfinance.enums.StatementItemMatchStatus;
import com.artivisi.accountingfinance.entity.User;
import com.artivisi.accountingfinance.functional.service.ServiceTestDataInitializer;
import com.artivisi.accountingfinance.repository.BankStatementItemRepository;
import com.artivisi.accountingfinance.repository.BankStatementParserConfigRepository;
import com.artivisi.accountingfinance.repository.ChartOfAccountRepository;
import com.artivisi.accountingfinance.repository.TransactionRepository;
import com.artivisi.accountingfinance.repository.UserRepository;
import com.artivisi.accountingfinance.service.ChartOfAccountService;
import com.artivisi.accountingfinance.service.CompanyBankAccountService;
import com.artivisi.accountingfinance.service.DeviceAuthService;
import com.artivisi.accountingfinance.ui.PlaywrightTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.playwright.APIRequest;
import com.microsoft.playwright.APIRequestContext;
import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.options.FilePayload;
import com.microsoft.playwright.options.FormData;
import com.microsoft.playwright.options.RequestOptions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Payments of posted payroll runs (#63). Years 2207 (API) and 2208 (web) belong to this class.
 */
@DisplayName("Payroll payments")
@Import(ServiceTestDataInitializer.class)
class PayrollPaymentTest extends PlaywrightTestBase {

    @org.springframework.beans.factory.annotation.Autowired
    private com.artivisi.accountingfinance.TestWages testWages;

    private static final String FEE_ACCOUNT = "5.2.01";
    private static final String NET_PAY_ACCOUNT = "2.1.10";
    private static final String SALARY_ACCOUNT = "5.1.01";
    private static final SecureRandom RANDOM = new SecureRandom();

    @Autowired private UserRepository userRepository;
    @Autowired private DeviceAuthService deviceAuthService;
    @Autowired private ChartOfAccountRepository accountRepository;
    @Autowired private ChartOfAccountService accountService;
    @Autowired private CompanyBankAccountService bankAccountService;
    @Autowired private BankStatementParserConfigRepository parserConfigRepository;
    @Autowired private BankStatementItemRepository statementItemRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private APIRequestContext api;
    private String token;

    private record Bank(UUID companyAccountId, String glCode) {}

    @BeforeEach
    void setUpApi() {
        api = playwright.request().newContext(new APIRequest.NewContextOptions().setBaseURL(baseUrl())
                .setExtraHTTPHeaders(Map.of("X-Forwarded-For",
                        "10.63." + RANDOM.nextInt(256) + "." + RANDOM.nextInt(256))));
        User admin = userRepository.findByUsername("admin")
                .orElseThrow(() -> new IllegalStateException("Seeded user missing: admin"));
        token = deviceAuthService.createServiceToken(admin, "payroll-payment-" + shortId(), "payroll-payment-test",
                "payroll:write,tax-export:read,bank-recon:read,bank-recon:write,transactions:post", 60).getTokenHash();
    }

    @AfterEach
    void tearDownApi() {
        api.dispose();
    }

    @Test
    @DisplayName("Partial payments, pending drafts count against outstanding, fee line, delete returns the amount, list filter")
    void payPartialDuplicateAndDelete() throws Exception {
        String runId = postedRun("2207-01");
        Bank bank = newBank();

        JsonNode before = read(get("/api/payroll/" + runId + "/payments"));
        JsonNode netPay = liability(before, "NET_PAY");
        BigDecimal accrued = netPay.get("accrued").decimalValue();
        assertThat(accrued).isEqualByComparingTo(jdbcTemplate.queryForObject(
                "SELECT total_net_pay FROM payroll_runs WHERE id = ?", BigDecimal.class, UUID.fromString(runId)));
        assertThat(netPay.get("accountCode").asText()).isEqualTo(NET_PAY_ACCOUNT);
        assertThat(liability(before, "BPJS").get("accrued").decimalValue()).isPositive();
        assertThat(liability(before, "PPH21").get("accountCode").asText()).isEqualTo("2.1.20");

        BigDecimal half = accrued.divide(BigDecimal.valueOf(2), 0, java.math.RoundingMode.DOWN);
        BigDecimal rest = accrued.subtract(half);

        APIResponse draft = post("/api/payroll/" + runId + "/payments",
                payment("NET_PAY", "2207-02-03", bank.glCode(), half, BigDecimal.ZERO, null, false));
        assertThat(draft.status()).as(draft.text()).isEqualTo(201);
        JsonNode draftResult = read(draft);
        assertThat(draftResult.get("created").asBoolean()).isTrue();
        assertThat(draftResult.get("payment").get("transactionStatus").asText()).isEqualTo("DRAFT");
        JsonNode afterDraft = liability(draftResult, "NET_PAY");
        assertThat(afterDraft.get("pending").decimalValue()).isEqualByComparingTo(half);
        assertThat(afterDraft.get("paid").decimalValue()).isEqualByComparingTo("0");
        assertThat(afterDraft.get("outstanding").decimalValue()).isEqualByComparingTo(rest);
        String draftPaymentId = draftResult.get("payment").get("id").asText();
        UUID draftTransactionId = UUID.fromString(draftResult.get("payment").get("transactionId").asText());

        assertRefused(runId, bank, accrued, half);

        APIResponse posted = post("/api/payroll/" + runId + "/payments",
                payment("NET_PAY", "2207-02-04", bank.glCode(), rest, new BigDecimal("6500"), FEE_ACCOUNT, true));
        assertThat(posted.status()).as(posted.text()).isEqualTo(201);
        JsonNode postedResult = read(posted);
        assertThat(postedResult.get("payment").get("transactionStatus").asText()).isEqualTo("POSTED");
        JsonNode afterPost = liability(postedResult, "NET_PAY");
        assertThat(afterPost.get("paid").decimalValue()).isEqualByComparingTo(rest);
        assertThat(afterPost.get("outstanding").decimalValue()).isEqualByComparingTo("0");
        assertThat(lines(UUID.fromString(postedResult.get("payment").get("transactionId").asText()))).containsExactlyInAnyOrder(
                NET_PAY_ACCOUNT + " D " + rest.setScale(2),
                FEE_ACCOUNT + " D 6500.00",
                bank.glCode() + " C " + rest.add(new BigDecimal("6500")).setScale(2));
        assertThat(outstandingRunIds()).doesNotContain(runId);

        // A payment draft is edited only by deleting and recording it again.
        APIResponse edit = api.put("/api/transactions/" + draftTransactionId, bearer().setHeader("Content-Type", "application/json")
                .setData(Map.of("description", "ubah")));
        assertThat(edit.status()).as(edit.text()).isIn(400, 409);

        assertDeleteReleases(runId, draftPaymentId, draftTransactionId, half);
        String postedPaymentId = postedResult.get("payment").get("id").asText();
        APIResponse deletePosted = api.delete("/api/payroll/" + runId + "/payments/" + postedPaymentId, bearer());
        assertThat(deletePosted.status()).as(deletePosted.text()).isEqualTo(409);
    }

    /** A duplicate of the pending draft, a fee without an account and a non-cash/bank account are refused. */
    private void assertRefused(String runId, Bank bank, BigDecimal accrued, BigDecimal half) throws Exception {
        // The full amount again: the pending draft already counts, so this would pay twice.
        APIResponse duplicate = post("/api/payroll/" + runId + "/payments",
                payment("NET_PAY", "2207-02-03", bank.glCode(), accrued, BigDecimal.ZERO, null, false));
        assertThat(duplicate.status()).as(duplicate.text()).isEqualTo(409);
        assertThat(read(duplicate).get("message").asText()).contains("melebihi sisa").contains("menunggu posting " + half);

        APIResponse feeWithoutAccount = post("/api/payroll/" + runId + "/payments",
                payment("NET_PAY", "2207-02-03", bank.glCode(), BigDecimal.ONE, new BigDecimal("6500"), null, false));
        assertThat(feeWithoutAccount.status()).as(feeWithoutAccount.text()).isEqualTo(400);
        APIResponse notCashBank = post("/api/payroll/" + runId + "/payments",
                payment("NET_PAY", "2207-02-03", FEE_ACCOUNT, BigDecimal.ONE, BigDecimal.ZERO, null, false));
        assertThat(notCashBank.status()).as(notCashBank.text()).isEqualTo(400);

        assertThat(outstandingRunIds()).contains(runId);
    }

    /** Deleting the pending draft removes its transaction and returns its amount to outstanding. */
    private void assertDeleteReleases(String runId, String draftPaymentId, UUID draftTransactionId, BigDecimal half)
            throws Exception {
        APIResponse deleted = api.delete("/api/payroll/" + runId + "/payments/" + draftPaymentId, bearer());
        assertThat(deleted.status()).as(deleted.text()).isEqualTo(200);
        JsonNode afterDelete = liability(read(deleted), "NET_PAY");
        assertThat(afterDelete.get("pending").decimalValue()).isEqualByComparingTo("0");
        assertThat(afterDelete.get("outstanding").decimalValue()).isEqualByComparingTo(half);
        assertThat(transactionRepository.findById(draftTransactionId)).isEmpty();
        assertThat(outstandingRunIds()).contains(runId);
    }

    @Test
    @DisplayName("A POSTED run without a journal (imported from 21_payroll_runs.csv) has no outstanding liability")
    void postedRunWithoutJournal() throws Exception {
        UUID importedRun = jdbcTemplate.queryForObject("INSERT INTO payroll_runs (payroll_period, period_start, "
                + "period_end, status, total_net_pay, posted_at) VALUES ('2207-06', '2207-06-01', '2207-06-30', "
                + "'POSTED', 5000000, NOW()) RETURNING id", UUID.class);
        assertThat(liability(read(get("/api/payroll/" + importedRun + "/payments")), "NET_PAY")
                .get("outstanding").decimalValue()).isZero();
        assertThat(outstandingRunIds()).doesNotContain(importedRun.toString());
    }

    @Test
    @DisplayName("Salary booked outside payroll blocks posting until confirmed, then is reclassified onto the liability")
    void reclassifyAndPostGuard() throws Exception {
        String runId = approvedRun("2207-02");
        Bank bank = newBank();
        BigDecimal salary = new BigDecimal("3000000");
        String[] source = postedJournal("2207-02-25", "Gaji Februari 2207 via bank", SALARY_ACCOUNT, bank.glCode(), salary);
        String sourceId = source[0];
        String sourceNumber = source[1];

        APIResponse blocked = post("/api/payroll/" + runId + "/post", Map.of());
        assertThat(blocked.status()).as(blocked.text()).isEqualTo(409);
        assertThat(read(blocked).get("message").asText()).contains(sourceNumber).contains("confirmSalaryBookedOutside");
        APIResponse confirmed = post("/api/payroll/" + runId + "/post?confirmSalaryBookedOutside=true", Map.of());
        assertThat(confirmed.status()).as(confirmed.text()).isEqualTo(200);

        APIResponse tooMuch = post("/api/payroll/" + runId + "/payments/reclassify",
                reclassify(sourceId, "NET_PAY", salary.add(BigDecimal.ONE), null, false));
        assertThat(tooMuch.status()).as(tooMuch.text()).isEqualTo(409);
        assertThat(read(tooMuch).get("message").asText()).contains("melebihi sisa beban " + SALARY_ACCOUNT);

        APIResponse runJournal = post("/api/payroll/" + runId + "/payments/reclassify",
                reclassify(jdbcTemplate.queryForObject("SELECT id_transaction FROM payroll_runs WHERE id = ?", UUID.class,
                        UUID.fromString(runId)).toString(), "NET_PAY", BigDecimal.ONE, null, false));
        assertThat(runJournal.status()).as(runJournal.text()).isEqualTo(400);

        APIResponse ok = post("/api/payroll/" + runId + "/payments/reclassify", reclassify(sourceId, "NET_PAY", salary, null, true));
        assertThat(ok.status()).as(ok.text()).isEqualTo(201);
        JsonNode payment = read(ok).get("payment");
        assertThat(payment.get("kind").asText()).isEqualTo("RECLASSIFY");
        assertThat(payment.get("paymentDate").asText()).isEqualTo("2207-02-25");
        assertThat(payment.get("expenseAccountCode").asText()).isEqualTo(SALARY_ACCOUNT);
        assertThat(payment.get("sourceTransactionNumber").asText()).isEqualTo(sourceNumber);
        assertThat(payment.get("transactionStatus").asText()).isEqualTo("POSTED");
        assertThat(liability(read(ok), "NET_PAY").get("paid").decimalValue()).isEqualByComparingTo(salary);
        assertThat(lines(UUID.fromString(payment.get("transactionId").asText()))).containsExactlyInAnyOrder(
                NET_PAY_ACCOUNT + " D 3000000.00", SALARY_ACCOUNT + " C 3000000.00");

        APIResponse again = post("/api/payroll/" + runId + "/payments/reclassify", reclassify(sourceId, "NET_PAY", BigDecimal.ONE, null, false));
        assertThat(again.status()).as(again.text()).isEqualTo(409);

        // The reclassification credits the salary account, so the period's salary booked outside the run is gone.
        JsonNode period = read(get("/api/payroll/reconciliation/2207-02"));
        assertThat(period.get("ledgerOutsideRun").decimalValue()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("A bank line backs one payment: matched on creation, the same request returns it, delete releases the line")
    void bankLineIdempotent() throws Exception {
        String runId = postedRun("2207-03");
        Bank bank = newBank();
        UUID statementId = importStatement(bank, "2207-04-01", "2207-04-30", "50000000", "47993500",
                """
                Tanggal,Keterangan,Cabang,Debit,Credit,Saldo
                05/04/2207,"Transfer Gaji Maret",0316,2006500.00,,47993500.00
                """);
        UUID reconId = createRecon(statementId);
        BankStatementItem item = statementItemRepository.findByBankStatementIdOrderByLineNumberAsc(statementId).get(0);
        Map<String, Object> request = bankLine(reconId, item.getId(), "NET_PAY");

        APIResponse created = post("/api/payroll/" + runId + "/payments/from-bank-line", request);
        assertThat(created.status()).as(created.text()).isEqualTo(201);
        JsonNode payment = read(created).get("payment");
        assertThat(payment.get("amount").decimalValue()).isEqualByComparingTo("2000000");
        assertThat(payment.get("feeAmount").decimalValue()).isEqualByComparingTo("6500");
        assertThat(payment.get("paymentDate").asText()).isEqualTo("2207-04-05");
        assertThat(payment.get("bankAccountCode").asText()).isEqualTo(bank.glCode());
        assertThat(payment.get("bankStatementItemId").asText()).isEqualTo(item.getId().toString());
        BankStatementItem matched = statementItemRepository.findById(item.getId()).orElseThrow();
        assertThat(matched.getMatchStatus()).isEqualTo(StatementItemMatchStatus.MATCHED);

        APIResponse repeated = post("/api/payroll/" + runId + "/payments/from-bank-line", request);
        assertThat(repeated.status()).as(repeated.text()).isEqualTo(200);
        assertThat(read(repeated).get("created").asBoolean()).isFalse();
        assertThat(read(repeated).get("payment").get("id").asText()).isEqualTo(payment.get("id").asText());
        assertThat(read(get("/api/payroll/" + runId + "/payments")).get("payments").size()).isEqualTo(1);

        APIResponse otherLiability = post("/api/payroll/" + runId + "/payments/from-bank-line", bankLine(reconId, item.getId(), "BPJS"));
        assertThat(otherLiability.status()).as(otherLiability.text()).isEqualTo(409);

        APIResponse deleted = api.delete("/api/payroll/" + runId + "/payments/" + payment.get("id").asText(), bearer());
        assertThat(deleted.status()).as(deleted.text()).isEqualTo(200);
        assertThat(statementItemRepository.findById(item.getId()).orElseThrow().getMatchStatus())
                .isEqualTo(StatementItemMatchStatus.UNMATCHED);
    }

    @Test
    @DisplayName("Web: pay from the run page, confirm posting over salary booked outside, reclassify from reconciliation")
    void webFlow() throws Exception {
        String paidRunId = postedRun("2208-01");
        Bank bank = newBank();
        BigDecimal accrued = liability(read(get("/api/payroll/" + paidRunId + "/payments")), "NET_PAY").get("accrued").decimalValue();

        loginAsAdmin();
        navigateTo("/payroll?outstandingNetPay=true");
        assertThat(page.locator("a[href='/payroll/" + paidRunId + "']").first()).isVisible();

        navigateTo("/payroll/" + paidRunId);
        assertThat(page.getByTestId("liability-NET_PAY").getByTestId("outstanding"))
                .hasText(format(accrued));
        page.locator("#payment-liability").selectOption("NET_PAY");
        page.locator("#payment-date").fill("2208-02-03");
        page.locator("#payment-bank").selectOption(bank.glCode());
        page.locator("#payment-amount").fill(accrued.toPlainString());
        page.locator("#payment-autopost").check();
        page.locator("#btn-add-payment").click();
        waitForPageLoad();
        assertThat(page.getByTestId("success-message")).containsText("diposting");
        assertThat(page.getByTestId("liability-NET_PAY").getByTestId("paid")).hasText(format(accrued));
        assertThat(page.getByTestId("liability-NET_PAY").getByTestId("outstanding")).hasText("0");
        assertThat(page.getByTestId("payment-row").getByTestId("payment-status")).hasText("POSTED");

        // A second payment above the outstanding is refused on the page.
        page.locator("#payment-date").fill("2208-02-03");
        page.locator("#payment-bank").selectOption(bank.glCode());
        page.locator("#payment-amount").fill("1");
        page.locator("#btn-add-payment").click();
        waitForPageLoad();
        assertThat(page.getByTestId("error-message")).containsText("melebihi sisa");

        String guardedRunId = approvedRun("2208-02");
        String sourceNumber = postedJournal("2208-02-26", "Gaji Februari 2208 via bank", SALARY_ACCOUNT, bank.glCode(),
                new BigDecimal("2500000"))[1];
        navigateTo("/payroll/" + guardedRunId);
        assertThat(page.getByTestId("salary-booked-outside")).containsText(sourceNumber);
        page.locator("#confirm-salary-outside").check();
        page.onDialog(dialog -> dialog.accept());
        page.locator("#btn-post").click();
        waitForPageLoad();
        assertThat(page.getByTestId("status-badge")).containsText("Posted");

        navigateTo("/payroll/reconciliation?year=2208");
        page.getByTestId("reclassify-" + sourceNumber).click();
        waitForPageLoad();
        assertThat(page.getByTestId("source-journal")).containsText(sourceNumber);
        page.locator("#reclass-run").selectOption(guardedRunId);
        page.locator("#reclass-liability").selectOption("NET_PAY");
        page.locator("#reclass-amount").fill("2500000");
        page.locator("#reclass-autopost").check();
        page.locator("#btn-reclassify").click();
        waitForPageLoad();
        assertThat(page).hasURL(java.util.regex.Pattern.compile(".*/payroll/" + guardedRunId + ".*"));
        assertThat(page.getByTestId("payment-row")).containsText("Reklasifikasi");
        assertThat(page.getByTestId("payment-row")).containsText(sourceNumber);
        assertThat(page.getByTestId("liability-NET_PAY").getByTestId("paid")).hasText("2,500,000");
    }

    // ==================== Helpers ====================

    private static String format(BigDecimal amount) {
        return String.format(java.util.Locale.US, "%,d", amount.setScale(0, java.math.RoundingMode.HALF_UP).longValueExact());
    }

    private String approvedRun(String period) throws Exception {
        APIResponse created = post("/api/payroll", Map.of("payrollPeriod", period));
        assertThat(created.status()).as(created.text()).isEqualTo(201);
        String id = read(created).get("id").asText();
        APIResponse calculated = post("/api/payroll/" + id + "/calculate", wageBody(5000000));
        assertThat(calculated.status()).as(calculated.text()).isEqualTo(200);
        APIResponse approved = post("/api/payroll/" + id + "/approve", Map.of());
        assertThat(approved.status()).as(approved.text()).isEqualTo(200);
        return id;
    }

    private String postedRun(String period) throws Exception {
        String id = approvedRun(period);
        APIResponse posted = post("/api/payroll/" + id + "/post", Map.of());
        assertThat(posted.status()).as(posted.text()).isEqualTo(200);
        return id;
    }

    /** A posted free-form journal DR debitCode / CR creditCode; returns its id and number. */
    private String[] postedJournal(String date, String description, String debitCode, String creditCode,
                                 BigDecimal amount) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("transactionDate", date);
        request.put("description", description);
        request.put("lines", List.of(
                Map.of("accountId", accountId(debitCode).toString(), "debit", amount, "credit", 0),
                Map.of("accountId", accountId(creditCode).toString(), "debit", 0, "credit", amount)));
        APIResponse created = post("/api/transactions/journal-entry", request);
        assertThat(created.status()).as(created.text()).isEqualTo(201);
        String id = read(created).get("transactionId").asText();
        APIResponse posted = post("/api/transactions/" + id + "/post", Map.of());
        assertThat(posted.status()).as(posted.text()).isEqualTo(200);
        return new String[] {id, read(posted).get("transactionNumber").asText()};
    }

    private static Map<String, Object> payment(String liability, String date, String bankCode, BigDecimal amount,
                                               BigDecimal fee, String feeAccount, boolean autoPost) {
        Map<String, Object> request = new HashMap<>();
        request.put("liability", liability);
        request.put("paymentDate", date);
        request.put("bankAccountCode", bankCode);
        request.put("amount", amount);
        request.put("feeAmount", fee);
        if (feeAccount != null) {
            request.put("feeAccountCode", feeAccount);
        }
        request.put("autoPost", autoPost);
        return request;
    }

    private static Map<String, Object> reclassify(String sourceId, String liability, BigDecimal amount,
                                                  String expenseAccountCode, boolean autoPost) {
        Map<String, Object> request = new HashMap<>();
        request.put("sourceTransactionId", sourceId);
        request.put("liability", liability);
        request.put("amount", amount);
        if (expenseAccountCode != null) {
            request.put("expenseAccountCode", expenseAccountCode);
        }
        request.put("autoPost", autoPost);
        return request;
    }

    private static Map<String, Object> bankLine(UUID reconId, UUID itemId, String liability) {
        Map<String, Object> request = new HashMap<>();
        request.put("reconciliationId", reconId.toString());
        request.put("statementItemId", itemId.toString());
        request.put("liability", liability);
        request.put("feeAmount", new BigDecimal("6500"));
        request.put("feeAccountCode", FEE_ACCOUNT);
        request.put("autoPost", false);
        return request;
    }

    private static JsonNode liability(JsonNode body, String liability) {
        for (JsonNode node : body.get("liabilities")) {
            if (liability.equals(node.get("liability").asText())) {
                return node;
            }
        }
        throw new AssertionError("No liability " + liability + " in " + body);
    }

    private List<String> outstandingRunIds() throws Exception {
        List<String> ids = new ArrayList<>();
        APIResponse response = get("/api/payroll?outstandingNetPay=true&size=100");
        assertThat(response.status()).as(response.text()).isEqualTo(200);
        for (JsonNode run : read(response).get("content")) {
            ids.add(run.get("id").asText());
        }
        return ids;
    }

    private List<String> lines(UUID transactionId) {
        return jdbcTemplate.query("SELECT a.account_code, je.debit_amount, je.credit_amount FROM journal_entries je "
                        + "JOIN chart_of_accounts a ON a.id = je.id_account WHERE je.id_transaction = ?",
                (rs, n) -> rs.getBigDecimal(2).signum() > 0
                        ? rs.getString(1) + " D " + rs.getBigDecimal(2)
                        : rs.getString(1) + " C " + rs.getBigDecimal(3),
                transactionId);
    }

    private UUID accountId(String code) {
        return accountRepository.findByAccountCode(code)
                .orElseThrow(() -> new IllegalStateException("Seeded account missing: " + code)).getId();
    }

    /** A GL bank account under 1.1 linked to a company bank account, so it is a cash/bank account. */
    private Bank newBank() {
        String suffix = shortId();
        ChartOfAccount parent = accountRepository.findByAccountCode("1.1")
                .orElseThrow(() -> new IllegalStateException("Seeded account 1.1 missing"));
        ChartOfAccount gl = new ChartOfAccount();
        gl.setAccountCode("1.1.P" + suffix);
        gl.setAccountName("Bank Payroll " + suffix);
        gl.setParent(parent);
        gl = accountService.create(gl);

        CompanyBankAccount account = new CompanyBankAccount();
        account.setBankName("Bank Payroll " + suffix);
        account.setAccountNumber("PP" + suffix);
        account.setAccountName("PT ArtiVisi Intermedia");
        account.setCurrencyCode("IDR");
        account.setIsDefault(false);
        account.setGlAccount(gl);
        account = bankAccountService.create(account);
        return new Bank(account.getId(), gl.getAccountCode());
    }

    private UUID importStatement(Bank bank, String start, String end, String opening, String closing, String csv)
            throws Exception {
        UUID configId = parserConfigRepository.findAllByOrderByConfigNameAsc().stream()
                .filter(c -> "BCA - CSV Standar".equals(c.getConfigName())).findFirst()
                .orElseThrow(() -> new IllegalStateException("Seeded parser config missing")).getId();
        APIResponse response = api.post("/api/bank-reconciliation/statements/import", bearer().setMultipart(FormData.create()
                .set("bankAccountId", bank.companyAccountId().toString())
                .set("parserConfigId", configId.toString())
                .set("periodStart", start)
                .set("periodEnd", end)
                .set("openingBalance", opening)
                .set("closingBalance", closing)
                .set("file", new FilePayload("payroll.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8)))));
        assertThat(response.status()).as(response.text()).isEqualTo(201);
        return UUID.fromString(read(response).get("id").asText());
    }

    private UUID createRecon(UUID statementId) throws Exception {
        APIResponse response = post("/api/bank-reconciliation/reconciliations", Map.of("bankStatementId", statementId.toString()));
        assertThat(response.status()).as(response.text()).isEqualTo(201);
        return UUID.fromString(read(response).get("id").asText());
    }

    private static String shortId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private RequestOptions bearer() {
        return RequestOptions.create().setHeader("Authorization", "Bearer " + token);
    }

    private APIResponse get(String path) {
        return api.get(path, bearer());
    }

    private APIResponse post(String path, Object body) {
        return api.post(path, bearer().setHeader("Content-Type", "application/json").setData(body));
    }

    private JsonNode read(APIResponse response) throws Exception {
        return objectMapper.readTree(response.text());
    }

    /** Sets every employee's Gaji Pokok to the amount and returns the calculate request body. */
    private java.util.Map<String, Object> wageBody(long monthlyWage) {
        testWages.setForAllEmployees(java.math.BigDecimal.valueOf(monthlyWage));
        return java.util.Map.of("jkkRiskClass", 1);
    }
}
