package com.artivisi.accountingfinance;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Posting is refused when the transaction's month has no fiscal period. Tests post into the reserved
 * years of docs/developer-guide/extending/05-testing.md, so every test context gets an OPEN period for
 * each month of 2000-2210 that its own data did not define. The years in {@link #NO_PERIOD_YEARS} are
 * left empty: tests of period creation use them (FiscalPeriodServiceTest 2084-2099,
 * FiscalPeriodControllerFunctionalTest 2069-2071, WriteEndpointAuthorizationTest 2047).
 */
@Component
public class TestFiscalPeriods {

    public static final int FIRST_YEAR = 2000;
    public static final int LAST_YEAR = 2210;
    public static final String NO_PERIOD_YEARS =
            "2047, 2069, 2070, 2071, 2084, 2085, 2086, 2087, 2088, 2089, 2090, 2091, 2092, 2093, 2094, 2095, "
                    + "2096, 2097, 2098, 2099";

    private final JdbcTemplate jdbcTemplate;

    public TestFiscalPeriods(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void createMissingPeriods() {
        jdbcTemplate.update("""
                INSERT INTO fiscal_periods (year, month, status)
                SELECT y, m, 'OPEN' FROM generate_series(?, ?) y CROSS JOIN generate_series(1, 12) m
                WHERE y NOT IN (%s)
                ON CONFLICT (year, month) DO NOTHING""".formatted(NO_PERIOD_YEARS), FIRST_YEAR, LAST_YEAR);
    }
}
