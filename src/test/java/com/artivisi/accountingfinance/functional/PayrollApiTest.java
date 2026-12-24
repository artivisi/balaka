package com.artivisi.accountingfinance.functional;

import com.artivisi.accountingfinance.functional.service.ServiceTestDataInitializer;
import com.artivisi.accountingfinance.ui.PlaywrightTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.playwright.APIRequest;
import com.microsoft.playwright.APIRequestContext;
import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.options.RequestOptions;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@Slf4j
@DisplayName("Payroll API - Functional Tests")
@Import(ServiceTestDataInitializer.class)
class PayrollApiTest extends PlaywrightTestBase {

    @org.springframework.beans.factory.annotation.Autowired
    protected com.artivisi.accountingfinance.TestWages testWages;

    private APIRequestContext apiContext;
    private ObjectMapper objectMapper;
    private String accessToken;

    @BeforeEach
    void setUp() throws Exception {
        objectMapper = new ObjectMapper();
        objectMapper.findAndRegisterModules();

        apiContext = playwright.request().newContext(new APIRequest.NewContextOptions()
                .setBaseURL(baseUrl()));

        accessToken = authenticateViaDeviceFlow();
    }

    @AfterEach
    void tearDown() {
        if (apiContext != null) {
            apiContext.dispose();
        }
    }

    // ==================== SALARY COMPONENT TESTS ====================

    @Test
    @DisplayName("Salary component CRUD lifecycle")
    void salaryComponentCrud() throws Exception {
        // CREATE
        Map<String, Object> request = new HashMap<>();
        request.put("code", "API_TEST_COMP");
        request.put("name", "API Test Component");
        request.put("componentType", "EARNING");
        request.put("isPercentage", false);
        request.put("defaultAmount", 5000000);
        request.put("isTaxable", true);

        APIResponse createResponse = post("/api/salary-components", request);
        assertThat(createResponse.status()).isEqualTo(201);

        JsonNode created = parse(createResponse);
        String componentId = created.get("id").asText();
        assertThat(created.get("code").asText()).isEqualTo("API_TEST_COMP");
        assertThat(created.get("componentType").asText()).isEqualTo("EARNING");
        log.info("Created salary component: id={}", componentId);

        // LIST
        APIResponse listResponse = get("/api/salary-components");
        assertThat(listResponse.status()).isEqualTo(200);
        JsonNode list = parse(listResponse);
        assertThat(list.isArray()).isTrue();
        assertThat(list.size()).isGreaterThanOrEqualTo(1);

        // UPDATE
        request.put("name", "API Test Component Updated");
        APIResponse updateResponse = put("/api/salary-components/" + componentId, request);
        assertThat(updateResponse.status()).isEqualTo(200);
        JsonNode updated = parse(updateResponse);
        assertThat(updated.get("name").asText()).isEqualTo("API Test Component Updated");

        // DELETE (soft delete)
        APIResponse deleteResponse = delete("/api/salary-components/" + componentId);
        assertThat(deleteResponse.status()).isEqualTo(204);
    }

    // ==================== EMPLOYEE TESTS ====================

