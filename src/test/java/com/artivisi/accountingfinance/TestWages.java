package com.artivisi.accountingfinance;

import com.artivisi.accountingfinance.entity.PayrollRun;
import com.artivisi.accountingfinance.service.PayrollService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Payroll reads each employee's wage from the earning components assigned to that employee. Tests that
 * need "every employee earns the same amount" set it here: the earning assignments of all employees are
 * replaced by one row of the given amount on the first earning component of the pack, in effect from 2000-01-01.
 */
@Component
public class TestWages {

    private final JdbcTemplate jdbcTemplate;
    private final PayrollService payrollService;

    public TestWages(JdbcTemplate jdbcTemplate, PayrollService payrollService) {
        this.jdbcTemplate = jdbcTemplate;
        this.payrollService = payrollService;
    }

    public void setForAllEmployees(BigDecimal monthlyWage) {
        jdbcTemplate.update("""
                DELETE FROM employee_salary_components
                WHERE salary_component_id IN (SELECT id FROM salary_components WHERE component_type = 'EARNING')""");
        int assigned = jdbcTemplate.update("""
                INSERT INTO employee_salary_components (employee_id, salary_component_id, amount, effective_date)
                SELECT e.id, c.id, ?, DATE '2000-01-01'
                FROM employees e CROSS JOIN salary_components c
                WHERE c.id = (SELECT id FROM salary_components
                              WHERE component_type = 'EARNING' AND active = true AND is_percentage = false
                              ORDER BY display_order, code LIMIT 1)""", monthlyWage);
        if (assigned == 0) {
            throw new IllegalStateException("No employee or no earning salary component in this test database");
        }
    }

    public PayrollRun calculate(UUID payrollRunId, BigDecimal monthlyWage, int jkkRiskClass) {
        setForAllEmployees(monthlyWage);
        return payrollService.calculatePayroll(payrollRunId, jkkRiskClass);
    }
}
