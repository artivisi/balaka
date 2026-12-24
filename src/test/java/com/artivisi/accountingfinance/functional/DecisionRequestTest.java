package com.artivisi.accountingfinance.functional;

import com.artivisi.accountingfinance.entity.FiscalPeriod;
import com.artivisi.accountingfinance.entity.JournalEntry;
import com.artivisi.accountingfinance.entity.Transaction;
import com.artivisi.accountingfinance.entity.User;
import com.artivisi.accountingfinance.enums.Role;
import com.artivisi.accountingfinance.functional.service.ServiceTestDataInitializer;
import com.artivisi.accountingfinance.repository.ChartOfAccountRepository;
import com.artivisi.accountingfinance.repository.TransactionRepository;
import com.artivisi.accountingfinance.repository.UserRepository;
import com.artivisi.accountingfinance.service.DeviceAuthService;
import com.artivisi.accountingfinance.service.FiscalPeriodService;
import com.artivisi.accountingfinance.ui.PlaywrightTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.playwright.APIRequest;
import com.microsoft.playwright.APIRequestContext;
import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.options.FormData;
import com.microsoft.playwright.options.RequestOptions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Consultant decision requests (#69). Journals are dated 2002-03..05 (past: option dates may not be in the future;
 * no fiscal period exists for those months, so they are open). 2030-01 is a closed fiscal period for the refusal case.
 */
@DisplayName("Consultant decision requests")
@Import(ServiceTestDataInitializer.class)
class DecisionRequestTest extends PlaywrightTestBase {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String PASSWORD = "password";

    @Autowired private UserRepository userRepository;
    @Autowired private DeviceAuthService deviceAuthService;
    @Autowired private ChartOfAccountRepository accountRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private FiscalPeriodService fiscalPeriodService;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private TransactionTemplate transactionTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private APIRequestContext api;
    private String token;

    @BeforeEach
    void setUpApi() {
        api = playwright.request().newContext(new APIRequest.NewContextOptions().setBaseURL(baseUrl())
                .setExtraHTTPHeaders(Map.of("X-Forwarded-For",
                        "10.69." + RANDOM.nextInt(256) + "." + RANDOM.nextInt(256))));
        User admin = userRepository.findByUsername("admin")
                .orElseThrow(() -> new IllegalStateException("Seeded user missing: admin"));
        token = deviceAuthService.createServiceToken(admin, "decision-" + shortId(), "decision-test",
                "transactions:post,decisions:read,decisions:write", 60).getTokenHash();
    }

    @AfterEach
    void tearDownApi() {
        api.dispose();
    }