    @Test
    @DisplayName("Employee CRUD and salary assignment")
    void employeeCrudAndSalaryAssignment() throws Exception {
        // First create a salary component
        Map<String, Object> compRequest = new HashMap<>();
        compRequest.put("code", "GAJI_POKOK_TEST");
        compRequest.put("name", "Gaji Pokok Test");
        compRequest.put("componentType", "EARNING");
        compRequest.put("defaultAmount", 5000000);
        compRequest.put("isTaxable", true);

        APIResponse compResponse = post("/api/salary-components", compRequest);
        assertThat(compResponse.status()).isEqualTo(201);
        String salaryComponentId = parse(compResponse).get("id").asText();

        // CREATE EMPLOYEE
        Map<String, Object> empRequest = new HashMap<>();
        empRequest.put("employeeId", "EMP-API-TEST-001");
        empRequest.put("name", "Test Employee API");
        empRequest.put("npwp", "9999888877776666");
        empRequest.put("nikKtp", "9999888877776666");
        empRequest.put("ptkpStatus", "TK_0");
        empRequest.put("hireDate", "2025-01-01");
        empRequest.put("employmentType", "PERMANENT");
        empRequest.put("employmentStatus", "ACTIVE");
        empRequest.put("jobTitle", "Developer");
        empRequest.put("department", "Engineering");

        APIResponse empCreateResponse = post("/api/employees", empRequest);
        assertThat(empCreateResponse.status()).isEqualTo(201);

        JsonNode empCreated = parse(empCreateResponse);
        String employeeId = empCreated.get("id").asText();
        assertThat(empCreated.get("name").asText()).isEqualTo("Test Employee API");
        assertThat(empCreated.get("ptkpStatus").asText()).isEqualTo("TK_0");
        log.info("Created employee: id={}", employeeId);

        // GET EMPLOYEE
        APIResponse getResponse = get("/api/employees/" + employeeId);
        assertThat(getResponse.status()).isEqualTo(200);

        // LIST EMPLOYEES
        APIResponse listResponse = get("/api/employees?active=true");
        assertThat(listResponse.status()).isEqualTo(200);
        JsonNode empList = parse(listResponse);
        assertThat(empList.size()).isGreaterThanOrEqualTo(1);

        // ASSIGN SALARY COMPONENT
        Map<String, Object> assignRequest = new HashMap<>();
        assignRequest.put("salaryComponentId", salaryComponentId);
        assignRequest.put("amount", 5000000);
        assignRequest.put("effectiveDate", "2025-01-01");

        APIResponse assignResponse = post("/api/employees/" + employeeId + "/salary-components", assignRequest);
        assertThat(assignResponse.status()).isEqualTo(201);

        JsonNode assignment = parse(assignResponse);
        assertThat(assignment.get("componentCode").asText()).isEqualTo("GAJI_POKOK_TEST");
        assertThat(assignment.get("amount").asDouble()).isEqualTo(5000000.0);

        // VERIFY EMPLOYEE HAS SALARY COMPONENT
        APIResponse empDetail = get("/api/employees/" + employeeId);
        JsonNode empWithSalary = parse(empDetail);
        assertThat(empWithSalary.get("salaryComponents").size()).isEqualTo(1);
    }

    @Test
    @DisplayName("Employee creation without employeeId returns 400")
    void employeeCreationWithoutEmployeeIdReturns400() throws Exception {
        Map<String, Object> empRequest = new HashMap<>();
        empRequest.put("name", "Test No EmployeeId");
        empRequest.put("nikKtp", "9999888877776666");
        empRequest.put("ptkpStatus", "TK_0");
        empRequest.put("hireDate", "2025-01-01");
        empRequest.put("employmentType", "PERMANENT");
        empRequest.put("employmentStatus", "ACTIVE");

        APIResponse response = post("/api/employees", empRequest);
        assertThat(response.status())
                .as("Missing employeeId should return 400, not 500")
                .isEqualTo(400);

        JsonNode error = parse(response);
        log.info("Validation error response: {}", error);
        // Check that response contains validation error info
        assertThat(error.has("error") || error.has("fieldErrors") || error.has("detail"))
                .as("Response should contain error details")
                .isTrue();
    }

