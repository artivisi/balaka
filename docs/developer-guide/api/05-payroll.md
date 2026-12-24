# Payroll API

Payroll management, PPh 21 calculation, and 1721-A1 generation. All endpoints require `Authorization: Bearer <token>`.
Read endpoints need the `tax-export:read` scope; write endpoints need `payroll:write`. The token user's
role must also hold the permission (see [Authentication](01-authentication.md#scopes-and-authorization)):

| Endpoint | Scope | Permission |
|----------|-------|------------|
| `GET /api/payroll/**` | `tax-export:read` | `PAYROLL_VIEW` |
| `POST /api/payroll`, `POST /api/payroll/{id}/calculate`, `DELETE /api/payroll/{id}` | `payroll:write` | `PAYROLL_CREATE` |
| `POST /api/payroll/{id}/approve` | `payroll:write` | `PAYROLL_APPROVE` |
| `POST /api/payroll/{id}/post` | `payroll:write` | `PAYROLL_POST` |
| `POST /api/payroll/{id}/cancel` | `payroll:write` | `PAYROLL_CANCEL` |
| `POST /api/payroll/{id}/payments`, `POST /api/payroll/{id}/payments/reclassify`, `DELETE /api/payroll/{id}/payments/{paymentId}` | `payroll:write` | `PAYROLL_POST` |
| `POST /api/payroll/{id}/payments/from-bank-line` | `payroll:write` and `bank-recon:write` | `PAYROLL_POST` and `BANK_RECONCILIATION_MATCH` |
| `GET /api/payroll/{id}/export/**`, `GET /api/payroll/{id}/payslip/**`, `GET /api/payroll/employees/{id}/1721-a1/pdf` | `tax-export:read` | `PAYROLL_VIEW` and `PAYROLL_EXPORT` |
| `POST /api/payroll/schedule`, `DELETE /api/payroll/schedule` | `payroll:write` | `PAYROLL_CREATE` and `PAYROLL_APPROVE` |
| `GET /api/employees/**` | `tax-export:read` | `EMPLOYEE_VIEW` |
| `POST /api/employees` | `payroll:write` | `EMPLOYEE_CREATE` |
| `PUT /api/employees/{id}`, `POST/PUT /api/employees/{id}/salary-components/**` | `payroll:write` | `EMPLOYEE_EDIT` |
| `GET /api/salary-components` | `tax-export:read` | `SALARY_COMPONENT_VIEW` |
| `POST/PUT/DELETE /api/salary-components/**` | `payroll:write` | `SALARY_COMPONENT_MANAGE` |

Base URL: `/api/payroll`

## Payroll Run Lifecycle

```
DRAFT ──calculate──> CALCULATED ──approve──> APPROVED ──post──> POSTED
  │                       │                      │
  └──delete               └──recalculate         └──cancel ──> CANCELLED
                                                    (also from DRAFT and CALCULATED)
```

- **DRAFT**: payroll run created, no calculations yet.
- **CALCULATED**: BPJS and PPh 21 computed for all active employees.
- **APPROVED**: reviewed and approved, ready for posting.
- **POSTED**: accrual journal created (expense / Hutang Gaji, Hutang BPJS, Hutang PPh 21). Payroll data appears in summary and 1721-A1 endpoints. Payments of the three liabilities are recorded with the [Payments](#payments) endpoints.

## List Payroll Runs

```http
GET /api/payroll?year=2025&status=POSTED&page=0&size=20
```

| Parameter | Type | Required | Description |
|-----------|------|----------|-------------|
| `year` | int | no | Filter by year |
| `status` | enum | no | Filter by status: `DRAFT`, `CALCULATED`, `APPROVED`, `POSTED` |
| `outstandingNetPay` | boolean | no | `true`: POSTED runs whose net pay outstanding (accrued - paid - pending) is above zero. Not combinable with `year` or `status` (400) |
| `page` | int | no | Page number (0-based) |
| `size` | int | no | Page size |

Response: paginated `PayrollRunResponse` list.

## Create Payroll Run

```http
POST /api/payroll
Content-Type: application/json
```

```json
{
  "payrollPeriod": "2025-12",
  "notes": "December 2025 payroll"
}
```

Response: `201 Created`

```json
{
  "id": "uuid",
  "payrollPeriod": "2025-12",
  "status": "DRAFT",
  "employeeCount": 0,
  "totalGross": 0,
  "totalDeductions": 0,
  "totalNet": 0,
  "totalPph21": 0,
  "notes": "December 2025 payroll"
}
```

Only one payroll run per period is allowed. Returns `400` if a run already exists for that period.

## Get Payroll Run Detail

```http
GET /api/payroll/{id}
```

Returns the payroll run with all employee payroll details (gross salary, deductions, PPh 21, net salary per employee).

## Bonus and THR

```
GET    /api/payroll/{id}/additions
POST   /api/payroll/{id}/additions
DELETE /api/payroll/{id}/additions/{additionId}
```

Writes need scope `payroll:write` and `PAYROLL_CREATE`; reads need `tax-export:read` and `PAYROLL_VIEW`.

```json
{ "employeeId": "uuid", "type": "BONUS", "amount": 5000000, "description": "Kinerja" }
```

`type` is `BONUS` or `THR`. The run must be DRAFT or CALCULATED (otherwise `409`); a CALCULATED run is recalculated at once with its JKK class. The employee must be active (otherwise `400`). A calculation fails with `409` if a row belongs to an employee who has since become inactive.

On the detail: `baseSalary` is the employee's fixed wage (the sum of the EARNING salary components assigned to that employee and in effect on the last day of the period), and `grossSalary = baseSalary + bonus + thr`. The TER rate and base use `grossSalary + benefitInKind`; BPJS uses `baseSalary`. December `pph21` is negative when the year was over-withheld, and adds to `netPay`.

## Calculate Payroll

```http
POST /api/payroll/{id}/calculate
Content-Type: application/json
```

```json
{
  "jkkRiskClass": 2
}
```

| Field | Type | Required | Description |
|-------|------|----------|-------------|
| `jkkRiskClass` | int | yes | JKK risk class 1-5 |

Each employee's wage comes from the salary components assigned to that employee (`POST /api/employees/{id}/salary-components`, or the employee page). The call fails and calculates nothing when an active employee has no EARNING component in effect on the last day of the period, or has one without an amount; the message names the employees. The request no longer accepts `baseSalary` (removed 2026-12).

Calculates BPJS contributions and PPh 21 for all active employees. PPh 21 uses TER method (PMK 168/2023) for January--November. December uses annual reconciliation with progressive tax brackets (PP 58/2023).

Transitions status to `CALCULATED`. Returns `400` if no active employees exist.

## Approve Payroll

```http
POST /api/payroll/{id}/approve
```

Transitions from `CALCULATED` to `APPROVED`. Returns `400` if not in `CALCULATED` status.

## Post Payroll

```http
POST /api/payroll/{id}/post
```

Creates a journal entry using the journal template named `Post Gaji Bulanan`. Template lines with zero amounts are skipped (e.g., PPh 21 = 0 for low-salary employees). Transitions to `POSTED`.

When POSTED journals outside payroll already debit salary accounts in the period (`ledgerOutsideRun > 0` in the [reconciliation](#reconciliation)), the call returns `409` and lists them: posting would expense salary twice. Repeat with `?confirmSalaryBookedOutside=true` to post anyway, then [reclassify](#reclassify-salary-booked-outside-payroll) those journals.

Returns `500` if the payroll template is not found.

## Delete Payroll Run

```http
DELETE /api/payroll/{id}
```

Only `DRAFT` payroll runs can be deleted. Response: `204 No Content`.

## Payments

Payments of a POSTED run's liabilities. The liability account comes from the payroll template's credit line: `NET_PAY` (formula `netPay`), `BPJS` (`totalBpjs…`), `PPH21` (`pph21`). Each payment is one "Jurnal Manual" transaction, `DRAFT` unless `autoPost: true`; post a draft with `POST /api/transactions/{id}/post`. A payment draft cannot be edited with `PUT /api/transactions/{id}` (409); delete it and record it again.

```http
GET /api/payroll/{id}/payments
```

```json
{
  "runId": "…", "payrollPeriod": "2026-01", "runStatus": "POSTED",
  "liabilities": [
    {"liability": "NET_PAY", "accountCode": "2.1.10", "accountName": "Hutang Gaji",
     "accrued": 9600000.00, "paid": 4800000.00, "pending": 0, "outstanding": 4800000.00}
  ],
  "payments": [
    {"id": "…", "liability": "NET_PAY", "kind": "PAYMENT", "paymentDate": "2026-02-03",
     "amount": 4800000.00, "feeAmount": 6500.00, "bankAccountCode": "1.1.02", "feeAccountCode": "5.2.01",
     "expenseAccountCode": null, "sourceTransactionId": null, "sourceTransactionNumber": null,
     "bankStatementItemId": null, "transactionId": "…", "transactionNumber": "TRX-2026-0101",
     "transactionStatus": "POSTED", "notes": null}
  ]
}
```

`accrued` is the net credit of the run's journal on the account; `paid` counts payments whose journal is POSTED, `pending` DRAFT ones, VOID ones count nowhere; `outstanding = accrued - paid - pending`. Empty lists for a run that is not POSTED.

Write endpoints return `{ "payment": {…}, "created": true, "liabilities": [ …after the call… ] }`.

### Record a Payment

```http
POST /api/payroll/{id}/payments
{
  "liability": "NET_PAY",
  "paymentDate": "2026-02-03",
  "bankAccountCode": "1.1.02",
  "amount": 4800000,
  "feeAmount": 6500,
  "feeAccountCode": "5.2.01",
  "notes": "Transfer gaji Januari",
  "autoPost": true
}
```

Journal: DR liability `amount`, DR `feeAccountCode` `feeAmount`, CR `bankAccountCode` `amount + feeAmount`. `feeAmount` and `autoPost` are required (`0` and `false` when not used); `feeAccountCode` is required when `feeAmount > 0`. `bankAccountCode` must be a cash/bank account.

| Status | When |
|--------|------|
| 201 | Recorded |
| 400 | Missing field, unknown/header/inactive account, account not cash/bank, fee without fee account |
| 404 | Run not found |
| 409 | Run not POSTED; `amount` above `outstanding` (DRAFT payments count, so a second draft of the same payment is refused); `autoPost` refused (closed period, required evidence) |

### Reclassify Salary Booked Outside Payroll

```http
POST /api/payroll/{id}/payments/reclassify
{
  "sourceTransactionId": "…",
  "liability": "NET_PAY",
  "amount": 4800000,
  "expenseAccountCode": "5.1.01",
  "autoPost": false
}
```

For a POSTED journal that debited a salary expense account instead of the liability. Journal: DR liability / CR `expenseAccountCode`, dated on the source journal's date. `expenseAccountCode` must be debited by the source and by the payroll template; it may be omitted when the source debits exactly one such account. `amount` cannot exceed the run's outstanding nor the source's debit on that account minus earlier non-void reclassifications (409). A payroll journal or payroll payment as source: 400.

### Record a Payment from a Bank Statement Line

```http
POST /api/payroll/{id}/payments/from-bank-line
{
  "reconciliationId": "…",
  "statementItemId": "…",
  "liability": "NET_PAY",
  "feeAmount": 6500,
  "feeAccountCode": "5.2.01",
  "autoPost": false
}
```

`amount` = the line's debit (money out) - `feeAmount`; `paymentDate` = the line's date; bank account = the GL account of the statement's company bank account. The new journal is matched to the line in the reconciliation (match type `MANUAL`). One line backs at most one payment: repeating the request returns the existing payment with `200` and `"created": false`; the same line for another run or liability is `409`. Completed reconciliation or a line matched elsewhere: `409`.

### Delete a Pending Payment

```http
DELETE /api/payroll/{id}/payments/{paymentId}
```

Deletes a DRAFT payment and its journal; a matched bank line returns to `UNMATCHED`. Response: the run's payments as in `GET`. A POSTED payment returns `409`; void its transaction instead, after which it no longer counts.

## Reconciliation

```
GET /api/payroll/reconciliation?year=2026
GET /api/payroll/reconciliation/2026-03
```

Scope `tax-export:read` and `PAYROLL_VIEW`. Salary accounts are the debit lines of the payroll template with formula `grossSalary`, `bonus` or `thr`. Ledger figures are net debits from POSTED journals, closing entries excluded.

| Field | Meaning |
|-------|---------|
| `runId`, `runStatus` | Run of the period, `null` when none or cancelled |
| `runSalary`, `runBonus`, `runThr` | Parts of `runCashGross` |
| `runBenefitInKind` | Natura counted in the run; not on salary accounts |
| `runTaxableIncome`, `runPph21` | PPh 21 base and tax of the masa, posted or not; see `runStatus` |
| `ledgerSalaryExpense` | `ledgerFromRun` + `ledgerOutsideRun` |
| `ledgerPph21FromRun` | Net credit on the PPh 21 account from the run's journal |
| `difference` | `ledgerSalaryExpense - runCashGross` when POSTED, else `ledgerSalaryExpense` |
| `status` | `MATCHED`, `DIFFERENCE`, `RUN_NOT_POSTED`, `LEDGER_WITHOUT_RUN`, `NO_ACTIVITY` |
| `journalsOutsideRun` | Journals outside the run debiting a salary account, including DRAFT |

The year response has `periods` (12 rows) and `ledgerSalaryExpense`, `postedCashGross`, `postedTaxableIncome`, `postedPph21`, `difference`.

Java callers use `PayrollReconciliationService.reconcile(YearMonth)` and `reconcileYear(int)`.

`warnings` on `POST /api/payroll`, `/calculate`, `/approve`, `/post` and `GET /api/payroll/{id}` lists salary journals outside the run. The field is absent on list rows.

## 1721-A1 (Employee Tax Proof)

```http
GET /api/payroll/employees/{employeeId}/1721-a1?year=2025
```

Generates annual PPh 21 tax proof (bukti potong) data for a single employee. Only includes data from `POSTED` payroll runs.

Response:

```json
{
  "year": 2025,
  "employee": {
    "name": "John Doe",
    "npwp": "12.345.678.9-012.000",
    "nikKtp": "1234567890123456",
    "ptkpStatus": "TK_0",
    "hireDate": "2024-01-15",
    "resignDate": null,
    "monthCount": 12
  },
  "calculation": {
    "penghasilanBruto": 72000000,
    "biayaJabatan": 3600000,
    "iuranPensiun": 2160000,
    "penghasilanNeto": 66240000,
    "ptkp": 54000000,
    "pkp": 12240000,
    "pph21Terutang": 612000,
    "pph21Dipotong": 612000,
    "pph21KurangBayar": 0
  },
  "monthlyBreakdown": [
    { "period": "2025-01", "grossSalary": 6000000, "pph21": 60000 },
    { "period": "2025-02", "grossSalary": 6000000, "pph21": 60000 }
  ]
}
```

`penghasilanNeto` = `penghasilanBruto` - `biayaJabatan` (5%, max 6,000,000) - `iuranPensiun` (employee-paid JHT and JP). The employee's BPJS Kesehatan contribution is not deducted. `pkp` is rounded down to the thousand. The December payroll run, this endpoint, the 1721-A1 PDF and the annual e-Bupot export use the same computation.

Returns `404` if the employee has no `POSTED` payroll data for the given year.

## Benefit in Kind (Natura)

```http
GET    /api/benefits-in-kind?year=2025        # tax-export:read + PAYROLL_VIEW
POST   /api/benefits-in-kind                  # payroll:write + PAYROLL_CREATE
DELETE /api/benefits-in-kind/{id}             # payroll:write + PAYROLL_CREATE
```

```json
{"transactionId": "...", "employeeId": "...", "amount": 2000000, "description": "Fasilitas mobil"}
```

The transaction must be `POSTED` (409 otherwise) and the recipients' total cannot exceed its expense debit (400). The first recipient adds the system tag `NATURA`. `POST /api/payroll/{id}/calculate` adds rows dated from 1 January to the period end, not yet counted by a run, to the recipient's PPh 21 base; cash `grossSalary` is unchanged. `payrollPeriod` in the response shows the counting run; such a row cannot be deleted (409) and its transaction cannot be voided until the run is recalculated or cancelled.

`penghasilanBruto` on 1721-A1, `totalGross` on the PPh 21 annual summary, and the annual e-Bupot export include natura from `POSTED` runs.

## PPh 21 Annual Summary

```http
GET /api/payroll/pph21/summary?year=2025
```

Aggregates PPh 21 data across all employees from `POSTED` payroll runs. Returns total gross, total PPh 21, and per-employee breakdown.

## Payroll Schedule (Automated Runs)

### Get Schedule

```http
GET /api/payroll/schedule
```

Returns the current payroll schedule configuration, or `404` if not configured.

### Create/Update Schedule

```http
POST /api/payroll/schedule
Content-Type: application/json
```

```json
{
  "dayOfMonth": 25,
  "jkkRiskClass": 2,
  "autoCalculate": true,
  "autoApprove": false,
  "active": true
}
```

| Field | Type | Required | Description |
|-------|------|----------|-------------|
| `dayOfMonth` | int | yes | Day of month to create payroll (1-28) |
| `jkkRiskClass` | int | yes | JKK risk class (1-5) |
| `autoCalculate` | boolean | yes | Automatically calculate after creation |
| `autoApprove` | boolean | no | Automatically approve after calculation |
| `active` | boolean | no | Enable/disable the schedule (default: true) |

Only one schedule exists at a time. `POST` replaces the existing configuration. The scheduler runs daily at 6:30 AM and creates a DRAFT payroll run if the day matches `dayOfMonth`. Posting is always manual -- it signifies actual payment.

### Delete Schedule

```http
DELETE /api/payroll/schedule
```

Response: `204 No Content`.

---

Next: [Tax Export](06-tax-export.md)

## Cancel

```
POST /api/payroll/{id}/cancel
{"reason": "Periode dihitung ulang"}
```

Allowed when the run is not POSTED or CANCELLED; benefit-in-kind recipients assigned to the run are released.
`reason` is required (max 500 characters). A POSTED or CANCELLED run returns 409 with
`Payroll tidak dapat dibatalkan karena status: <STATUS>`.

## Exports

Same files as the web UI, returned as attachments.

| Endpoint | Content type | File name |
|----------|--------------|-----------|
| `GET /api/payroll/{id}/export/summary/{pdf,excel}` | `application/pdf` / xlsx | `rekap-gaji-<period>.pdf` / `.xlsx` |
| `GET /api/payroll/{id}/export/pph21/{pdf,excel}` | `application/pdf` / xlsx | `pph21-<period>.pdf` / `.xlsx` |
| `GET /api/payroll/{id}/export/bpjs/{pdf,excel}` | `application/pdf` / xlsx | `bpjs-<period>.pdf` / `.xlsx` |
| `GET /api/payroll/{id}/payslip/{employeeId}/pdf` | `application/pdf` | `slip-gaji-<employeeId>-<period>.pdf` |
| `GET /api/payroll/employees/{id}/1721-a1/pdf?year=YYYY` | `application/pdf` | `1721-A1-<employeeId>-<year>.pdf` |

Unknown report or format: 400. Unknown run, employee not in the run, or no POSTED payroll in the year: 404.