    @Test
    @DisplayName("Journal options: validation, consultant picks an option, draft created once, posting executes")
    void journalOptions() throws Exception {
        UUID receipt = journal("2002-03-10", "Pelunasan dipotong PPh 23 orang pribadi " + shortId(),
                Map.of("1.1.26", "120000", "1.1.02", "5880000"), Map.of("1.1.10", "6000000"));
        String writeOffDescription = "Hapus kredit PPh 23 tanpa bupot " + shortId();

        rejectsInvalidOptions(receipt);

        Map<String, Object> request = writeOffRequest(receipt, writeOffDescription);
        APIResponse created = post("/api/decisions", request);
        assertThat(created.status()).as(created.text()).isEqualTo(201);
        JsonNode decision = read(created);
        UUID id = UUID.fromString(decision.get("id").asText());
        assertThat(decision.get("status").asText()).isEqualTo("OPEN");
        assertThat(decision.get("subject").get("label").asText()).contains("Pelunasan dipotong PPh 23");
        assertThat(decision.get("options")).hasSize(2);
        JsonNode optionA = decision.get("options").get(0);
        assertThat(optionA.get("key").asText()).isEqualTo("A");
        assertThat(optionA.get("recommended").asBoolean()).isTrue();
        assertThat(optionA.get("journal").get("lines").get(0).get("accountCode").asText()).isEqualTo("5.8.04");
        assertThat(optionA.get("journal").get("lines").get(0).get("fiscalTreatment").asText()).isEqualTo("Tidak dapat dikurangkan");
        assertThat(optionA.get("journal").get("total").decimalValue()).isEqualByComparingTo("120000");
        assertThat(decision.get("options").get(1).get("key").asText()).isEqualTo("B");
        assertThat(eventTypes(decision)).containsExactly("CREATED");

        // An internal request on the same subject is invisible to the consultant
        Map<String, Object> internal = base("FREE_TEXT", "TRANSACTION", receipt, null, "INTERNAL");
        internal.put("title", "Catatan internal " + shortId());
        APIResponse internalCreated = post("/api/decisions", internal);
        assertThat(internalCreated.status()).as(internalCreated.text()).isEqualTo(201);
        UUID internalId = UUID.fromString(read(internalCreated).get("id").asText());

        User consultant = createUser(Role.CONSULTANT);
        loginAs(consultant);
        navigateTo("/decisions");
        assertThat(page.locator("[data-testid='decision-row'][data-id='" + id + "']")).hasCount(1);
        assertThat(page.locator("[data-testid='decision-row'][data-id='" + internalId + "']")).hasCount(0);
        Response hidden = page.navigate(baseUrl() + "/decisions/" + internalId);
        assertThat(hidden.status()).isEqualTo(404);

        navigateTo("/decisions/" + id);
        Locator option = page.locator("[data-testid='decision-option'][data-key='A']");
        assertThat(option.locator("[data-testid='option-recommended']")).isVisible();
        assertThat(option.locator("[data-testid='journal-line'][data-account='5.8.04'] [data-testid='line-debit']")).hasText("120.000");
        assertThat(option.locator("[data-testid='journal-line'][data-account='1.1.26'] [data-testid='line-credit']")).hasText("120.000");
        page.locator("#answer-option-A").check();
        page.locator("#answer-option-text").fill("Pembayar orang pribadi, bupot tidak akan terbit");
        page.locator("#btn-answer-option").click();
        assertThat(page.locator("[data-testid='flash-success']")).hasText("Jawaban disimpan");
        assertThat(page.locator("[data-testid='decision-status']")).hasText("Dijawab");
        assertThat(page.locator("[data-testid='answer-option']")).hasText("opsi A");
        assertThat(page.locator("[data-testid='decision-transaction']")).hasAttribute("data-status", "DRAFT");
        assertThat(page.locator("[data-testid='pending-draft']")).isVisible();
        assertThat(page.locator("[data-testid='answer-panel']")).hasCount(0);

        // A second selection is refused by the server, not only hidden
        String csrf = page.locator("meta[name='_csrf']").getAttribute("content");
        APIResponse second = page.request().post(baseUrl() + "/decisions/" + id + "/answer", RequestOptions.create()
                .setMaxRedirects(0)
                .setForm(FormData.create().set("_csrf", csrf).set("kind", "OPTION").set("option", "B")));
        assertThat(second.status()).isEqualTo(302);
        navigateTo("/decisions/" + id);
        assertThat(page.locator("[data-testid='flash-error']")).hasText("Permintaan sudah dijawab; jawaban kedua ditolak");

        JsonNode answered = read(get("/api/decisions/" + id));
        assertThat(answered.get("status").asText()).isEqualTo("ANSWERED");
        assertThat(answered.get("answer").get("kind").asText()).isEqualTo("OPTION");
        assertThat(answered.get("answer").get("option").asText()).isEqualTo("A");
        assertThat(answered.get("answer").get("answeredBy").asText()).isEqualTo(consultant.getUsername());
        assertThat(answered.get("transactions")).hasSize(1);
        assertThat(answered.get("pendingDraft").asBoolean()).isTrue();
        assertThat(eventTypes(answered)).containsExactly("CREATED", "ANSWERED", "DRAFT_CREATED");
        UUID draftId = UUID.fromString(answered.get("transactions").get(0).get("transactionId").asText());
        assertDraft(draftId, id, writeOffDescription);

        // The preparer cannot reopen or withdraw while the draft exists
        APIResponse challenge = post("/api/decisions/" + id + "/challenge", Map.of("text", "Pakai opsi B"));
        assertThat(challenge.status()).as(challenge.text()).isEqualTo(409);
        assertThat(read(challenge).get("message").asText()).contains("hapus draft itu dulu");

        APIResponse posted = post("/api/transactions/" + draftId + "/post", Map.of());
        assertThat(posted.status()).as(posted.text()).isEqualTo(200);
        JsonNode executed = read(get("/api/decisions/" + id));
        assertThat(executed.get("status").asText()).isEqualTo("EXECUTED");
        assertThat(executed.get("executedBy").asText()).isEqualTo("admin");
        assertThat(executed.get("pendingDraft").asBoolean()).isFalse();
        assertThat(eventTypes(executed)).containsExactly("CREATED", "ANSWERED", "DRAFT_CREATED", "EXECUTED");
        APIResponse withdrawExecuted = post("/api/decisions/" + id + "/withdraw", Map.of("text", "tidak perlu"));
        assertThat(withdrawExecuted.status()).as(withdrawExecuted.text()).isEqualTo(409);
    }

