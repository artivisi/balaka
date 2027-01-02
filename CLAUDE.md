# Claude Instructions

## Project Overview

Indonesian accounting application for small businesses. Spring Boot 4.2 + Thymeleaf + PostgreSQL. Licensed under Apache License 2.0.

## Current Status

- **Phase 0:** ✅ Complete (project setup, auth, CI/CD)
- **Phase 1:** ✅ Complete (Core Accounting MVP)
- **Phase 2:** ✅ Complete (Tax Compliance + Cash Flow)
- **Phase 3:** ✅ Complete (Payroll + RBAC + Employee Self-Service)
- **Phase 4:** ✅ Complete (Fixed Assets)
- **Phase 5:** ✅ Complete (Inventory & Production)
  - 5.1 Product Master: ✅ Complete
  - 5.2 Inventory Transactions: ✅ Complete
  - 5.3 Inventory Reports: ✅ Complete
  - 5.4 Simple Production (BOM): ✅ Complete
  - 5.5 Integration with Sales: ✅ Complete
- **Phase 6:** ✅ Complete (Security Hardening)
- **Phase 7:** ✅ Complete (API Foundation — OAuth 2.0 device auth, 7 API controllers, pagination, device token management UI)
- **Phase 8:** ✅ Complete (Bank Reconciliation)
- **Phase 9:** ✅ Complete (Analytics & Insights — 9.2 Smart Alerts ✅, 9.3 Transaction Tags ✅)
- **AI Analysis Reports:** ✅ Complete (structured report publishing with per-industry KPIs)
- **Phase 10:** ✅ Complete (Invoice & Bill Management — invoices, vendor bills, bill API, payment tracking, aging reports, customer/vendor statements)
- **Phase 11:** ✅ Complete (Recurring Transactions — templates, scheduling, auto-posting)
- **Phase 12:** ✅ Complete (Tax Data Management — 12.1 PPN formula fix, 12.2 tax detail entry UI, 12.3 tax detail & document API, 12.4 auto-populate tax details, 12.5 client management UI, 12.6 fiscal period management, 12.7 tax report enhancements, 12.8 tax deadline updates, 12.9 retrofit 2025 data, 12.10 tax export API, 12.11 PPN docs update)
- **Phase 13:** ✅ Complete (OpenAPI Migration — springdoc-openapi 3.0.1, 11 @Tag controllers, x- extensions, Swagger UI)
- **Phase 14:** ✅ Complete (Fiscal Adjustments API)
- **Phase 15:** ✅ Complete (Payroll API + PPh 21)
- **Bug Fixes:** ✅ Complete (BUG-001 PPN rounding, BUG-002 PUT broken DRAFTs, BUG-003 PUT overrides 409, BUG-004 empty journalEntries)
- **Phase 16:** ✅ Complete (User Manual Revamp — AI-Operated Lifecycle)
- **Phase 17:** ✅ Complete (SPT Tahunan Badan Data Export — L1 rekonsiliasi fiskal, L4 penghasilan final, L9 penyusutan DJP format, transkrip 8A, e-Bupot PPh 21 annual, fiscal loss carryforward, SPT checklist dashboard)
- **Phase 18:** ✅ Complete (PPh 21 TER Method — PMK 168/2023, TerCategory enum, monthly TER Jan–Nov, December reconciliation, web calculator)
- **Phase 19:** ✅ Complete (Scheduled Payroll — automated monthly payroll run creation, CRUD API, daily scheduler with startup catch-up)
- **Phase 20:** ✅ Complete (Free-Form Journal Entry API — `POST /api/transactions/journal-entry`, arbitrary debit/credit lines, no template required, for closing/adjusting/opening entries)
- **BUG-014:** ✅ Complete (Tax export excluded closing journal from P&L via `closingEntry` boolean)
- **SPT Lampiran Export:** ✅ Complete (`GET /api/tax-export/spt-tahunan/lampiran?year=`, consolidated Coretax-ready data)
- **BUG-016/017/018:** ✅ Complete (Transkrip 8A asset mapping, Lampiran I pasal field, accountSlots lineOrder fallback)
- **Period Report:** ✅ Complete (`/reports/period` — fiscal period dropdown, closing-entry-excluded P&L)
- **Sidebar Reorg:** ✅ Complete (Master Data separated from Pengaturan)
- **Tax Filing (FR-001–006):** ✅ Complete (L1 non-operating expenses fix, L9 depreciation fallback, PKP rounding, excludeClosing API param, financial statements PDF, Coretax SPT export)
- **Service Auth + Retry-Safe Posting (issues #28, #29):** ✅ Complete (OAuth2 client_credentials grant — `api_clients` table, `POST /api/oauth/token`, Pengaturan → API Klien; `Idempotency-Key` header on `POST /api/transactions` with replay semantics)
- **Depreciation Fixes (issues #31, #32):** ✅ Complete (schedule-derived periodNumber + `uk_asset_period(id_fixed_asset, period_end)`; scheduler catch-up for late-registered assets; `/api/fixed-assets/depreciation` endpoints)
- **Fixed Asset API (issue #30):** ✅ Complete (`/api/fixed-assets` CRUD + `/categories`, scopes `assets:read`/`assets:write`, register via funding account → acquisition DRAFT or `purchaseTransactionId` → link existing posted journal without new draft)
- **Tax Filing Register (issue #35):** ✅ Complete (`/api/tax-filings` CRUD + document attachments, `tax_filings`/`tax_documents` tables, scopes `tax-filings:read`/`tax-filings:write`, per-masa SPT/BPE/STP/SP2DK records with STP→teguran chains, filing status surfaced on `GET /api/analysis/tax-summary`)
- **Deductibility + Benefit-in-Kind (issue #46):** ✅ Complete (`chart_of_accounts.fiscal_treatment`, reviewable `DRAFT` fiscal adjustments generated from flags, `benefit_in_kind` recipients feeding PPh 21 and 1721-A1, seed accounts 2.1.25, 2.1.40, 3.2.03, 5.8.01-04; see `docs/feature-requests-2026-11.md`)
- **Withholding (issue #43):** ✅ Complete (payee data on `Vendor`, `/withholding` + `/api/withholding`, PPh 21 bukan pegawai per masa / PPh 23 / PPh 26 drafts, deposit tracking, BP21 export, service payments without PPh detail; read API `WithholdingQueryService`; PPh 23/26 rates unverified)
- **Sales Tax Chain (issue #44):** ✅ Complete (invoice to faktur, receipt, bupot; exceptions; monthly revenue to SPT Masa PPN DPP reconciliation; `SalesTaxChainService`, `/sales-tax-chain`, `/api/sales-tax-chain`, V010)
- **Payroll single source (issue #47):** ✅ Complete (bonus/THR rows in the run, journal lines 5.8.01/5.8.02, PPh 21 refund as debit, 1721-A1 row 8c, salary-journal warnings both ways, `PayrollReconciliationService` + `/payroll/reconciliation`, alert `PAYROLL_UNPOSTED`, TER rate table corrected to the PP 58/2023 lampiran)
- **Fixed-asset register (issue #49):** ✅ Complete (brand, model, custodian, condition, photo; yearly checklist and exceptions at `/assets/verification`; disposal record with DRAFT journal and tax effect, asset DISPOSED on post; delete only for unposted registrations; `AssetRegisterQueryService` for #45 and #51). V012, test V917. Details in `docs/feature-requests-2026-11.md`
- **Evidence completeness (issue #48):** ✅ Complete (evidence rules by account/template, missing-evidence report, contract register, monthly bank statement archive with 10-year retention and alert, yearly audit pack ZIP, `/api/evidence` read API, V013)
- **Period Close Checks (issue #50):** ✅ Complete (close checklist on fiscal period and year-end pages + `/api/close-checks`, `chart_of_accounts.close_check_role`, shareholder current account statement, LIABILITY_UNMOVED alert, V014)
- **Tax Self-Test (issue #45):** ✅ Complete (`/reports/self-test` + `/api/self-test` and `/trace`, nine cross-check lines with explanations, `chart_of_accounts.self_test_role`, `self_test_explanations`, V015)
- **Tax Audit Workspace (issue #51):** ✅ Complete (`/tax-audit` year view with trace to ledger line and links to invoice/faktur/bupot/contract/bank line/filing; append-only inquiry cases with disclosure ZIP export; archive ZIP+manifest import with PostgreSQL full-text search; evidence required at posting from `company_config.evidence_required_from`; V016)
- **TOTP MFA (PR #60):** ✅ Complete (RFC 6238 second factor, required for ADMIN/OWNER by `app.mfa.required-roles`, recovery codes, admin reset, `MfaEnforcementFilter`, V021)
- **User credentials (issue #61):** ✅ Complete (`/account/password` for every role, `password_change_required` forced change after an administrator sets a password with web redirect and API 403, sessions ended via `credentials_changed_at` + `StaleSessionFilter`, device tokens revoked on every change, email reset with hashed single-use tokens via `spring-boot-starter-mail` (off by default, `app.password-reset.*`), V022)
- **Test Suite Audit 2026-09:** ✅ Complete (~80 classes rewritten to verify real behavior; web + API authorization hardening; V006/V007), released in 2026.11-RELEASE. Open-decisions backlog: moved to the private deploy repo, `review-2026-12/`. Test rules + reserved test years: `docs/developer-guide/extending/05-testing.md`
- **Production guards (PR #55):** ✅ Complete (startup fails under the `production` profile without an encryption key, with the seeded admin, or with an empty users table and setup disabled; `deploy.yml` migrates in bootstrap mode and rolls back to the previous release on a failed step)
- **Monthly tax check (issue #67):** ✅ Complete (`reportedLines` per SPT line on `/api/tax-filings`, `PPH25` filing type, Coretax lists via `/api/tax-reference/{type}` with raw rows and optional export file, `/api/close-checks/tax-filings` + `/reports/tax-check` with per-masa explanations, `PREPAID_PPH25` account role, `app.tax-check.tolerance`, V027; 2026.12.1: `PPH4A2_SEWA` line with roles `RENT_PPH42`/`PREPAID_RENT_PPH42`, FP03 on harga jual, PPh 23 bupot matched by counterparty NPWP + DPP, bupot AMENDMENT/duplicate collapse, V028)
- **Access cleanup 2026-11-20:** ✅ Complete (OpenAPI spec and Swagger UI require a Bearer token or login; EMPLOYEE lands on `/self-service/payslips` with a Layanan Mandiri menu; client/vendor search require `CLIENT_VIEW`/`VENDOR_VIEW`)
- **Import window:** ✅ Complete (upload import on `/settings/import` and `POST /api/data-import` runs only inside a window an ADMIN opens for 1-240 minutes, `data_import_windows`, `DataImportWindowService`; `DATA_IMPORT` is ADMIN only, export moved to `DATA_EXPORT` (ADMIN, OWNER); account files 28/29/31/32 refused on the API and for uploaders without `USER_EDIT`; imports, refusals and imported role grants in the security audit log; V034)
- **Decision requests (issue #69, first part):** 🔄 In progress (`/decisions` + `/api/decisions`, types JOURNAL_OPTIONS/PROPOSAL_REVIEW/VALUE_CHOICE/FREE_TEXT, role `CONSULTANT`, chosen journal option → DRAFT linked via `source_document_type=DECISION_REQUEST`, posting it → EXECUTED, subject fingerprint blocks stale answers, scopes `decisions:read`/`decisions:write`, V029; bundles, rulings, amendments, notifications pending; see `docs/developer-guide/api/17-decisions.md`)
- See `docs/06-implementation-plan.md` for full plan

## Key Files

| Purpose | Location |
|---------|----------|
| Features & Roadmap | `docs/01-features-and-roadmap.md` |
| Architecture | `docs/02-architecture.md` |
| Operations Guide | `docs/03-operations-guide.md` |
| Tax Compliance | `docs/04-tax-compliance.md` |
| Implementation Plan | `docs/06-implementation-plan.md` |
| ADRs | `docs/adr/` |
| User Manual | `docs/user-manual/*.md` (24 files, 21 sections + appendices) |
| User Manual Guidelines | `docs/user-manual-creation-guidelines.md` (section extraction rules, duplicate prevention) |
| Security Exclusions | `spotbugs-exclude.xml` (SpotBugs false positives with justifications) |
| Entities | `src/main/java/.../entity/` |
| Services | `src/main/java/.../service/` |
| Controllers | `src/main/java/.../controller/` |
| Templates | `src/main/resources/templates/` |
| Migrations (Production) | `src/main/resources/db/migration/` (V001-V018, V021-V034) |
| Test Migrations (Integration) | `src/test/resources/db/test/integration/` (V800, V900-V917) |
| Industry Seed Packs | `industry-seed/{it-service,online-seller,coffee-shop,campus}/` (loaded via DataImportService) |
| API Reference (developer) | `docs/developer-guide/api/*.md` |
| Functional Tests | `src/test/java/.../functional/` |
| Infrastructure (Pulumi) | `deploy/pulumi/` |
| Configuration (Ansible) | `deploy/ansible/` |

## Development Guidelines

1. **Feature completion criteria:** Item is only checked when verified by Playwright functional test
2. **No fallback/default values:** Throw errors instead of silently handling missing data
3. **Technical language:** No marketing speak, strictly technical documentation
4. **Test-driven:** Write functional tests for new features
5. **Migration strategy:** every migration up to V033 is applied on production; do not edit them. New schema goes in a new migration (V034 onwards). Editing an applied file fails Flyway checksum validation everywhere it already ran.
6. **Code quality:** Maintain SpotBugs 0-issue status. Any new exclusions in `spotbugs-exclude.xml` must have comprehensive justifications with mitigation details

## Running the App

```bash
# First-time setup on Ubuntu (install Playwright browsers)
./setup-ubuntu.sh

# Run all tests (unit, integration, functional, DAST)
# Requires a Docker-API container runtime for Testcontainers (PostgreSQL, ZAP)
# — see "Container Runtime" below
# IMPORTANT: Full test suite takes 60-90 minutes. NEVER run two at once.
# Use the wrapper — it holds off sleep, writes logs outside target/ (which
# `mvn clean` would delete mid-run), samples memory/engine health every 30s,
# and dumps forensics if the engine wedges. Maven args pass straight through.
./run-tests.sh                        # full suite
./run-tests.sh -Dtest=MfgBomTest      # single test
nohup ./run-tests.sh > /dev/null 2>&1 &   # background; logs land in logs/

# Artifacts: logs/test-run-<timestamp>/{test-output.log,metrics.tsv,events.log}
# If it reports the machine slept, re-run before investigating any TimeoutError.

# Run specific functional test
./mvnw test -Dtest=MfgBomTest

# Run with visible browser (debugging)
./mvnw test -Dtest=MfgBomTest -Dplaywright.headless=false -Dplaywright.slowmo=100

# Run SpotBugs security analysis
./mvnw spotbugs:check
# Results: target/spotbugsXml.xml

# Run only DAST tests (excluded from default surefire run via excludedGroups)
./mvnw test -Dtest=ZapDastTest -DexcludedGroups= -Ddast.enabled=true
# Results: target/security-reports/zap-*.html

# Run DAST in quick mode (passive scan only, ~1 min)
./mvnw test -Dtest=ZapDastTest -DexcludedGroups= -Ddast.enabled=true -Ddast.quick=true
```

## Container Runtime

Testcontainers needs a Docker-API endpoint. Linux/CI uses Docker Engine. Since 2026-11-15 this
macOS dev machine uses **OrbStack** (docker context `orbstack`; `/var/run/docker.sock` links to
`~/.orbstack/run/docker.sock`). Start it with `orb start`. Apple Container + socktainer, used
before that date, is no longer installed; `~/workspace/apple-container-notes` describes that
engine only.

**Use `./run-tests.sh`, not a bare `./mvnw test`.** It holds off sleep with `caffeinate`,
writes logs to `logs/` (which `mvn clean` cannot delete mid-run), samples memory and
engine health every 30s, and captures forensics if the engine wedges, containers collapse,
or the host suspends.

**Pre-pulling** with `./pull-test-images.sh` was required for socktainer (its pull stream
broke docker-java). On OrbStack it only warms the image cache.

**Container resources are capped** by `ContainerResourceDefaults` (registered via
`META-INF/services`): 512 MB / 2 CPUs by default, 2 GB for ZAP, 256 MB for Ryuk and the
sshd helper. The limits were introduced for socktainer, which sized every container at
1 GiB / 4 CPUs; they stay as a ceiling on worst-case over-commit.

**Ryuk is disabled for this suite** (`TESTCONTAINERS_RYUK_DISABLED=true` in
`run-tests.sh`, which reaps containers itself on exit). It twice destroyed a live session
mid-run on Apple Container, after which every remaining test failed with `Connection to
localhost:<port> refused`. Not re-tested on OrbStack; keep it disabled.

**Never let the machine sleep during a run.** `caffeinate` cannot stop clamshell sleep, so
leave the lid open and stay on AC. A run interrupted by sleep produces `TimeoutError`
failures indistinguishable from real ones; `run-tests.sh` flags it, and
`pmset -g log | grep -E "Sleep|Wake"` confirms it.

## Database

- PostgreSQL via Testcontainers (tests)
- Production migrations: V001-V018, V021-V034 (V001 security, V002 core schema, V003 feature schema, V004 seed data, V005 tax filing register, V006 API scope columns widened + new scopes for existing device tokens, V007 journal_entries.line_order, V008 fiscal treatment + benefit-in-kind, V009 withholding, V010 sales tax chain, V011 payroll bonus/THR, V012 fixed-asset register, V013 evidence completeness, V014 period close checks, V015 tax self-test, V016 tax audit workspace, V017 Coretax tax object code remap, V018 company_bank_accounts.account_number widened for encryption, V021 TOTP MFA (#60), V022 user credentials: forced change flag, credentials_changed_at, case-insensitive unique email, password_reset_tokens; V023 `chart_of_accounts.is_cash_bank` + `cash_bank_source` (#56), V024 alert events one open per rule (#65), V025 fiscal adjustment links + transaction fiscal flags (#66), V026 payroll payments (#63), V027 monthly tax check (#67), V028 `PREPAID_RENT_PPH42` self-test role (#67); V029 decision requests (#69); V030 `device_tokens.token_digest`, V031 fiscal period year range 2000-9999, V032 `payroll_schedule.base_salary` dropped, V033 JOURNAL sequence rows raised to the numbers in use; V030-V033 deployed 2026-12-25; V034 `data_import_windows`, not yet deployed; V019-V020 unused; the next migration is V035)
- **Migration caveat:** Modifying already-applied migrations requires manual schema fix on production + checksum update in `flyway_schema_history`. See `docs/03-operations-guide.md` Troubleshooting section.
- Test data:
  - Functional tests: NO migrations - all data loaded via `@TestConfiguration` initializers from industry-seed/ packs
  - Integration tests: V800, V900-V917 (preloaded data for unit/service/security tests)
- Industry seed packs: `industry-seed/{it-service,online-seller,coffee-shop,campus}/seed-data/` (COA, templates, products, BOMs, etc.)

## Architecture

```
User → Controller (MVC) → Service → Repository → PostgreSQL
         ↓
    Thymeleaf Templates (HTMX + Alpine.js)
```

**Transaction-centric design:** There are no standalone journal entries. Every `journal_entry` row is generated from a `transaction` + `journal_template`, with user-selected accounts resolved via `transaction_account_mappings` and amounts computed by the SpEL formula engine. `JournalEntryService` + `JournalBalancer` enforce double-entry. `FormulaEvaluator` evaluates SpEL using `SimpleEvaluationContext.forReadOnlyDataBinding()` — no type refs, constructors, or bean refs allowed.

**System vs user templates:** Templates with `is_system=true` (payroll, depreciation, year-end closing) are owned by internal services and must not be edited by users. User templates (revenue, expenses, transfers, etc.) are customizable.

**Single-tenant:** One company per database instance. No multi-tenancy logic in code.

**API surface:** Web controllers live in `controller/`; REST API controllers in `controller/api/` — only the `api` package is scanned by springdoc-openapi (`OpenApiConfig.packagesToScan(...)`).

## Runtime Configuration

App listens on **port 10000** (not Spring's default 8080). Default DB URL is `jdbc:postgresql://localhost:12345/accountingdb?sslmode=require`. Override via env vars:

| Env var | Purpose |
|---------|---------|
| `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` | DB connection |
| `APP_ENCRYPTION_KEY` | AES-256-GCM key for PII fields (`openssl rand -base64 32`) |
| `TELEGRAM_BOT_*` | Telegram bot integration (disabled by default) |
| `GOOGLE_APPLICATION_CREDENTIALS`, `GOOGLE_CLOUD_VISION_ENABLED` | Receipt OCR |
| `APP_DEMO_MODE` | Shows reset banner on every page |

Hibernate runs with `ddl-auto=validate` — schema is owned by Flyway, not JPA.

Frontend assets (Tailwind, Alpine) are built automatically during Maven `generate-resources` via `frontend-maven-plugin` from `src/main/frontend/`. No manual `npm install` needed.

## Current Release

**2026.12.3-RELEASE** (HTMX 2.0.11; a refused HTMX action shows the reason, B-15; schema V033 unchanged). See `docs/releases/2026.12.3-RELEASE.md`; previous: `2026.12.2-RELEASE.md` (December 2026 review, milestone 1; Spring Boot 4.2.1).

## Current Focus

Phases 0-20 and the 2026-09 test-suite audit are complete. Remaining known defects and pending decisions are tracked outside this repository, in the private deploy repo under `review-2026-12/` (milestones 1-5; commits reference item IDs such as `R-02`).

See `docs/06-implementation-plan.md` for full plan
