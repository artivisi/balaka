-- Payroll takes each employee's wage from the salary components assigned to that employee.
-- The schedule no longer carries one base salary for everyone.
ALTER TABLE payroll_schedule DROP COLUMN base_salary;