    @Test
    @DisplayName("Changed subject blocks the answer until revised; free text, link and complete")
    void subjectChangeAndFreeText() throws Exception {
        UUID draft = draftJournal("2002-04-05", "Jasa vendor kategori belum jelas " + shortId(),
                Map.of("5.9.99", "2000000"), Map.of("1.1.02", "2000000"));
        Map<String, Object> request = base("FREE_TEXT", "TRANSACTION", draft, null, "CONSULTANT");
        APIResponse created = post("/api/decisions", request);
        assertThat(created.status()).as(created.text()).isEqualTo(201);
        UUID id = UUID.fromString(read(created).get("id").asText());

        // Posting the subject changes it; the consultant's answer is refused
        APIResponse posted = post("/api/transactions/" + draft + "/post", Map.of());
        assertThat(posted.status()).as(posted.text()).isEqualTo(200);
        assertThat(read(get("/api/decisions/" + id)).get("subject").get("changed").asBoolean()).isTrue();

        User consultant = createUser(Role.CONSULTANT);
        loginAs(consultant);
        navigateTo("/decisions/" + id);
        assertThat(page.locator("[data-testid='subject-changed']")).isVisible();
        page.locator("#answer-text").fill("Termasuk jasa teknik");
        page.locator("#btn-answer-text").click();
        assertThat(page.locator("[data-testid='flash-error']")).containsText("berubah sejak permintaan dibuat");
        assertThat(page.locator("[data-testid='decision-status']")).hasText("Terbuka");

        Map<String, Object> revise = new HashMap<>();
        revise.put("title", request.get("title"));
        revise.put("context", "Transaksi sudah diposting; pertanyaan tetap sama");
        revise.put("options", List.of());
        revise.put("comment", "Subjek diposting");
        APIResponse revised = put("/api/decisions/" + id, revise);
        assertThat(revised.status()).as(revised.text()).isEqualTo(200);
        assertThat(read(revised).get("status").asText()).isEqualTo("OPEN");
        assertThat(read(revised).get("subject").get("changed").asBoolean()).isFalse();

        navigateTo("/decisions/" + id);
        page.locator("#answer-text").fill("Termasuk jasa teknik");
        page.locator("#btn-answer-text").click();
        assertThat(page.locator("[data-testid='decision-status']")).hasText("Dijawab");
        assertThat(page.locator("[data-testid='answer-text']")).hasText("Termasuk jasa teknik");

        APIResponse completeWithoutNote = post("/api/decisions/" + id + "/complete", Map.of("text", " "));
        assertThat(completeWithoutNote.status()).as(completeWithoutNote.text()).isEqualTo(400);
        APIResponse linked = post("/api/decisions/" + id + "/transactions", Map.of("transactionId", draft.toString()));
        assertThat(linked.status()).as(linked.text()).isEqualTo(200);
        assertThat(read(linked).get("transactions").get(0).get("linkType").asText()).isEqualTo("LINKED");
        APIResponse completed = post("/api/decisions/" + id + "/complete", Map.of("text", "Bupot PPh 23 diterbitkan kode jasa teknik"));
        assertThat(completed.status()).as(completed.text()).isEqualTo(200);
        JsonNode done = read(completed);
        assertThat(done.get("status").asText()).isEqualTo("EXECUTED");
        assertThat(eventTypes(done)).containsExactly("CREATED", "REVISED", "ANSWERED", "RESULT_LINKED", "EXECUTED");
    }