    @Test
    @DisplayName("Salary component assignment with non-overlapping date ranges")
    void salaryComponentNonOverlappingDateRanges() throws Exception {
        // Create salary component
        Map<String, Object> compRequest = new HashMap<>();
        compRequest.put("code", "GAPOK_RANGE_TEST");
        compRequest.put("name", "Gaji Pokok Range Test");
        compRequest.put("componentType", "EARNING");
        compRequest.put("defaultAmount", 5000000);
        compRequest.put("isTaxable", true);

        APIResponse compResponse = post("/api/salary-components", compRequest);
        assertThat(compResponse.status()).isEqualTo(201);
        String salaryComponentId = parse(compResponse).get("id").asText();

        // Create employee
        Map<String, Object> empRequest = new HashMap<>();
        empRequest.put("employeeId", "EMP-RANGE-TEST");
        empRequest.put("name", "Range Test Employee");
        empRequest.put("ptkpStatus", "TK_0");
        empRequest.put("hireDate", "2025-01-01");

        APIResponse empResponse = post("/api/employees", empRequest);
        assertThat(empResponse.status()).isEqualTo(201);
        String employeeId = parse(empResponse).get("id").asText();

        // First assignment: Jan-Apr 2025
        Map<String, Object> assign1 = new HashMap<>();
        assign1.put("salaryComponentId", salaryComponentId);
        assign1.put("amount", 11253000);
        assign1.put("effectiveDate", "2025-01-01");
        assign1.put("endDate", "2025-04-30");

        APIResponse assign1Response = post("/api/employees/" + employeeId + "/salary-components", assign1);
        assertThat(assign1Response.status())
                .as("First assignment should succeed: " + assign1Response.text())
                .isEqualTo(201);

        // Second assignment: May onwards (non-overlapping)
        Map<String, Object> assign2 = new HashMap<>();
        assign2.put("salaryComponentId", salaryComponentId);
        assign2.put("amount", 5000000);
        assign2.put("effectiveDate", "2025-05-01");

        APIResponse assign2Response = post("/api/employees/" + employeeId + "/salary-components", assign2);
        assertThat(assign2Response.status())
                .as("Non-overlapping second assignment should succeed: " + assign2Response.text())
                .isEqualTo(201);

        // Overlapping assignment should fail
        Map<String, Object> assign3 = new HashMap<>();
        assign3.put("salaryComponentId", salaryComponentId);
        assign3.put("amount", 8000000);
        assign3.put("effectiveDate", "2025-03-01");
        assign3.put("endDate", "2025-06-30");

        APIResponse assign3Response = post("/api/employees/" + employeeId + "/salary-components", assign3);
        assertThat(assign3Response.status())
                .as("Overlapping assignment should be rejected")
                .isEqualTo(400);

        // Verify employee has 2 salary components
        APIResponse empDetail = get("/api/employees/" + employeeId);
        JsonNode empWithSalary = parse(empDetail);
        assertThat(empWithSalary.get("salaryComponents").size()).isEqualTo(2);
    }

    // ==================== PAYROLL RUN TESTS ====================

