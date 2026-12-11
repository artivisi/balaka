package com.artivisi.accountingfinance.functional;

import com.artivisi.accountingfinance.entity.ChartOfAccount;
import com.artivisi.accountingfinance.entity.User;
import com.artivisi.accountingfinance.enums.SelfTestRole;
import com.artivisi.accountingfinance.functional.service.ServiceTestDataInitializer;
import com.artivisi.accountingfinance.repository.TransactionRepository;
import com.artivisi.accountingfinance.repository.ChartOfAccountRepository;
import com.artivisi.accountingfinance.repository.UserRepository;
import com.artivisi.accountingfinance.service.ChartOfAccountService;
import com.artivisi.accountingfinance.service.DeviceAuthService;
import com.artivisi.accountingfinance.ui.PlaywrightTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.playwright.APIRequest;
import com.microsoft.playwright.APIRequestContext;
import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.Locator;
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
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Monthly tax check (#67). Years 2019 (API) and 2010 (web) belong to this class: past (the journal-entry API rejects future dates), at most 2100 (tax_filings), and on the functional DB only (2010 and 2019 are integration-DB years of EvidenceServiceTest and CloseCheckServiceTest).
 */
@DisplayName("Monthly tax check")
@Import(ServiceTestDataInitializer.class)
class TaxFilingCheckTest extends PlaywrightTestBase {

    private static final SecureRandom RANDOM = new SecureRandom();

    @Autowired private TransactionRepository transactionRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private DeviceAuthService deviceAuthService;
    @Autowired private ChartOfAccountRepository accountRepository;
    @Autowired private ChartOfAccountService accountService;
    @Autowired private JdbcTemplate jdbcTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private APIRequestContext api;
    private String token;

    @BeforeEach
    void setUpApi() {
        api = playwright.request().newContext(new APIRequest.NewContextOptions().setBaseURL(baseUrl())
                .setExtraHTTPHeaders(Map.of("X-Forwarded-For",
                        "10.67." + RANDOM.nextInt(256) + "." + RANDOM.nextInt(256))));
        User admin = userRepository.findByUsername("admin")
                .orElseThrow(() -> new IllegalStateException("Seeded user missing: admin"));
        token = deviceAuthService.createServiceToken(admin, "tax-check-" + shortId(), "tax-check-test",
                "transactions:post,tax-filings:read,tax-filings:write,close-checks:read", 60).getTokenHash();
    }

    @AfterEach
    void tearDownApi() {
        api.dispose();
    }

    @Test
    @DisplayName("Reported lines, Coretax imports and every line status for one masa")
    void apiFlow() throws Exception {
        marchFilings();
        marchFakturImports();
        marchReimportAndLedger();
        marchBupotAndExplanation();
        UUID sale = aprilFp03();
        aprilBupot(sale);
        aprilRent();
        aprilRentReclass();
        juneBupotIssuedInJuly();
    }

    private void marchFilings() throws Exception {
        jdbcTemplate.update("UPDATE chart_of_accounts SET self_test_role = NULL WHERE self_test_role = 'PREPAID_PPH25'");

        JsonNode empty = check("2019-03");
        assertThat(status(empty, "PPN_DPP")).isEqualTo("NOT_FILED");
        assertThat(status(empty, "PPN_FP03")).isEqualTo("NOT_IMPORTED");
        assertThat(status(empty, "PPH23_CREDIT")).isEqualTo("NOT_IMPORTED");
        assertThat(status(empty, "PPH25")).isEqualTo("NOT_CONFIGURED");
        assertThat(line(empty, "PPH25").get("basis").asText()).contains("Uang muka PPh 25");
        assertThat(empty.get("openCount").asLong()).isEqualTo(6);

        String prepaid = prepaidPph25Account();

        // Ledger of the masa: revenue 10.000.000 with PPN 1.100.000, PPN masukan 220.000, PPh 23 credit 200.000,
        // PPh 25 installment 500.000.
        journal("2019-03-10", "Jasa konsultasi Maret", Map.of("1.1.10", "11100000"), Map.of("4.1.02", "10000000", "2.1.03", "1100000"));
        journal("2019-03-12", "Pembelian dengan PPN", Map.of("1.1.25", "220000"), Map.of("2.1.01", "220000"));
        journal("2019-03-20", "Pelunasan dipotong PPh 23", Map.of("1.1.26", "200000"), Map.of("1.1.10", "200000"));
        journal("2019-03-15", "Angsuran PPh 25 Maret", Map.of(prepaid, "500000"), Map.of("1.1.02", "500000"));

        // Reported lines: unknown key refused, known keys stored and returned
        Map<String, Object> badLines = filing("PPN", "2019-03");
        badLines.put("reportedLines", Map.of("dppFp99", 1));
        APIResponse bad = post("/api/tax-filings", badLines);
        assertThat(bad.status()).as(bad.text()).isEqualTo(400);
        assertThat(read(bad).get("message").asText()).contains("dppFp99").contains("dppFp01");

        Map<String, Object> ppn = filing("PPN", "2019-03");
        ppn.put("kurangBayar", 880000);
        ppn.put("reportedLines", Map.of("dppFp01", 10000000, "ppnKeluaran", 1100000, "ppnMasukanDikreditkan", 220000));
        APIResponse ppnCreated = post("/api/tax-filings", ppn);
        assertThat(ppnCreated.status()).as(ppnCreated.text()).isEqualTo(201);
        JsonNode lines = read(ppnCreated).get("filing").get("reportedLines");
        assertThat(lines.get("dppFp01").decimalValue()).isEqualByComparingTo("10000000");
        assertThat(lines.size()).isEqualTo(3);

        Map<String, Object> pph25 = filing("PPH25", "2019-03");
        pph25.put("reportedLines", Map.of("angsuran", 500000));
        APIResponse pph25Created = post("/api/tax-filings", pph25);
        assertThat(pph25Created.status()).as(pph25Created.text()).isEqualTo(201);
    }

    private void marchFakturImports() throws Exception {
        // Faktur keluaran with an FP-03 that Balaka does not know
        Map<String, Object> fp01 = fp01();
        Map<String, Object> fp03 = faktur("030.000-09.00000002", "2019-03-25", "03", 2000000, 220000);
        fp03.put("referensi", "INV-LUAR-01");
        APIResponse firstImport = put("/api/tax-reference/faktur-keluaran?period=2019-03", reference(List.of(fp01, fp03)));
        assertThat(firstImport.status()).as(firstImport.text()).isEqualTo(200);
        assertThat(read(firstImport).get("rowCount").asInt()).isEqualTo(2);
        assertThat(read(firstImport).get("replacedRowCount").asInt()).isZero();

        APIResponse outside = put("/api/tax-reference/faktur-keluaran?period=2019-03",
                reference(List.of(faktur("010.000-09.00000009", "2019-04-01", "01", 1, 0))));
        assertThat(outside.status()).as(outside.text()).isEqualTo(400);
        assertThat(read(outside).get("message").asText()).contains("di luar masa 2019-03");
        APIResponse unknownType = put("/api/tax-reference/faktur-lain?period=2019-03", reference(List.of()));
        assertThat(unknownType.status()).as(unknownType.text()).isEqualTo(400);

        JsonNode withFp03 = check("2019-03");
        JsonNode dpp = line(withFp03, "PPN_DPP");
        assertThat(dpp.get("status").asText()).isEqualTo("DIFFERENCE");
        assertThat(dpp.get("bookAmount").decimalValue()).isEqualByComparingTo("10000000");
        assertThat(dpp.get("reportedAmount").decimalValue()).isEqualByComparingTo("10000000");
        assertThat(dpp.get("djpAmount").decimalValue()).isEqualByComparingTo("12000000");
        JsonNode fp03Line = line(withFp03, "PPN_FP03");
        assertThat(fp03Line.get("status").asText()).isEqualTo("DIFFERENCE");
        assertThat(fp03Line.get("items")).hasSize(1);
        assertThat(fp03Line.get("items").get(0).get("note").asText()).contains("INV-LUAR-01");
        assertThat(fp03Line.get("items").get(0).get("djpAmount").decimalValue()).isEqualByComparingTo("2000000");

        // The raw object is stored as sent
        JsonNode stored = read(get("/api/tax-reference/faktur-keluaran?period=2019-03"));
        assertThat(stored.get("rows").get(0).get("raw").get("Kolom Lain").asText()).isEqualTo("apa adanya");
        assertThat(stored.get("rows").get(0).get("data").has("raw")).isFalse();
    }

    private void marchReimportAndLedger() throws Exception {
        // Re-import without the FP-03 replaces the masa; sent with the export file
        byte[] file = "NomorFaktur;DPP\n010.000-09.00000001;10000000\n".getBytes(StandardCharsets.UTF_8);
        byte[] data = objectMapper.writeValueAsBytes(reference(List.of(fp01())));
        APIResponse reimport = api.put("/api/tax-reference/faktur-keluaran?period=2019-03", bearer().setMultipart(FormData.create()
                .set("data", new FilePayload("data.json", "application/json", data))
                .set("file", new FilePayload("faktur-keluaran.csv", "text/csv", file))));
        assertThat(reimport.status()).as(reimport.text()).isEqualTo(200);
        JsonNode reimported = read(reimport);
        assertThat(reimported.get("rowCount").asInt()).isEqualTo(1);
        assertThat(reimported.get("replacedRowCount").asInt()).isEqualTo(2);
        assertThat(reimported.get("fileSha256").asText())
                .isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file)));
        assertThat(reimported.get("documentId").isNull()).isFalse();

        JsonNode afterReimport = check("2019-03");
        assertThat(status(afterReimport, "PPN_DPP")).isEqualTo("MATCHED");
        assertThat(status(afterReimport, "PPN_FP03")).isEqualTo("MATCHED");
        // The taxpayer ledger of the next month is not imported yet
        assertThat(status(afterReimport, "PPN_PAYABLE")).isEqualTo("NOT_IMPORTED");
        assertThat(line(afterReimport, "PPN_PAYABLE").get("bookAmount").decimalValue()).isEqualByComparingTo("880000");
        assertThat(status(afterReimport, "PPH25")).isEqualTo("NOT_IMPORTED");
        assertThat(line(afterReimport, "PPH25").get("bookAmount").decimalValue()).isEqualByComparingTo("500000");

        // Taxpayer ledger of April carries the March return and payments
        List<Map<String, Object>> ledger = List.of(
                ledgerRow("2019-04-20", "TaxReturn", -880000, "411211", "100"),
                ledgerRow("2019-04-10", "Payment", 880000, "411211", "100"),
                ledgerRow("2019-04-12", "Payment", 400000, "411126", "100"));
        APIResponse ledgerImport = put("/api/tax-reference/buku-besar?period=2019-04", reference(ledger));
        assertThat(ledgerImport.status()).as(ledgerImport.text()).isEqualTo(200);

        JsonNode withLedger = check("2019-03");
        JsonNode payable = line(withLedger, "PPN_PAYABLE");
        assertThat(payable.get("status").asText()).isEqualTo("MATCHED");
        assertThat(payable.get("djpAmount").decimalValue()).isEqualByComparingTo("880000");
        JsonNode installment = line(withLedger, "PPH25");
        assertThat(installment.get("status").asText()).isEqualTo("DIFFERENCE");
        assertThat(installment.get("djpAmount").decimalValue()).isEqualByComparingTo("400000");
        assertThat(installment.get("reportedAmount").decimalValue()).isEqualByComparingTo("500000");
    }

    private void marchBupotAndExplanation() throws Exception {
        // Bupot received without a matching invoice
        Map<String, Object> bupot = new LinkedHashMap<>();
        bupot.put("nomorBupot", "BP23-2019-0001");
        bupot.put("tanggalBupot", "2019-03-20");
        bupot.put("npwpPemotong", "0123456789012345");
        bupot.put("jenisPajak", "PPh 23");
        bupot.put("dpp", 10000000);
        bupot.put("pph", 200000);
        bupot.put("status", "NORMAL");
        bupot.put("referensiNomor", "INV-TIDAK-ADA");
        APIResponse bupotImport = put("/api/tax-reference/bupot-diterima?period=2019-03", reference(List.of(bupot)));
        assertThat(bupotImport.status()).as(bupotImport.text()).isEqualTo(200);
        JsonNode withBupot = check("2019-03");
        JsonNode credit = line(withBupot, "PPH23_CREDIT");
        assertThat(credit.get("status").asText()).isEqualTo("DIFFERENCE");
        assertThat(credit.get("bookAmount").decimalValue()).isEqualByComparingTo("200000");
        assertThat(credit.get("djpAmount").decimalValue()).isEqualByComparingTo("200000");
        assertThat(credit.get("items").get(0).get("note").asText())
                .isEqualTo("Tidak ada invoice atau transaksi pendapatan dengan NPWP 0123456789012345 dan nilai 10000000; "
                        + "Masa dari tanggalBupot 2019-03-20 (masaPajak kosong)");

        // An explanation closes the line without changing its status
        long openBefore = withBupot.get("openCount").asLong();
        APIResponse explained = put("/api/close-checks/tax-filings/PPH23_CREDIT/explanation?period=2019-03",
                Map.of("explanation", "Pelunasan tanpa invoice di Balaka, kontrak lama"));
        assertThat(explained.status()).as(explained.text()).isEqualTo(200);
        JsonNode afterExplain = check("2019-03");
        assertThat(status(afterExplain, "PPH23_CREDIT")).isEqualTo("DIFFERENCE");
        assertThat(line(afterExplain, "PPH23_CREDIT").get("explanation").asText()).contains("kontrak lama");
        assertThat(afterExplain.get("openCount").asLong()).isEqualTo(openBefore - 1);

        APIResponse both = get("/api/close-checks/tax-filings?period=2019-03&year=2019");
        assertThat(both.status()).as(both.text()).isEqualTo(400);
        JsonNode year = read(get("/api/close-checks/tax-filings?year=2019"));
        assertThat(year.get("periods")).hasSize(12);
        assertThat(year.get("tolerance").decimalValue()).isEqualByComparingTo("0");
    }

    private UUID aprilFp03() throws Exception {
        // April: FP-03 faktur booked with DPP nilai lain 11/12; SPT and Coretax carry harga jual
        UUID sale = journal("2019-04-05", "Jasa ke pemungut April", Map.of("1.1.10", "13320000"),
                Map.of("4.1.02", "12000000", "2.1.03", "1320000"));
        Map<String, Object> detail = new HashMap<>();
        detail.put("taxType", "PPN_KELUARAN");
        detail.put("counterpartyName", "Pemungut Contoh");
        detail.put("counterpartyIdType", "TIN");
        detail.put("counterpartyNpwp", "01.234.567.8-901.234");
        detail.put("fakturNumber", "030.000-19.00000031");
        detail.put("fakturDate", "2019-04-05");
        detail.put("transactionCode", "03");
        detail.put("dpp", 11000000);
        detail.put("ppn", 1320000);
        APIResponse detailCreated = post("/api/transactions/" + sale + "/tax-details", detail);
        assertThat(detailCreated.status()).as(detailCreated.text()).isEqualTo(201);
        journal("2019-04-20", "Pelunasan pemungut dipotong PPh 23", Map.of("1.1.26", "240000"), Map.of("1.1.10", "240000"));

        Map<String, Object> ppnApril = filing("PPN", "2019-04");
        ppnApril.put("reportedLines", Map.of("dppFp03", 12000000));
        APIResponse ppnAprilCreated = post("/api/tax-filings", ppnApril);
        assertThat(ppnAprilCreated.status()).as(ppnAprilCreated.text()).isEqualTo(201);
        APIResponse aprilFakturs = put("/api/tax-reference/faktur-keluaran?period=2019-04",
                reference(List.of(faktur("030.000-19.00000031", "2019-04-05", "03", 12000000, 1320000))));
        assertThat(aprilFakturs.status()).as(aprilFakturs.text()).isEqualTo(200);
        return sale;
    }

    private void aprilBupot(UUID sale) throws Exception {
        // Bupot without dokumen dasar, NPWP in 16 digits against the 15-digit NPWP on the faktur detail; the
        // AMENDMENT replaces the NORMAL bupot of the same number.
        Map<String, Object> original = bupot("BP23-2019-0004", "2019-04-20", "0012345678901234", 12000000, 999);
        Map<String, Object> amendment = bupot("BP23-2019-0004", "2019-04-20", "0012345678901234", 12000000, 240000);
        amendment.put("status", "AMENDMENT");
        APIResponse aprilBupots = put("/api/tax-reference/bupot-diterima?period=2019-04",
                reference(List.of(original, amendment)));
        assertThat(aprilBupots.status()).as(aprilBupots.text()).isEqualTo(200);

        JsonNode april = check("2019-04");
        JsonNode aprilFp03 = line(april, "PPN_FP03");
        assertThat(aprilFp03.get("status").asText()).as(aprilFp03.toString()).isEqualTo("MATCHED");
        assertThat(aprilFp03.get("bookAmount").decimalValue()).isEqualByComparingTo("12000000");
        assertThat(aprilFp03.get("reportedAmount").decimalValue()).isEqualByComparingTo("12000000");
        assertThat(aprilFp03.get("djpAmount").decimalValue()).isEqualByComparingTo("12000000");
        assertThat(aprilFp03.get("items").get(0).get("bookAmount").decimalValue()).isEqualByComparingTo("12000000");
        JsonNode aprilCredit = line(april, "PPH23_CREDIT");
        assertThat(aprilCredit.get("status").asText()).as(aprilCredit.toString()).isEqualTo("MATCHED");
        assertThat(aprilCredit.get("djpAmount").decimalValue()).isEqualByComparingTo("240000");
        assertThat(aprilCredit.get("items")).hasSize(1);
        JsonNode aprilItem = aprilCredit.get("items").get(0);
        assertThat(aprilItem.get("note").asText()).isEqualTo("Dicocokkan dari NPWP lawan transaksi dan pendapatan = DPP; "
                + "Masa dari tanggalBupot 2019-04-20 (masaPajak kosong)");
        assertThat(aprilItem.get("bookAmount").decimalValue()).isEqualByComparingTo("240000");
        assertThat(aprilItem.get("difference").decimalValue()).isEqualByComparingTo("0");
        assertThat(aprilItem.get("invoiceNumber").asText()).isEqualTo(transactionNumber(sale));

        // A second bupot of the same value: the one transaction backs only the first bupot
        Map<String, Object> second = bupot("BP23-2019-0005", "2019-04-25", "0012345678901234", 12000000, 240000);
        // Legacy duplicates: the same bupot listed twice counts once
        APIResponse twoBupots = put("/api/tax-reference/bupot-diterima?period=2019-04",
                reference(List.of(original, amendment, second, new LinkedHashMap<>(second))));
        assertThat(twoBupots.status()).as(twoBupots.text()).isEqualTo(200);
        JsonNode twoLine = line(check("2019-04"), "PPH23_CREDIT");
        assertThat(twoLine.get("djpAmount").decimalValue()).isEqualByComparingTo("480000");
        JsonNode twoItems = twoLine.get("items");
        assertThat(twoItems).hasSize(2);
        assertThat(twoItems.get(0).get("documentNumber").asText()).isEqualTo("BP23-2019-0004");
        assertThat(twoItems.get(0).get("invoiceNumber").asText()).isEqualTo(transactionNumber(sale));
        assertThat(twoItems.get(1).get("documentNumber").asText()).isEqualTo("BP23-2019-0005");
        assertThat(twoItems.get(1).get("bookAmount").isNull()).isTrue();
        assertThat(twoItems.get(1).get("note").asText()).startsWith("Tidak ada invoice atau transaksi pendapatan");
    }

    private void aprilRent() throws Exception {
        // PPh Final 4(2) on rent, April: yearly rent paid in advance with 10% withheld, its monthly amortisation (not a
        // rent journal), and a rent paid without withholding.
        String prepaidRent = prepaidRentAccount();
        UUID yearly = journal("2019-04-02", "Sewa kantor setahun dibayar di muka", Map.of(prepaidRent, "24000000"),
                Map.of("1.1.02", "21600000", "2.1.22", "2400000"));
        journal("2019-04-30", "Amortisasi sewa April", Map.of("5.1.05", "2000000"), Map.of(prepaidRent, "2000000"));
        UUID gudang = journal("2019-04-15", "Sewa gudang April", Map.of("5.1.05", "1000000"), Map.of("1.1.02", "1000000"));
        JsonNode beforeFiling = check("2019-04");
        assertThat(status(beforeFiling, "PPH4A2_SEWA")).isEqualTo("NOT_IMPORTED");

        Map<String, Object> unifikasi = filing("PPH23_UNIFIKASI", "2019-04");
        unifikasi.put("reportedLines", Map.of("dppPph4a2", 24000000, "pph4a2", 2400000));
        APIResponse unifikasiCreated = post("/api/tax-filings", unifikasi);
        assertThat(unifikasiCreated.status()).as(unifikasiCreated.text()).isEqualTo(201);
        Map<String, Object> setoran = ledgerRow("2019-05-10", "Payment", 2400000, "411128", "403");
        setoran.put("periodCode", "04042019");
        APIResponse mayLedger = put("/api/tax-reference/buku-besar?period=2019-05", reference(List.of(setoran)));
        assertThat(mayLedger.status()).as(mayLedger.text()).isEqualTo(200);

        JsonNode rent = line(check("2019-04"), "PPH4A2_SEWA");
        assertThat(rent.get("status").asText()).as(rent.toString()).isEqualTo("DIFFERENCE");
        assertThat(rent.get("bookAmount").decimalValue()).isEqualByComparingTo("2500000");
        assertThat(rent.get("reportedAmount").decimalValue()).isEqualByComparingTo("2400000");
        assertThat(rent.get("djpAmount").decimalValue()).isEqualByComparingTo("2400000");
        assertThat(rent.get("items")).hasSize(2);
        Map<String, JsonNode> rentItems = new HashMap<>();
        rent.get("items").forEach(i -> rentItems.put(i.get("invoiceNumber").asText(), i));
        assertThat(rentItems).containsOnlyKeys(transactionNumber(yearly), transactionNumber(gudang));
        JsonNode yearlyItem = rentItems.get(transactionNumber(yearly));
        assertThat(yearlyItem.get("bookAmount").decimalValue()).isEqualByComparingTo("2400000");
        assertThat(yearlyItem.get("djpAmount").decimalValue()).isEqualByComparingTo("2400000");
        assertThat(yearlyItem.get("difference").decimalValue()).isEqualByComparingTo("0");
        JsonNode gudangItem = rentItems.get(transactionNumber(gudang));
        assertThat(gudangItem.get("bookAmount").decimalValue()).isEqualByComparingTo("100000");
        assertThat(gudangItem.get("djpAmount").decimalValue()).isEqualByComparingTo("0");
        assertThat(gudangItem.get("note").asText()).contains("Sewa bruto 1000000");
    }

    private void aprilRentReclass() throws Exception {
        // The warehouse cost turns out not to be rent: a reclass out of the rent account in the same masa removes it
        // from the base. The original journal stays (bank-reconciled).
        UUID reclass = journal("2019-04-15", "Reklas sewa gudang ke beban telekomunikasi", Map.of("5.1.06", "1000000"),
                Map.of("5.1.05", "1000000"));
        JsonNode afterReclass = line(check("2019-04"), "PPH4A2_SEWA");
        assertThat(afterReclass.get("status").asText()).as(afterReclass.toString()).isEqualTo("MATCHED");
        assertThat(afterReclass.get("bookAmount").decimalValue()).isEqualByComparingTo("2400000");
        assertThat(afterReclass.get("items")).hasSize(3);
        Map<String, JsonNode> reclassItems = new HashMap<>();
        afterReclass.get("items").forEach(i -> reclassItems.put(i.get("invoiceNumber").asText(), i));
        JsonNode reclassItem = reclassItems.get(transactionNumber(reclass));
        assertThat(reclassItem.get("bookAmount").decimalValue()).isEqualByComparingTo("-100000");
        assertThat(reclassItem.get("djpAmount").decimalValue()).isEqualByComparingTo("0");
        assertThat(reclassItem.get("difference").decimalValue()).isEqualByComparingTo("100000");
        assertThat(reclassItem.get("note").asText()).startsWith("Reklasifikasi keluar dari akun sewa 1000000");
    }

    private void juneBupotIssuedInJuly() throws Exception {
        // Bupot for masa June issued on 8 July (#68): masaPajak, not tanggalBupot, places it in June
        journal("2019-06-20", "Pelunasan Juni dipotong PPh 23", Map.of("1.1.26", "100000"), Map.of("1.1.10", "100000"));
        Map<String, Object> late = bupot("BP23-2019-0006", "2019-07-08", "0098765432109876", 5000000, 100000);
        late.put("masaPajak", "2019-06");

        APIResponse intoJuly = put("/api/tax-reference/bupot-diterima?period=2019-07", reference(List.of(late)));
        assertThat(intoJuly.status()).as(intoJuly.text()).isEqualTo(400);
        assertThat(read(intoJuly).get("message").asText()).isEqualTo("Baris 1: masaPajak 2019-06 di luar masa 2019-07");
        Map<String, Object> badMasa = new LinkedHashMap<>(late);
        badMasa.put("masaPajak", "2019-6");
        APIResponse badFormat = put("/api/tax-reference/bupot-diterima?period=2019-06", reference(List.of(badMasa)));
        assertThat(badFormat.status()).as(badFormat.text()).isEqualTo(400);
        assertThat(read(badFormat).get("message").asText()).isEqualTo("Baris 1: masaPajak bukan YYYY-MM: 2019-6");

        APIResponse intoJune = put("/api/tax-reference/bupot-diterima?period=2019-06", reference(List.of(late)));
        assertThat(intoJune.status()).as(intoJune.text()).isEqualTo(200);
        JsonNode june = line(check("2019-06"), "PPH23_CREDIT");
        assertThat(june.get("bookAmount").decimalValue()).isEqualByComparingTo("100000");
        assertThat(june.get("djpAmount").decimalValue()).isEqualByComparingTo("100000");
        assertThat(june.get("items")).hasSize(1);
        assertThat(june.get("items").get(0).get("documentNumber").asText()).isEqualTo("BP23-2019-0006");
        assertThat(june.get("items").get(0).get("note").asText()).endsWith("; Masa dari masaPajak 2019-06");
        assertThat(status(check("2019-07"), "PPH23_CREDIT")).isEqualTo("NOT_IMPORTED");
    }

    private static Map<String, Object> fp01() {
        Map<String, Object> fp01 = faktur("010.000-09.00000001", "2019-03-10", "01", 10000000, 1100000);
        fp01.put("raw", Map.of("NomorFaktur", "010.000-09.00000001", "Kolom Lain", "apa adanya"));
        return fp01;
    }

    private String prepaidRentAccount() {
        ChartOfAccount parent = accountRepository.findByAccountCode("1.1")
                .orElseThrow(() -> new IllegalStateException("Seeded account 1.1 missing"));
        ChartOfAccount account = new ChartOfAccount();
        String suffix = shortId();
        account.setAccountCode("1.1.S" + suffix);
        account.setAccountName("Sewa Dibayar di Muka " + suffix);
        account.setParent(parent);
        account.setSelfTestRole(SelfTestRole.PREPAID_RENT_PPH42);
        return accountService.create(account).getAccountCode();
    }

    private String transactionNumber(UUID transactionId) {
        return transactionRepository.findById(transactionId)
                .orElseThrow(() -> new IllegalStateException("Transaction missing: " + transactionId)).getTransactionNumber();
    }

    private static Map<String, Object> bupot(String number, String date, String npwp, long dpp, long pph) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("nomorBupot", number);
        row.put("tanggalBupot", date);
        row.put("npwpPemotong", npwp);
        row.put("jenisPajak", "PPh 23");
        row.put("dpp", dpp);
        row.put("pph", pph);
        row.put("status", "NORMAL");
        return row;
    }

    @Test
    @DisplayName("Web page shows the lines, saves an explanation; SPT checklist links the open masa")
    void webFlow() throws Exception {
        journal("2010-05-10", "Jasa training Mei", Map.of("1.1.10", "5000000"), Map.of("4.1.01", "5000000"));
        Map<String, Object> ppn = filing("PPN", "2010-05");
        ppn.put("nihil", true);
        ppn.put("reportedLines", Map.of("dppFp01", 4000000));
        APIResponse created = post("/api/tax-filings", ppn);
        assertThat(created.status()).as(created.text()).isEqualTo(201);
        APIResponse imported = put("/api/tax-reference/faktur-keluaran?period=2010-05",
                reference(List.of(faktur("010.000-10.00000001", "2010-05-10", "01", 4000000, 440000))));
        assertThat(imported.status()).as(imported.text()).isEqualTo(200);

        loginAsAdmin();
        navigateTo("/reports/spt-checklist?year=2010");
        Locator open = page.locator("[data-testid='tax-check-open-2010-05']");
        assertThat(open).containsText("baris terbuka");
        open.click();
        page.waitForURL(java.util.regex.Pattern.compile(".*/reports/tax-check\\?period=2010-05$"));

        Locator dpp = page.locator("[data-testid='tax-check-row-PPN_DPP']");
        assertThat(dpp.locator("[data-testid='row-status']")).hasAttribute("data-status", "DIFFERENCE");
        assertThat(dpp.locator("[data-testid='row-book']")).hasText("5.000.000");
        assertThat(dpp.locator("[data-testid='row-reported']")).hasText("4.000.000");
        assertThat(dpp.locator("[data-testid='row-djp']")).hasText("4.000.000");
        assertThat(dpp.locator("[data-testid='row-difference']")).hasText("-1.000.000");
        assertThat(page.locator("[data-testid='import-faktur-keluaran']")).containsText("1 baris");
        assertThat(page.locator("[data-testid='import-buku-besar']")).containsText("belum diimpor");

        dpp.locator("[data-testid='row-explanation-input']").fill("Faktur 1.000.000 terbit April");
        dpp.locator("[data-testid='btn-save-explanation']").click();
        assertThat(page.locator("[data-testid='flash-success']")).containsText("Penjelasan disimpan");
        assertThat(page.locator("[data-testid='tax-check-row-PPN_DPP'] [data-testid='row-explanation-input']"))
                .hasValue("Faktur 1.000.000 terbit April");

        JsonNode check = check("2010-05");
        assertThat(line(check, "PPN_DPP").get("open").asBoolean()).isFalse();
        assertThat(line(check, "PPN_DPP").get("explanation").asText()).isEqualTo("Faktur 1.000.000 terbit April");
    }

    // ==================== Helpers ====================

    private String prepaidPph25Account() {
        ChartOfAccount parent = accountRepository.findByAccountCode("1.1")
                .orElseThrow(() -> new IllegalStateException("Seeded account 1.1 missing"));
        ChartOfAccount account = new ChartOfAccount();
        String suffix = shortId();
        account.setAccountCode("1.1.U" + suffix);
        account.setAccountName("Uang Muka PPh 25 " + suffix);
        account.setParent(parent);
        account.setSelfTestRole(SelfTestRole.PREPAID_PPH25);
        return accountService.create(account).getAccountCode();
    }

    private UUID journal(String date, String description, Map<String, String> debits, Map<String, String> credits)
            throws Exception {
        List<Map<String, Object>> lines = new ArrayList<>();
        debits.forEach((code, amount) -> lines.add(Map.of("accountId", accountId(code).toString(),
                "debit", new BigDecimal(amount), "credit", 0)));
        credits.forEach((code, amount) -> lines.add(Map.of("accountId", accountId(code).toString(),
                "debit", 0, "credit", new BigDecimal(amount))));
        Map<String, Object> request = new HashMap<>();
        request.put("transactionDate", date);
        request.put("description", description);
        request.put("lines", lines);
        APIResponse created = post("/api/transactions/journal-entry", request);
        assertThat(created.status()).as(created.text()).isEqualTo(201);
        String transactionId = read(created).get("transactionId").asText();
        APIResponse posted = post("/api/transactions/" + transactionId + "/post", Map.of());
        assertThat(posted.status()).as(posted.text()).isEqualTo(200);
        return UUID.fromString(transactionId);
    }

    private static Map<String, Object> filing(String type, String period) {
        Map<String, Object> request = new HashMap<>();
        request.put("taxType", type);
        request.put("period", period);
        request.put("pembetulanNo", 0);
        request.put("status", "FILED");
        request.put("filedDate", period + "-28");
        return request;
    }

    private static Map<String, Object> faktur(String number, String date, String code, long dpp, long ppn) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("nomorFaktur", number);
        row.put("tanggalFaktur", date);
        row.put("kodeTransaksi", code);
        row.put("dpp", dpp);
        row.put("ppn", ppn);
        row.put("status", "APPROVED");
        return row;
    }

    private static Map<String, Object> ledgerRow(String date, String type, long amount, String kap, String kjs) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("transactionDate", date);
        row.put("accountingTypeCode", type);
        row.put("amount", amount);
        row.put("periodCode", "03032019");
        row.put("revenueCode", kap);
        row.put("paymentCode", kjs);
        return row;
    }

    private static Map<String, Object> reference(List<Map<String, Object>> rows) {
        Map<String, Object> body = new HashMap<>();
        body.put("source", "coretax");
        body.put("exportedAt", "2019-04-25T10:00:00");
        body.put("rows", rows);
        return body;
    }

    private JsonNode check(String period) throws Exception {
        APIResponse response = get("/api/close-checks/tax-filings?period=" + period);
        assertThat(response.status()).as(response.text()).isEqualTo(200);
        JsonNode body = read(response);
        assertThat(body.get("periods")).hasSize(1);
        assertThat(body.get("periods").get(0).get("openCount").asLong()).isEqualTo(body.get("openCount").asLong());
        return body.get("periods").get(0);
    }

    private static JsonNode line(JsonNode period, String code) {
        for (JsonNode line : period.get("lines")) {
            if (code.equals(line.get("code").asText())) {
                return line;
            }
        }
        throw new AssertionError("No line " + code + " in " + period);
    }

    private static String status(JsonNode period, String code) {
        return line(period, code).get("status").asText();
    }

    private UUID accountId(String code) {
        return accountRepository.findByAccountCode(code)
                .orElseThrow(() -> new IllegalStateException("Account missing: " + code)).getId();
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