    @Test
    @DisplayName("Value choice with a typed value; proposal corrected, revised, accepted; withdraw; roles")
    void valueChoiceProposalAndRoles() throws Exception {
        Map<String, Object> valueRequest = base("VALUE_CHOICE", "TAX_CHECK_LINE", null, "2002-03/PPH23_CREDIT", "CONSULTANT");
        valueRequest.put("allowTypedValue", true);
        valueRequest.put("options", List.of(valueOption("Jasa teknik", "24-104-01"), valueOption("Jasa manajemen", "24-104-02")));
        APIResponse valueCreated = post("/api/decisions", valueRequest);
        assertThat(valueCreated.status()).as(valueCreated.text()).isEqualTo(201);
        UUID valueId = UUID.fromString(read(valueCreated).get("id").asText());
        assertThat(read(valueCreated).get("subject").get("label").asText()).isEqualTo("Pemeriksaan pajak 2002-03 - Kredit PPh 23 (bukti potong diterima)");

        Map<String, Object> duplicate = base("VALUE_CHOICE", "TAX_CHECK_LINE", null, "2002-03/PPH23_CREDIT", "CONSULTANT");
        duplicate.put("allowTypedValue", false);
        duplicate.put("options", List.of(valueOption("Satu", "24-104-01"), valueOption("Dua", "24-104-01")));
        APIResponse duplicateCreated = post("/api/decisions", duplicate);
        assertThat(duplicateCreated.status()).as(duplicateCreated.text()).isEqualTo(400);
        assertThat(read(duplicateCreated).get("message").asText()).isEqualTo("Opsi B: nilai 24-104-01 sudah ada di opsi lain");

        Map<String, Object> proposal = base("PROPOSAL_REVIEW", "ACCOUNT", accountId("1.1.26"), null, "CONSULTANT");
        proposal.put("options", List.of(dataOption("Hapus baris 3 lampiran", Map.of("row", 3, "action", "delete"))));
        APIResponse proposalCreated = post("/api/decisions", proposal);
        assertThat(proposalCreated.status()).as(proposalCreated.text()).isEqualTo(201);
        UUID proposalId = UUID.fromString(read(proposalCreated).get("id").asText());

        User auditor = createUser(Role.AUDITOR);
        loginAs(auditor);
        navigateTo("/decisions/" + valueId);
        assertThat(page.locator("[data-testid='decision-status']")).hasText("Terbuka");
        assertThat(page.locator("[data-testid='answer-panel']")).hasCount(0);
        assertThat(page.locator("[data-testid='manage-panel']")).hasCount(0);

        User consultant = createUser(Role.CONSULTANT);
        loginAs(consultant);
        Response newForm = page.navigate(baseUrl() + "/decisions/new");
        assertThat(newForm.status()).isEqualTo(403);

        navigateTo("/decisions/" + valueId);
        page.locator("#answer-value").fill("24-100-03");
        page.locator("#btn-answer-value").click();
        assertThat(page.locator("[data-testid='answer-value']")).hasText("24-100-03");

        navigateTo("/decisions/" + proposalId);
        assertThat(page.locator("[data-testid='option-data']")).containsText("delete");
        page.locator("#answer-correction").fill("Baris 3 dipindah ke baris 5, bukan dihapus");
        page.locator("#btn-answer-correction").click();
        assertThat(page.locator("[data-testid='answer-kind']")).hasText("Mengoreksi usulan");

        JsonNode value = read(get("/api/decisions/" + valueId));
        assertThat(value.get("answer").get("kind").asText()).isEqualTo("VALUE");
        assertThat(value.get("answer").get("value").asText()).isEqualTo("24-100-03");
        JsonNode list = read(get("/api/decisions?subjectType=TAX_CHECK_LINE&subjectRef=2002-03/PPH23_CREDIT&page=0&size=20"));
        assertThat(list.get("items")).anySatisfy(i -> assertThat(i.get("id").asText()).isEqualTo(valueId.toString()));

        // The correction goes back to the preparer, who revises; the consultant then accepts
        Map<String, Object> revise = new HashMap<>();
        revise.put("title", proposal.get("title"));
        revise.put("context", proposal.get("context"));
        revise.put("options", List.of(dataOption("Pindah baris 3 ke baris 5", Map.of("row", 3, "action", "move", "to", 5))));
        APIResponse revised = put("/api/decisions/" + proposalId, revise);
        assertThat(revised.status()).as(revised.text()).isEqualTo(200);
        assertThat(read(revised).get("status").asText()).isEqualTo("REOPENED");
        assertThat(read(revised).get("answer").isNull()).isTrue();

        navigateTo("/decisions/" + proposalId);
        page.locator("#btn-answer-accept").click();
        assertThat(page.locator("[data-testid='answer-kind']")).hasText("Menerima usulan");
        JsonNode accepted = read(get("/api/decisions/" + proposalId));
        assertThat(accepted.get("status").asText()).isEqualTo("ANSWERED");
        assertThat(accepted.get("transactions")).isEmpty();
        assertThat(eventTypes(accepted)).containsExactly("CREATED", "ANSWERED", "REVISED", "ANSWERED");

        Map<String, Object> toWithdraw = base("FREE_TEXT", "ACCOUNT", accountId("1.1.26"), null, "CONSULTANT");
        UUID withdrawId = UUID.fromString(read(post("/api/decisions", toWithdraw)).get("id").asText());
        APIResponse withdrawn = post("/api/decisions/" + withdrawId + "/withdraw", Map.of("text", "Sudah dijawab lisan"));
        assertThat(withdrawn.status()).as(withdrawn.text()).isEqualTo(200);
        assertThat(read(withdrawn).get("status").asText()).isEqualTo("WITHDRAWN");
        APIResponse again = post("/api/decisions/" + withdrawId + "/withdraw", Map.of("text", "lagi"));
        assertThat(again.status()).as(again.text()).isEqualTo(409);
    }

