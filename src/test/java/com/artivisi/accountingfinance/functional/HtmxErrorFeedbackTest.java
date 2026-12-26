package com.artivisi.accountingfinance.functional;

import com.artivisi.accountingfinance.entity.JournalTemplate;
import com.artivisi.accountingfinance.enums.TransactionStatus;
import com.artivisi.accountingfinance.functional.service.ServiceTestDataInitializer;
import com.artivisi.accountingfinance.repository.ChartOfAccountRepository;
import com.artivisi.accountingfinance.repository.JournalTemplateRepository;
import com.artivisi.accountingfinance.repository.TransactionRepository;
import com.artivisi.accountingfinance.ui.PlaywrightTestBase;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.options.RequestOptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * A refused htmx action tells the operator why. htmx leaves a 4xx response out of the page; the
 * layout's #htmx-error box shows the response's message. Transactions are dated January 2106,
 * which is reserved for this class.
 */
@DisplayName("htmx error feedback")
@Import(ServiceTestDataInitializer.class)
class HtmxErrorFeedbackTest extends PlaywrightTestBase {

    private static final String JANUARY = "/transactions?startDate=2106-01-01&endDate=2106-01-31";

    @Autowired private JournalTemplateRepository templateRepository;
    @Autowired private ChartOfAccountRepository accountRepository;
    @Autowired private TransactionRepository transactionRepository;

    private String csrfHeader;
    private String csrfToken;

    @BeforeEach
    void setupAndLogin() {
        loginAsAdmin();
        csrfHeader = page.locator("meta[name='_csrf_header']").getAttribute("content");
        csrfToken = page.locator("meta[name='_csrf']").getAttribute("content");
        page.onDialog(dialog -> dialog.accept());
    }

    @Test
    @DisplayName("Posting a row that is no longer a draft shows the reason; a later successful action clears it")
    void shouldShowWhyPostingFromTheListWasRefused() {
        UUID stale = createDraft("Baris basi untuk posting");
        UUID fresh = createDraft("Baris draft untuk posting");
        navigateTo(JANUARY);
        waitForPageLoad();
        Locator box = page.locator("#htmx-error");
        assertThat(box).isHidden();

        postOutsideThePage(stale);
        page.locator("#trx-row-" + stale + " button[title='Post']:visible").click();

        assertThat(box).isVisible();
        assertThat(page.locator("#htmx-error-message")).hasText("Only draft transactions can be posted");
        // The refused response is not swapped in: the row still offers the action
        assertThat(page.locator("#trx-row-" + stale + " button[title='Post']:visible")).isVisible();

        page.locator("#trx-row-" + fresh + " button[title='Post']:visible").click();

        assertThat(page.locator("#trx-row-" + fresh + " button[title='Post']")).hasCount(0);
        assertThat(box).isHidden();
        assertThat(transactionRepository.findById(fresh).orElseThrow().getStatus()).isEqualTo(TransactionStatus.POSTED);
    }

    @Test
    @DisplayName("Deleting a row that is no longer a draft shows the reason and keeps the row; the box can be closed")
    void shouldShowWhyDeletingFromTheListWasRefused() {
        UUID stale = createDraft("Baris basi untuk hapus");
        navigateTo(JANUARY);
        waitForPageLoad();

        postOutsideThePage(stale);
        page.locator("#trx-row-" + stale + " button[title='Hapus']:visible").click();

        assertThat(page.locator("#htmx-error")).isVisible();
        assertThat(page.locator("#htmx-error-message")).hasText("Only draft transactions can be deleted");
        assertThat(page.locator("#trx-row-" + stale)).isVisible();
        assertThat(transactionRepository.findById(stale)).isPresent();

        page.locator("#htmx-error-close").click();
        assertThat(page.locator("#htmx-error")).isHidden();
    }

    @Test
    @DisplayName("The refusal reason is returned to htmx page requests only; other callers get the masked message")
    void shouldReturnTheReasonOnlyToHtmxRequests() throws Exception {
        UUID templateId = templateRepository.findByTemplateNameAndIsCurrentVersionTrue("Bayar Beban Listrik")
                .orElseThrow(() -> new IllegalStateException("Seeded template missing: Bayar Beban Listrik")).getId();
        String url = baseUrl() + "/templates/" + templateId + "/tags";

        APIResponse htmx = page.request().post(url, RequestOptions.create()
                .setHeader(csrfHeader, csrfToken).setHeader("HX-Request", "true")
                .setForm(com.microsoft.playwright.options.FormData.create().set("tag", " ")));
        assertThat(htmx.status()).as(htmx.text()).isEqualTo(400);
        assertThat(new ObjectMapper().readTree(htmx.text()).get("message").asText()).isEqualTo("Tag wajib diisi");

        APIResponse plain = page.request().post(url, RequestOptions.create()
                .setHeader(csrfHeader, csrfToken)
                .setForm(com.microsoft.playwright.options.FormData.create().set("tag", " ")));
        assertThat(plain.status()).as(plain.text()).isEqualTo(400);
        assertThat(new ObjectMapper().readTree(plain.text()).get("message").asText()).isEqualTo("The request was invalid.");
    }

    private void postOutsideThePage(UUID id) {
        APIResponse response = page.request().post(baseUrl() + "/transactions/api/" + id + "/post",
                RequestOptions.create().setHeader(csrfHeader, csrfToken));
        assertThat(response.status()).as(response.text()).isEqualTo(200);
    }

    private UUID createDraft(String description) {
        JournalTemplate template = templateRepository.findByTemplateNameAndIsCurrentVersionTrue("Bayar Beban Listrik")
                .orElseThrow(() -> new IllegalStateException("Seeded template missing: Bayar Beban Listrik"));
        String bankLine = templateRepository.findByIdWithLines(template.getId()).orElseThrow().getLines().stream()
                .filter(l -> "BANK".equals(l.getAccountHint()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Template Bayar Beban Listrik has no BANK line"))
                .getId().toString();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("templateId", template.getId().toString());
        body.put("transactionDate", "2106-01-10");
        body.put("amount", 150000);
        body.put("description", description + " " + UUID.randomUUID().toString().substring(0, 8));
        body.put("accountMappings", Map.of(bankLine, accountRepository.findByAccountCode("1.1.02")
                .orElseThrow(() -> new IllegalStateException("Seeded account missing: 1.1.02")).getId().toString()));
        APIResponse response = page.request().post(baseUrl() + "/transactions/api",
                RequestOptions.create().setHeader(csrfHeader, csrfToken).setData(body));
        assertThat(response.status()).as(response.text()).isEqualTo(200);
        try {
            return UUID.fromString(new ObjectMapper().readTree(response.text()).get("id").asText());
        } catch (Exception e) {
            throw new IllegalStateException("Unparseable create response: " + response.text(), e);
        }
    }
}
