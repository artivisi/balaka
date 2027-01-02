package com.artivisi.accountingfinance.functional;

import com.artivisi.accountingfinance.entity.DataImportWindow;
import com.artivisi.accountingfinance.entity.User;
import com.artivisi.accountingfinance.enums.Role;
import com.artivisi.accountingfinance.functional.service.ServiceTestDataInitializer;
import com.artivisi.accountingfinance.repository.DataImportWindowRepository;
import com.artivisi.accountingfinance.repository.UserRepository;
import com.artivisi.accountingfinance.ui.PlaywrightTestBase;
import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.Response;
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
import org.springframework.security.crypto.password.PasswordEncoder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * /settings/import page content, the import window, navigation and access control. Nothing
 * here submits an import that reaches DataImportService with data rows (it truncates the
 * tables it loads); import behaviour is verified in DataImportPersistenceTest, which runs in
 * its own Spring context.
 */
@DisplayName("Data Import Controller Tests")
@Import(ServiceTestDataInitializer.class)
class DataImportControllerFunctionalTest extends PlaywrightTestBase {

    @Autowired
    private DataImportWindowRepository windowRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void noWindow() {
        windowRepository.deleteAll();
    }

    @AfterEach
    void removeWindows() {
        windowRepository.deleteAll();
    }

    @Test
    @DisplayName("With no import window the page offers to open one and has no upload form")
    void closedWindowHidesUpload() {
        loginAsAdmin();
        navigateTo("/settings/import");
        waitForPageLoad();

        assertThat(page.locator("#page-title")).hasText("Import Data");
        assertThat(page.locator("#import-window-title")).hasText("Jendela Import");
        assertThat(page.locator("#import-window-closed")).hasText("Tertutup. Setiap upload ditolak.");
        assertThat(page.locator("#window-minutes")).hasAttribute("min", "1");
        assertThat(page.locator("#window-minutes")).hasAttribute("max", "240");
        assertThat(page.locator("#window-minutes")).hasValue("");
        assertThat(page.locator("#btn-open-window")).hasAttribute("type", "submit");
        assertThat(page.locator("#import-window-open")).hasCount(0);
        assertThat(page.locator("#file")).hasCount(0);
        assertThat(page.locator("#btn-import")).hasCount(0);
    }

    @Test
    @DisplayName("Opening a window shows its expiry and the ZIP upload; closing it removes the upload")
    void openAndCloseWindow() {
        loginAsAdmin();
        navigateTo("/settings/import");
        waitForPageLoad();

        page.locator("#window-minutes").fill("15");
        page.locator("#btn-open-window").click();
        waitForPageLoad();

        DataImportWindow window = windowRepository.findAll().get(0);
        assertEquals("admin", window.getOpenedBy());
        assertEquals(15, Duration.between(window.getOpenedAt(), window.getExpiresAt()).toMinutes());
        String expiry = window.getExpiresAt().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"));
        assertThat(page.locator("#import-success-message")).hasText("Jendela import dibuka sampai " + expiry);
        assertThat(page.locator("#import-window-open")).hasText("Terbuka sampai " + expiry + ", dibuka oleh admin");
        assertThat(page.locator("#import-window-closed")).hasCount(0);

        assertThat(page.locator("#import-title")).hasText("Import Data Lengkap");
        assertThat(page.locator("#file")).hasAttribute("type", "file");
        assertThat(page.locator("#file")).hasAttribute("accept", ".zip");
        assertThat(page.locator("#file")).hasAttribute("name", "file");
        assertThat(page.locator("#btn-import")).hasAttribute("type", "submit");
        assertThat(page.locator("#instructions-title")).hasText("Petunjuk");
        assertThat(page.locator("section ol li")).hasText(new String[] {
                "Semua tabel akan dikosongkan (truncate)",
                "Data dari CSV diimpor sesuai urutan dependensi",
                "File dokumen dikembalikan ke folder storage"});

        page.locator("#btn-close-window").click();
        waitForPageLoad();

        assertThat(page.locator("#import-success-message")).hasText("Jendela import ditutup");
        assertThat(page.locator("#import-window-closed")).isVisible();
        assertThat(page.locator("#file")).hasCount(0);
        DataImportWindow closed = windowRepository.findById(window.getId()).orElseThrow();
        assertEquals("admin", closed.getClosedBy());
        assertNotNull(closed.getClosedAt());
    }