    @Test
    @DisplayName("Payroll run lifecycle: create, calculate, approve, delete")
    void payrollRunLifecycle() throws Exception {
        // CREATE
        Map<String, Object> request = new HashMap<>();
        request.put("payrollPeriod", "2028-01");
        request.put("notes", "API Test Payroll Jan 2028");

        APIResponse createResponse = post("/api/payroll", request);
        assertThat(createResponse.status()).isEqualTo(201);

        JsonNode created = parse(createResponse);
        String payrollId = created.get("id").asText();
        assertThat(created.get("payrollPeriod").asText()).isEqualTo("2028-01");
        assertThat(created.get("status").asText()).isEqualTo("DRAFT");
        log.info("Created payroll run: id={}", payrollId);

        // CALCULATE
        Map<String, Object> calcRequest = new HashMap<>();
        testWages.setForAllEmployees(new java.math.BigDecimal("5000000"));
        calcRequest.put("jkkRiskClass", 1);

        APIResponse calcResponse = post("/api/payroll/" + payrollId + "/calculate", calcRequest);
        assertThat(calcResponse.status())
                .as("Calculate response: " + calcResponse.text())
                .isEqualTo(200);

        JsonNode calculated = parse(calcResponse);
        assertThat(calculated.get("status").asText()).isEqualTo("CALCULATED");
        assertThat(calculated.get("employeeCount").asInt()).isGreaterThanOrEqualTo(1);
        log.info("Payroll calculated: employeeCount={}", calculated.get("employeeCount").asInt());

        // GET DETAIL
        APIResponse detailResponse = get("/api/payroll/" + payrollId);
        assertThat(detailResponse.status()).isEqualTo(200);
        JsonNode detail = parse(detailResponse);
        assertThat(detail.get("details").size()).isGreaterThanOrEqualTo(1);

        // APPROVE
        APIResponse approveResponse = post("/api/payroll/" + payrollId + "/approve", Map.of());
        assertThat(approveResponse.status()).isEqualTo(200);
        assertThat(parse(approveResponse).get("status").asText()).isEqualTo("APPROVED");

        // DELETE (create a separate draft to test delete)
        Map<String, Object> draftRequest = new HashMap<>();
        draftRequest.put("payrollPeriod", "2028-06");
        APIResponse draftResponse = post("/api/payroll", draftRequest);
        assertThat(draftResponse.status()).isEqualTo(201);
        String draftId = parse(draftResponse).get("id").asText();

        APIResponse deleteResponse = delete("/api/payroll/" + draftId);
        assertThat(deleteResponse.status()).isEqualTo(204);
        log.info("Draft payroll deleted: id={}", draftId);
    }