    @Test
    @DisplayName("Web form creates journal options from a transaction; validation errors keep the entries")
    void webForm() throws Exception {
        UUID receipt = journal("2002-05-12", "Pelunasan web " + shortId(),
                Map.of("1.1.26", "80000", "1.1.02", "3920000"), Map.of("1.1.10", "4000000"));
        loginAsAdmin();
        navigateTo("/transactions/" + receipt);
        page.locator("#btn-ask-consultant").click();
        page.waitForURL(java.util.regex.Pattern.compile(".*/decisions/new\\?.*"));
        assertThat(page.locator("#decision-subject-type")).hasValue("TRANSACTION");
        assertThat(page.locator("#decision-subject-id")).hasValue(receipt.toString());

        String title = "Kredit PPh 23 web " + shortId();
        page.locator("#decision-type").selectOption("JOURNAL_OPTIONS");
        page.locator("#decision-visibility").selectOption("CONSULTANT");
        page.locator("#decision-title").fill(title);
        page.locator("#decision-context").fill("Bupot tidak diterima");
        page.locator("#btn-add-option").click();
        page.locator("#btn-add-option").click();
        fillOption(0, "Hapus ke beban", "5.8.04", "1.1.26", "80000", "80000");
        // Option B unbalanced: the server refuses and the form keeps what was typed
        fillOption(1, "Tagih pelanggan", "1.1.10", "1.1.26", "80000", "70000");
        page.locator("#btn-save-decision").click();
        assertThat(page.locator("[data-testid='flash-error']"))
                .hasText("Opsi B: Journal entry is unbalanced: total debits=80000, total credits=70000");
        assertThat(page.locator("#decision-title")).hasValue(title);
        assertThat(page.locator("#option-label-1")).hasValue("Tagih pelanggan");

        page.locator("#option-1-credit-1").fill("80000");
        page.locator("#btn-save-decision").click();
        assertThat(page.locator("[data-testid='flash-success']")).hasText("Permintaan keputusan dibuat: " + title);
        assertThat(page.locator("[data-testid='decision-option']")).hasCount(2);
        assertThat(page.locator("[data-testid='decision-option'][data-key='B'] [data-testid='option-label']")).hasText("B. Tagih pelanggan");
        assertThat(page.locator("[data-testid='decision-option'][data-key='B'] [data-testid='journal-line'][data-account='1.1.10'] [data-testid='line-debit']"))
                .hasText("80.000");
        assertThat(page.locator("[data-testid='decision-subject']")).containsText("Pelunasan web");
    }

    // ==================== Steps ====================

