package com.artivisi.accountingfinance.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V033 raises each year's JOURNAL sequence row to the highest JE-YYYY-NNNN already in
 * journal_entries, and creates the row for a year that has numbers but no row.
 */
@DisplayName("V033 journal sequence catch-up migration")
class V033JournalSequenceCatchUpMigrationTest {

    private static PostgreSQLContainer<?> postgres;
    private static JdbcTemplate jdbc;
    private static DriverManagerDataSource dataSource;
    private static UUID account;
    private static UUID transaction;
    private static int lineOrder;

    @BeforeAll
    static void migrateToV032AndSeedJournals() {
        postgres = new PostgreSQLContainer<>("postgres:18-alpine");
        postgres.start();
        dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        jdbc = new JdbcTemplate(dataSource);

        flyway("32").migrate();

        account = UUID.randomUUID();
        jdbc.update("INSERT INTO chart_of_accounts (id, account_code, account_name, account_type, normal_balance) "
                + "VALUES (?, '9.9.98', 'V033', 'ASSET', 'DEBIT')", account);
        UUID template = UUID.randomUUID();
        jdbc.update("INSERT INTO journal_templates (id, template_name, category, cash_flow_category) "
                + "VALUES (?, 'V033', 'EXPENSE', 'OPERATING')", template);
        transaction = UUID.randomUUID();
        jdbc.update("INSERT INTO transactions (id, transaction_date, id_journal_template, amount, description) "
                + "VALUES (?, DATE '2025-01-01', ?, 1, 'V033')", transaction, template);

        // 2025: row behind the numbers in use (manual journals reached 0012, one number is past 9999)
        seededSequence("JOURNAL", 2025, 7);
        entry("JE-2025-0007-01");
        entry("JE-2025-0012-01");
        entry("JE-2025-0012-02");
        entry("JE-2025-10003-01");
        // 2024: row ahead of the numbers in use
        sequence("JOURNAL", "JE", 2024, 40);
        entry("JE-2024-0005-01");
        // 2023: numbers without a row
        entry("JE-2023-0003");
        // other sequences and other number formats stay as they are
        seededSequence("TRANSACTION", 2025, 2);
        entry("FC-2025-0099");
        entry(null);

        flyway("33").migrate();
    }

    @AfterAll
    static void stop() {
        postgres.stop();
    }

    @Test
    @DisplayName("A row behind the numbers in use is raised to the highest one")
    void rowBehindIsRaised() {
        assertThat(lastNumber("JOURNAL", 2025)).isEqualTo(10003);
    }

    @Test
    @DisplayName("A row ahead of the numbers in use keeps its value")
    void rowAheadIsKept() {
        assertThat(lastNumber("JOURNAL", 2024)).isEqualTo(40);
    }

    @Test
    @DisplayName("A year with numbers and no row gets one")
    void missingRowIsCreated() {
        assertThat(lastNumber("JOURNAL", 2023)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT prefix FROM transaction_sequences "
                + "WHERE sequence_type = 'JOURNAL' AND year = 2023", String.class)).isEqualTo("JE");
    }

    @Test
    @DisplayName("Other sequences are untouched and no other row appears")
    void otherSequencesUntouched() {
        assertThat(lastNumber("TRANSACTION", 2025)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM transaction_sequences", Integer.class)).isEqualTo(4);
    }

    private static Integer lastNumber(String type, int year) {
        return jdbc.queryForObject("SELECT last_number FROM transaction_sequences "
                + "WHERE sequence_type = ? AND year = ?", Integer.class, type, year);
    }

    private static Flyway flyway(String target) {
        return Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .target(target)
                .load();
    }

    private static void sequence(String type, String prefix, int year, int lastNumber) {
        jdbc.update("INSERT INTO transaction_sequences (id, sequence_type, prefix, year, last_number) "
                + "VALUES (?, ?, ?, ?, ?)", UUID.randomUUID(), type, prefix, year, lastNumber);
    }

    /** V004 seeds the 2025 TRANSACTION and JOURNAL rows. */
    private static void seededSequence(String type, int year, int lastNumber) {
        assertThat(jdbc.update("UPDATE transaction_sequences SET last_number = ? "
                + "WHERE sequence_type = ? AND year = ?", lastNumber, type, year)).isEqualTo(1);
    }

    private static void entry(String journalNumber) {
        jdbc.update("INSERT INTO journal_entries (id, journal_number, id_transaction, id_account, debit_amount, "
                        + "credit_amount, line_order) VALUES (?, ?, ?, ?, 1, 0, ?)",
                UUID.randomUUID(), journalNumber, transaction, account, ++lineOrder);
    }
}