    @Test
    @DisplayName("Issue #62: cancel an approved run; exports, payslip and 1721-A1 PDF; POSTED and CANCELLED runs cannot be cancelled")
    void cancelAndExports() throws Exception {
        String approvedId = approvedRun("2028-03");
        JsonNode detail = parse(get("/api/payroll/" + approvedId));
        String employeeId = detail.get("details").get(0).get("employeeId").asText();

        for (String report : List.of("summary", "pph21", "bpjs")) {
            String prefix = "summary".equals(report) ? "rekap-gaji" : report;
            assertFile(get("/api/payroll/" + approvedId + "/export/" + report + "/pdf"),
                    "application/pdf", prefix + "-2028-03.pdf", "%PDF");
            assertFile(get("/api/payroll/" + approvedId + "/export/" + report + "/excel"),
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", prefix + "-2028-03.xlsx", "PK");
        }
        assertThat(get("/api/payroll/" + approvedId + "/export/thr/pdf").status()).isEqualTo(400);
        assertThat(get("/api/payroll/" + approvedId + "/export/summary/csv").status()).isEqualTo(400);
        assertThat(get("/api/payroll/" + UUID.randomUUID() + "/export/summary/pdf").status()).isEqualTo(404);

        APIResponse payslip = get("/api/payroll/" + approvedId + "/payslip/" + employeeId + "/pdf");
        assertThat(payslip.status()).as(payslip.text()).isEqualTo(200);
        assertThat(payslip.headers()).containsEntry("content-type", "application/pdf");
        assertThat(new String(payslip.body(), 0, 4, java.nio.charset.StandardCharsets.ISO_8859_1)).isEqualTo("%PDF");
        assertThat(get("/api/payroll/" + approvedId + "/payslip/" + UUID.randomUUID() + "/pdf").status()).isEqualTo(404);

        // cancel: reason required, APPROVED -> CANCELLED, then CANCELLED cannot be cancelled again
        assertThat(post("/api/payroll/" + approvedId + "/cancel", Map.of("reason", " ")).status()).isEqualTo(400);
        APIResponse cancelled = post("/api/payroll/" + approvedId + "/cancel", Map.of("reason", "Periode dihitung ulang"));
        assertThat(cancelled.status()).as(cancelled.text()).isEqualTo(200);
        assertThat(parse(cancelled).get("status").asText()).isEqualTo("CANCELLED");
        APIResponse again = post("/api/payroll/" + approvedId + "/cancel", Map.of("reason", "lagi"));
        assertThat(again.status()).isEqualTo(409);
        assertThat(parse(again).get("message").asText()).isEqualTo("Payroll tidak dapat dibatalkan karena status: CANCELLED");

        // POSTED run: cancel refused; its year has a 1721-A1 PDF
        String postedId = approvedRun("2028-04");
        APIResponse posted = post("/api/payroll/" + postedId + "/post", Map.of());
        assertThat(posted.status()).as(posted.text()).isEqualTo(200);
        APIResponse cancelPosted = post("/api/payroll/" + postedId + "/cancel", Map.of("reason", "salah"));
        assertThat(cancelPosted.status()).isEqualTo(409);
        assertThat(parse(cancelPosted).get("message").asText()).isEqualTo("Payroll tidak dapat dibatalkan karena status: POSTED");

        String postedEmployee = parse(get("/api/payroll/" + postedId)).get("details").get(0).get("employeeId").asText();
        APIResponse a1 = get("/api/payroll/employees/" + postedEmployee + "/1721-a1/pdf?year=2028");
        assertThat(a1.status()).as(a1.text()).isEqualTo(200);
        assertThat(a1.headers()).containsEntry("content-type", "application/pdf");
        assertThat(a1.headers().get("content-disposition")).startsWith("attachment;").contains("1721-A1-").contains("-2028.pdf");
        assertThat(get("/api/payroll/employees/" + postedEmployee + "/1721-a1/pdf?year=2099").status()).isEqualTo(404);
    }

    private String approvedRun(String period) throws Exception {
        APIResponse created = post("/api/payroll", Map.of("payrollPeriod", period));
        assertThat(created.status()).as(created.text()).isEqualTo(201);
        String id = parse(created).get("id").asText();
        APIResponse calculated = post("/api/payroll/" + id + "/calculate", wageBody(5000000));
        assertThat(calculated.status()).as(calculated.text()).isEqualTo(200);
        assertThat(post("/api/payroll/" + id + "/approve", Map.of()).status()).isEqualTo(200);
        return id;
    }

    private void assertFile(APIResponse response, String contentType, String filename, String magic) {
        assertThat(response.status()).as(response.text()).isEqualTo(200);
        assertThat(response.headers()).containsEntry("content-type", contentType);
        assertThat(response.headers()).containsEntry("content-disposition", "attachment; filename=\"" + filename + "\"");
        assertThat(new String(response.body(), 0, magic.length(), java.nio.charset.StandardCharsets.ISO_8859_1)).isEqualTo(magic);
    }

    @Test
    @DisplayName("Year filter pages and counts only that year's runs, even when newer runs exist")
    void payrollListWithFilters() throws Exception {
        // 2027-01/02 are the target year; 2028-11 is newer, so it sorts first in the unfiltered list.
        // Filtering after paging returned an empty page 0 for year=2027&size=1.
        java.util.List<String> created = new java.util.ArrayList<>();
        try {
            for (String period : java.util.List.of("2027-01", "2027-02", "2028-11")) {
                APIResponse response = post("/api/payroll", Map.of("payrollPeriod", period));
                assertThat(response.status()).as(period + ": " + response.text()).isEqualTo(201);
                created.add(parse(response).get("id").asText());
            }

            JsonNode first = parse(get("/api/payroll?year=2027&size=1&page=0"));
            assertThat(first.get("page").get("totalElements").asInt()).isEqualTo(2);
            assertThat(first.get("page").get("totalPages").asInt()).isEqualTo(2);
            assertThat(first.get("content")).hasSize(1);
            assertThat(first.get("content").get(0).get("payrollPeriod").asText()).isEqualTo("2027-02");

            JsonNode second = parse(get("/api/payroll?year=2027&size=1&page=1"));
            assertThat(second.get("content")).hasSize(1);
            assertThat(second.get("content").get(0).get("payrollPeriod").asText()).isEqualTo("2027-01");

            JsonNode drafts = parse(get("/api/payroll?year=2027&status=DRAFT&size=20"));
            assertThat(drafts.get("page").get("totalElements").asInt()).isEqualTo(2);
            JsonNode approved = parse(get("/api/payroll?year=2027&status=APPROVED&size=20"));
            assertThat(approved.get("page").get("totalElements").asInt()).isZero();
        } finally {
            for (String id : created) {
                assertThat(delete("/api/payroll/" + id).status()).isEqualTo(204);
            }
        }
    }

    @Test
    @DisplayName("PPh 21 summary endpoint returns valid response")
    void pph21Summary() throws Exception {
        // Query for a year with no posted payroll — should return empty list
        APIResponse summaryResponse = get("/api/payroll/pph21/summary?year=2099");
        assertThat(summaryResponse.status()).isEqualTo(200);

        JsonNode summary = parse(summaryResponse);
        assertThat(summary.get("taxYear").asInt()).isEqualTo(2099);
        assertThat(summary.get("employees").isArray()).isTrue();
        assertThat(summary.get("totalGross").asDouble()).isEqualTo(0.0);
        assertThat(summary.get("totalPph21").asDouble()).isEqualTo(0.0);
    }

    @Test
    @DisplayName("1721-A1 returns 404 for employee with no payroll data")
    void generate1721A1NoData() throws Exception {
        // Get any employee
        APIResponse empResponse = get("/api/employees?active=true");
        JsonNode employees = parse(empResponse);
        assertThat(employees.size()).isGreaterThanOrEqualTo(1);
        String employeeId = employees.get(0).get("id").asText();

        // 1721-A1 for a year with no posted payroll
        APIResponse a1Response = get("/api/payroll/employees/" + employeeId + "/1721-a1?year=2099");
        assertThat(a1Response.status()).isEqualTo(404);
    }

    // ==================== SCHEDULE TESTS ====================

    @Test
    @DisplayName("Schedule CRUD lifecycle: create, get, delete")
    void scheduleCrudLifecycle() throws Exception {
        // Initially no schedule
        APIResponse getEmpty = get("/api/payroll/schedule");
        assertThat(getEmpty.status()).isEqualTo(404);

        // CREATE
        Map<String, Object> request = new HashMap<>();
        request.put("dayOfMonth", 28);
        request.put("jkkRiskClass", 1);
        request.put("autoCalculate", true);
        request.put("autoApprove", false);
        request.put("active", true);

        APIResponse createResponse = post("/api/payroll/schedule", request);
        assertThat(createResponse.status()).isEqualTo(200);

        JsonNode created = parse(createResponse);
        assertThat(created.get("dayOfMonth").asInt()).isEqualTo(28);
        assertThat(created.has("baseSalary")).isFalse();
        assertThat(created.get("jkkRiskClass").asInt()).isEqualTo(1);
        assertThat(created.get("autoCalculate").asBoolean()).isTrue();
        assertThat(created.get("autoApprove").asBoolean()).isFalse();
        assertThat(created.get("active").asBoolean()).isTrue();
        log.info("Schedule created: id={}", created.get("id").asText());

        // GET
        APIResponse getResponse = get("/api/payroll/schedule");
        assertThat(getResponse.status()).isEqualTo(200);
        JsonNode fetched = parse(getResponse);
        assertThat(fetched.get("dayOfMonth").asInt()).isEqualTo(28);

        // UPDATE (replace)
        request.put("dayOfMonth", 25);
        request.put("autoApprove", true);

        APIResponse updateResponse = post("/api/payroll/schedule", request);
        assertThat(updateResponse.status()).isEqualTo(200);
        JsonNode updated = parse(updateResponse);
        assertThat(updated.get("dayOfMonth").asInt()).isEqualTo(25);
        assertThat(updated.get("autoApprove").asBoolean()).isTrue();

        // DELETE
        APIResponse deleteResponse = delete("/api/payroll/schedule");
        assertThat(deleteResponse.status()).isEqualTo(204);

        // Verify deleted
        APIResponse getAfterDelete = get("/api/payroll/schedule");
        assertThat(getAfterDelete.status()).isEqualTo(404);
    }

    @Test
    @DisplayName("Schedule validation rejects invalid dayOfMonth")
    void scheduleValidation() {
        // dayOfMonth = 0 (invalid)
        Map<String, Object> request = new HashMap<>();
        request.put("dayOfMonth", 0);
        request.put("jkkRiskClass", 1);
        request.put("autoCalculate", true);

        APIResponse response = post("/api/payroll/schedule", request);
        assertThat(response.status()).isEqualTo(400);

        // dayOfMonth = 29 (invalid, max is 28)
        request.put("dayOfMonth", 29);
        response = post("/api/payroll/schedule", request);
        assertThat(response.status()).isEqualTo(400);
    }

    // ==================== HELPER METHODS ====================

    private APIResponse get(String path) {
        return apiContext.get(path,
                RequestOptions.create()
                        .setHeader("Authorization", "Bearer " + accessToken));
    }

    private APIResponse post(String path, Object data) {
        return apiContext.post(path,
                RequestOptions.create()
                        .setHeader("Authorization", "Bearer " + accessToken)
                        .setHeader("Content-Type", "application/json")
                        .setData(data));
    }

    private APIResponse put(String path, Object data) {
        return apiContext.put(path,
                RequestOptions.create()
                        .setHeader("Authorization", "Bearer " + accessToken)
                        .setHeader("Content-Type", "application/json")
                        .setData(data));
    }

    private APIResponse delete(String path) {
        return apiContext.delete(path,
                RequestOptions.create()
                        .setHeader("Authorization", "Bearer " + accessToken));
    }

    private JsonNode parse(APIResponse response) throws Exception {
        return objectMapper.readTree(response.text());
    }

    private String authenticateViaDeviceFlow() throws Exception {
        Map<String, String> codeRequest = new HashMap<>();
        codeRequest.put("clientId", "payroll-api-test");

        APIResponse codeResponse = apiContext.post("/api/device/code",
                RequestOptions.create()
                        .setHeader("Content-Type", "application/json")
                        .setData(codeRequest));

        assertThat(codeResponse.ok()).isTrue();

        JsonNode codeData = objectMapper.readTree(codeResponse.text());
        String deviceCode = codeData.get("deviceCode").asText();
        String userCode = codeData.get("userCode").asText();

        loginAsAdmin();
        navigateTo("/device?code=" + userCode);
        waitForPageLoad();

        page.locator("input[name='deviceName']").fill("Payroll API Test Device");
        page.locator("button[type='submit']:has-text('Otorisasi Perangkat')").click();
        waitForPageLoad();

        Map<String, String> tokenRequest = new HashMap<>();
        tokenRequest.put("deviceCode", deviceCode);

        AtomicReference<String> tokenRef = new AtomicReference<>();
        await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofSeconds(2)).until(() -> {
            APIResponse tokenResponse = apiContext.post("/api/device/token",
                    RequestOptions.create()
                            .setHeader("Content-Type", "application/json")
                            .setData(tokenRequest));
            if (tokenResponse.ok()) {
                JsonNode tokenData = objectMapper.readTree(tokenResponse.text());
                tokenRef.set(tokenData.get("accessToken").asText());
                return true;
            }
            return false;
        });

        return tokenRef.get();
    }

    /** Sets every employee's Gaji Pokok to the amount and returns the calculate request body. */
    private java.util.Map<String, Object> wageBody(long monthlyWage) {
        testWages.setForAllEmployees(java.math.BigDecimal.valueOf(monthlyWage));
        return java.util.Map.of("jkkRiskClass", 1);
    }
}