    private void rejectsInvalidOptions(UUID receipt) throws Exception {
        Map<String, Object> single = writeOffRequest(receipt, "satu opsi");
        single.put("options", List.of(((List<?>) single.get("options")).get(0)));
        assertBadRequest(single, "JOURNAL_OPTIONS memerlukan minimal 2 opsi; satu usulan menggunakan PROPOSAL_REVIEW");

        Map<String, Object> unbalanced = writeOffRequest(receipt, "tidak seimbang");
        replaceOption(unbalanced, 1, journalOption("Tagih", "2002-03-31", "Tagih pelanggan",
                List.of(line("1.1.10", "120000", "0"), line("1.1.26", "0", "100000"))));
        assertBadRequest(unbalanced, "Opsi B: Journal entry is unbalanced: total debits=120000, total credits=100000");

        Map<String, Object> header = writeOffRequest(receipt, "akun induk");
        replaceOption(header, 1, journalOption("Induk", "2002-03-31", "Akun induk",
                List.of(line("1.1", "120000", "0"), line("1.1.26", "0", "120000"))));
        assertBadRequest(header, "Opsi B: Line 1: account '1.1' is a header account and cannot be used in journal entries");

        FiscalPeriod closed = asAdmin(() -> {
            FiscalPeriod period = fiscalPeriodService.getOrCreate(2030, 1);
            return fiscalPeriodService.closeMonth(period.getId(), "Tutup untuk uji permintaan keputusan");
        });
        Map<String, Object> closedPeriod = writeOffRequest(receipt, "periode tutup");
        replaceOption(closedPeriod, 0, journalOption("Hapus", "2030-01-15", "Periode tutup",
                List.of(line("5.8.04", "120000", "0"), line("1.1.26", "0", "120000"))));
        assertBadRequest(closedPeriod, "Opsi A: tanggal jurnal 2030-01-15 jatuh di periode Januari 2030 yang berstatus "
                + closed.getStatus().getIndonesianName() + "; jurnal hanya untuk periode terbuka");

        Map<String, Object> future = writeOffRequest(receipt, "masa depan");
        replaceOption(future, 0, journalOption("Hapus", "2031-01-15", "Masa depan",
                List.of(line("5.8.04", "120000", "0"), line("1.1.26", "0", "120000"))));
        assertBadRequest(future, "Opsi A: tanggal jurnal 2031-01-15 di masa depan");

        Map<String, Object> badRecommendation = writeOffRequest(receipt, "rekomendasi");
        badRecommendation.put("recommendation", "C");
        assertBadRequest(badRecommendation, "Rekomendasi C bukan kunci opsi (A, B, ...)");
    }

    private void assertDraft(UUID draftId, UUID requestId, String description) {
        transactionTemplate.executeWithoutResult(status -> {
            Transaction draft = transactionRepository.findById(draftId)
                    .orElseThrow(() -> new IllegalStateException("Draft missing: " + draftId));
            assertThat(draft.getStatus().name()).isEqualTo("DRAFT");
            assertThat(draft.getSourceDocumentType()).isEqualTo("DECISION_REQUEST");
            assertThat(draft.getSourceDocumentId()).isEqualTo(requestId);
            assertThat(draft.getDescription()).isEqualTo(description);
            assertThat(draft.getTransactionDate()).hasToString("2002-03-31");
            List<JournalEntry> entries = new ArrayList<>(draft.getJournalEntries());
            entries.sort(Comparator.comparing(e -> e.getAccount().getAccountCode()));
            assertThat(entries).hasSize(2);
            assertThat(entries.get(0).getAccount().getAccountCode()).isEqualTo("1.1.26");
            assertThat(entries.get(0).getCreditAmount()).isEqualByComparingTo("120000");
            assertThat(entries.get(1).getAccount().getAccountCode()).isEqualTo("5.8.04");
            assertThat(entries.get(1).getDebitAmount()).isEqualByComparingTo("120000");
        });
    }

    private void fillOption(int index, String label, String debitCode, String creditCode, String debit, String credit) {
        page.locator("#option-label-" + index).fill(label);
        page.locator("#option-date-" + index).fill("2002-05-31");
        page.locator("#option-journal-description-" + index).fill(label);
        page.locator("#option-" + index + "-account-0").selectOption(accountId(debitCode).toString());
        page.locator("#option-" + index + "-debit-0").fill(debit);
        page.locator("#option-" + index + "-account-1").selectOption(accountId(creditCode).toString());
        page.locator("#option-" + index + "-credit-1").fill(credit);
    }

    // ==================== Request bodies ====================

    private Map<String, Object> writeOffRequest(UUID receipt, String description) {
        Map<String, Object> request = base("JOURNAL_OPTIONS", "TRANSACTION", receipt, null, "CONSULTANT");
        request.put("recommendation", "A");
        request.put("recommendationNote", "Pembayar orang pribadi tidak memotong PPh 23");
        request.put("contextLinks", List.of(Map.of("label", "Pemeriksaan pajak Maret", "url", "/reports/tax-check?period=2002-03")));
        request.put("options", new ArrayList<>(List.of(
                journalOption("Hapus ke beban tidak dapat dikurangkan", "2002-03-31", description,
                        List.of(line("5.8.04", "120000", "0"), line("1.1.26", "0", "120000"))),
                journalOption("Tagih ke pelanggan", "2002-03-31", "Tagih kekurangan ke pelanggan",
                        List.of(line("1.1.10", "120000", "0"), line("1.1.26", "0", "120000"))))));
        return request;
    }