    @Test
    @DisplayName("A window duration outside 1-240 minutes is refused and no window is created")
    void windowDurationOutOfRangeRefused() {
        loginAsAdmin();
        navigateTo("/settings/import");
        waitForPageLoad();
        String csrf = page.locator("meta[name='_csrf']").getAttribute("content");

        for (String minutes : new String[] {"0", "241"}) {
            APIResponse response = page.request().post(baseUrl() + "/settings/import/window",
                    RequestOptions.create().setHeader("X-CSRF-TOKEN", csrf)
                            .setForm(FormData.create().set("minutes", minutes)));
            assertTrue(response.text().contains("Durasi jendela import harus 1 sampai 240 menit"), minutes);
        }
        assertEquals(0, windowRepository.count());
    }

    @Test
    @DisplayName("An administrator's upload with no window open is refused, audit-logged, and imports nothing")
    void uploadRefusedWhileWindowClosed() throws IOException {
        loginAsAdmin();
        navigateTo("/settings/import");
        waitForPageLoad();
        String csrf = page.locator("meta[name='_csrf']").getAttribute("content");
        LocalDateTime start = LocalDateTime.now();

        APIResponse upload = page.request().post(baseUrl() + "/settings/import",
                RequestOptions.create().setHeader("X-CSRF-TOKEN", csrf)
                        .setMultipart(FormData.create().set("file", new FilePayload(
                                "closed.zip", "application/zip", roleZip("staff", "ADMIN")))));

        assertTrue(upload.text().contains("Import ditutup. Buka jendela import terlebih dahulu."), upload.text());
        assertEquals(0, staffRoleCount("ADMIN"));
        assertEquals(1, jdbcTemplate.queryForObject("""
                SELECT count(*) FROM security_audit_logs WHERE event_type = 'DATA_IMPORT' AND NOT success
                AND username = 'admin' AND details = 'Data import refused: no import window is open'
                AND timestamp >= ?""", Integer.class, start));
    }

    @Test
    @DisplayName("An expired window counts as closed: the page has no upload and an upload is refused")
    void expiredWindowIsClosed() throws IOException {
        DataImportWindow expired = new DataImportWindow();
        expired.setOpenedBy("admin");
        expired.setOpenedAt(LocalDateTime.now().minusMinutes(20));
        expired.setExpiresAt(LocalDateTime.now().minusMinutes(5));
        windowRepository.save(expired);

        loginAsAdmin();
        navigateTo("/settings/import");
        waitForPageLoad();
        assertThat(page.locator("#import-window-closed")).isVisible();
        assertThat(page.locator("#file")).hasCount(0);

        String csrf = page.locator("meta[name='_csrf']").getAttribute("content");
        APIResponse upload = page.request().post(baseUrl() + "/settings/import",
                RequestOptions.create().setHeader("X-CSRF-TOKEN", csrf)
                        .setMultipart(FormData.create().set("file", new FilePayload(
                                "expired.zip", "application/zip", roleZip("staff", "ADMIN")))));

        assertTrue(upload.text().contains("Import ditutup. Buka jendela import terlebih dahulu."), upload.text());
        assertEquals(0, staffRoleCount("ADMIN"));
    }

    @Test
    @DisplayName("An OWNER gets 403 on the import page, the upload and the window, and gains no role; export stays open")
    void ownerCannotImport() throws IOException {
        String username = "import-owner-" + UUID.randomUUID().toString().substring(0, 8);
        User owner = new User();
        owner.setUsername(username);
        owner.setPassword(passwordEncoder.encode("password"));
        owner.setFullName("Pemilik Import");
        owner.setEmail(username + "@example.com");
        owner.setActive(true);
        owner.addRole(Role.OWNER, "system");
        userRepository.save(owner);

        // A window opened by the administrator does not admit the OWNER.
        DataImportWindow open = new DataImportWindow();
        open.setOpenedBy("admin");
        open.setOpenedAt(LocalDateTime.now());
        open.setExpiresAt(LocalDateTime.now().plusMinutes(30));
        windowRepository.save(open);

        login(username, "password");
        Response pageResponse = page.navigate(baseUrl() + "/settings/import");
        assertEquals(403, pageResponse.status());
        assertThat(page.locator("#access-denied-page")).isVisible();

        navigateTo("/dashboard");
        assertThat(page.locator("#nav-data-import")).hasCount(0);
        String csrf = page.locator("meta[name='_csrf']").getAttribute("content");
        APIResponse upload = page.request().post(baseUrl() + "/settings/import",
                RequestOptions.create().setHeader("X-CSRF-TOKEN", csrf).setMaxRedirects(0)
                        .setMultipart(FormData.create().set("file", new FilePayload(
                                "owner.zip", "application/zip", roleZip(username, "ADMIN")))));
        assertEquals(403, upload.status());
        APIResponse openWindow = page.request().post(baseUrl() + "/settings/import/window",
                RequestOptions.create().setHeader("X-CSRF-TOKEN", csrf).setMaxRedirects(0)
                        .setForm(FormData.create().set("minutes", "30")));
        assertEquals(403, openWindow.status());

        assertEquals(List.of("OWNER"), jdbcTemplate.queryForList("""
                SELECT r.role FROM user_roles r JOIN users u ON u.id = r.id_user WHERE u.username = ?""",
                String.class, username));

        Response exportPage = page.navigate(baseUrl() + "/settings/export");
        assertEquals(200, exportPage.status());
        assertThat(page.locator("#page-title")).hasText("Ekspor Data");
    }

    @Test
    @DisplayName("Back link opens the data export page")
    void shouldNavigateToExportPage() {
        loginAsAdmin();
        navigateTo("/settings/import");
        waitForPageLoad();

        assertThat(page.locator("#link-to-export")).hasAttribute("href", "/settings/export");
        page.locator("#link-to-export").click();
        waitForPageLoad();

        assertThat(page).hasURL(baseUrl() + "/settings/export");
        assertThat(page.locator("#page-title")).hasText("Ekspor Data");
    }

    @Test
    @DisplayName("A user without DATA_IMPORT gets 403 on the import page and the upload")
    void shouldDenyWithoutDataImportPermission() throws IOException {
        login("staff", "password");

        Response pageResponse = page.navigate(baseUrl() + "/settings/import");
        assertEquals(403, pageResponse.status());
        assertThat(page.locator("#access-denied-page")).isVisible();

        navigateTo("/dashboard");
        String csrf = page.locator("meta[name='_csrf']").getAttribute("content");
        // Header-only CSV: even if the endpoint were reachable, nothing would be truncated.
        APIResponse upload = page.request().post(baseUrl() + "/settings/import",
                RequestOptions.create().setHeader("X-CSRF-TOKEN", csrf).setMaxRedirects(0)
                        .setMultipart(FormData.create().set("file", new FilePayload(
                                "denied.zip", "application/zip", headerOnlyZip()))));
        assertEquals(403, upload.status());
    }

    private int staffRoleCount(String role) {
        return jdbcTemplate.queryForObject("""
                SELECT count(*) FROM user_roles r JOIN users u ON u.id = r.id_user
                WHERE u.username = 'staff' AND r.role = ?""", Integer.class, role);
    }

    private static byte[] roleZip(String username, String role) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bytes)) {
            zos.putNextEntry(new ZipEntry("29_user_roles.csv"));
            zos.write(("username,role,created_by,created_at\n" + username + "," + role + ",system,\n")
                    .getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return bytes.toByteArray();
    }

    private static byte[] headerOnlyZip() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bytes)) {
            zos.putNextEntry(new ZipEntry("07_clients.csv"));
            zos.write("code,name\n".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return bytes.toByteArray();
    }
}