    private static Map<String, Object> base(String type, String subjectType, UUID subjectId, String subjectRef,
                                            String visibility) {
        Map<String, Object> request = new HashMap<>();
        request.put("type", type);
        request.put("subjectType", subjectType);
        request.put("subjectId", subjectId == null ? null : subjectId.toString());
        request.put("subjectRef", subjectRef);
        request.put("visibility", visibility);
        request.put("title", "Permintaan " + type + " " + shortId());
        request.put("context", "Konteks uji " + type);
        return request;
    }

    @SuppressWarnings("unchecked")
    private static void replaceOption(Map<String, Object> request, int index, Map<String, Object> option) {
        ((List<Object>) request.get("options")).set(index, option);
    }

    private Map<String, Object> journalOption(String label, String date, String description,
                                              List<Map<String, Object>> lines) {
        Map<String, Object> journal = new LinkedHashMap<>();
        journal.put("transactionDate", date);
        journal.put("description", description);
        journal.put("lines", lines);
        Map<String, Object> option = new LinkedHashMap<>();
        option.put("label", label);
        option.put("journal", journal);
        return option;
    }

    private static Map<String, Object> valueOption(String label, String value) {
        return Map.of("label", label, "value", value);
    }

    private static Map<String, Object> dataOption(String label, Map<String, Object> data) {
        return Map.of("label", label, "data", data);
    }

    private Map<String, Object> line(String code, String debit, String credit) {
        return Map.of("accountId", accountId(code).toString(), "debit", new BigDecimal(debit), "credit", new BigDecimal(credit));
    }

    // ==================== Helpers ====================

    private void assertBadRequest(Map<String, Object> request, String message) throws Exception {
        APIResponse response = post("/api/decisions", request);
        assertThat(response.status()).as(response.text()).isEqualTo(400);
        assertThat(read(response).get("message").asText()).isEqualTo(message);
    }

    private UUID journal(String date, String description, Map<String, String> debits, Map<String, String> credits)
            throws Exception {
        UUID id = draftJournal(date, description, debits, credits);
        APIResponse posted = post("/api/transactions/" + id + "/post", Map.of());
        assertThat(posted.status()).as(posted.text()).isEqualTo(200);
        return id;
    }

    private UUID draftJournal(String date, String description, Map<String, String> debits, Map<String, String> credits)
            throws Exception {
        List<Map<String, Object>> lines = new ArrayList<>();
        debits.forEach((code, amount) -> lines.add(line(code, amount, "0")));
        credits.forEach((code, amount) -> lines.add(line(code, "0", amount)));
        Map<String, Object> request = new HashMap<>();
        request.put("transactionDate", date);
        request.put("description", description);
        request.put("lines", lines);
        APIResponse created = post("/api/transactions/journal-entry", request);
        assertThat(created.status()).as(created.text()).isEqualTo(201);
        return UUID.fromString(read(created).get("transactionId").asText());
    }

    private static List<String> eventTypes(JsonNode decision) {
        List<String> types = new ArrayList<>();
        decision.get("events").forEach(e -> types.add(e.get("type").asText()));
        return types;
    }

    private static <T> T asAdmin(java.util.function.Supplier<T> action) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("admin", null, Collections.emptyList()));
        try {
            return action.get();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private void loginAs(User user) {
        page.context().clearCookies();
        login(user.getUsername(), PASSWORD);
    }

    private User createUser(Role role) {
        String id = shortId();
        User user = new User();
        user.setUsername("dec-" + role.name().toLowerCase() + "-" + id);
        user.setPassword(passwordEncoder.encode(PASSWORD));
        user.setFullName("Pengguna " + id);
        user.setEmail("dec-" + id + "@example.com");
        user.setActive(true);
        user.addRole(role, "system");
        return userRepository.save(user);
    }

    private UUID accountId(String code) {
        return accountRepository.findByAccountCode(code)
                .orElseThrow(() -> new IllegalStateException("Seeded account missing: " + code)).getId();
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

    private APIResponse put(String path, Object body) {
        return api.put(path, bearer().setHeader("Content-Type", "application/json").setData(body));
    }

    private JsonNode read(APIResponse response) throws Exception {
        return objectMapper.readTree(response.text());
    }
}
