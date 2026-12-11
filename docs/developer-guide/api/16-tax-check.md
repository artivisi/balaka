# Monthly Tax Check API

Per masa, the ledger against the figures reported on the SPT Masa (filing register `reportedLines`) and the lists exported from Coretax (issue #67).

| Endpoint | Scope (permission) |
|----------|--------------------|
| `PUT /api/tax-reference/{type}?period=YYYY-MM` | `tax-filings:write` (`TAX_CALENDAR_MANAGE`) |
| `GET /api/tax-reference/{type}?period=YYYY-MM` | `tax-filings:read` (`TAX_CALENDAR_VIEW`) |
| `GET /api/close-checks/tax-filings?period=YYYY-MM` or `?year=YYYY` | `close-checks:read` (`FISCAL_PERIOD_VIEW`) |
| `PUT /api/close-checks/tax-filings/{line}/explanation?period=YYYY-MM` | `tax-filings:write` |

No new scope. Web page: Laporan → Pemeriksaan Pajak Bulanan (`/reports/tax-check`), `TAX_REPORT_VIEW`; explanations need `TAX_CALENDAR_MANAGE`.

## Reported SPT Lines

`POST`/`PUT /api/tax-filings` take `reportedLines`, a map of line key to amount. Keys per `taxType`; an unknown key returns `400` with the valid keys. `PUT` replaces all lines; omitted or null means no lines. The response carries `reportedLines`.

| `taxType` | Keys |
|-----------|------|
| `PPN` | `dppFp01`, `dppFp02`, `dppFp03`, `dppFp04`, `dppFp07`, `dppFp08`, `dppEksporJasa`, `dppTidakDipungut`, `ppnKeluaran`, `ppnDipungutPemungut`, `ppnMasukanDikreditkan`, `ppnKompensasiMasaSebelumnya`, `lebihBayarDikompensasikan` |
| `PPH21` | `brutoPegawai`, `pph21Pegawai`, `brutoBukanPegawai`, `pph21BukanPegawai`, `pph26` |
| `PPH23_UNIFIKASI` | `dppPph23`, `pph23`, `dppPph4a2`, `pph4a2` |
| `PPH25` | `angsuran` |

`PPH25` is a monthly `taxType` (`period` `YYYY-MM`) recording the installment due for the masa.

## Coretax Lists

`type`: `faktur-keluaran`, `faktur-masukan`, `bupot-diterima`, `buku-besar`. A `PUT` replaces the type's rows for the masa.

```json
PUT /api/tax-reference/faktur-keluaran?period=2026-03
{
  "source": "coretax",
  "exportedAt": "2026-04-25T10:00:00",
  "documentId": null,
  "rows": [
    {"nomorFaktur": "010.000-26.00000001", "tanggalFaktur": "2026-03-10", "kodeTransaksi": "01",
     "dpp": 10000000, "ppn": 1100000, "status": "APPROVED", "referensi": "INV-2026-031",
     "raw": {"...": "row as exported"}}
  ]
}
```

| Type | Required fields | Date field |
|------|-----------------|------------|
| `faktur-keluaran`, `faktur-masukan` | `nomorFaktur`, `tanggalFaktur`, `kodeTransaksi`, `dpp`, `ppn`, `status` (`referensi`, `dppNilaiLain`, `ppnbm` optional) | `tanggalFaktur` |
| `bupot-diterima` | `nomorBupot`, `tanggalBupot`, `npwpPemotong`, `jenisPajak`, `dpp`, `pph`, `status` (`referensiJenis`, `referensiNomor`, `referensiTanggal`, `tarif`, `masaPajak` optional) | `masaPajak` (`YYYY-MM`) when present, else `tanggalBupot` |
| `buku-besar` | `transactionDate`, `accountingTypeCode`, `amount` (credit +, debit −), `periodCode` (`MMMMYYYY`: start month, end month, year), `revenueCode` (KAP), `paymentCode` (KJS) | `transactionDate` |

- The date field must fall in `period`; otherwise `400` naming the row. A `bupot-diterima` row with `masaPajak` must have `masaPajak` = `period` instead; its `tanggalBupot` may be later (a bupot issued after its masa). Send `masaPajak` from Coretax `TaxPeriodCode` and group the `PUT`s by it. A `buku-besar` masa is the month of `TransactionDate`, not of `PeriodCode`.
- `rows: []` records that Coretax holds nothing for the masa, distinct from not imported.
- `raw` is stored as sent and returned by `GET`; the other fields are stored as `data`.
- Faktur rows whose `status` contains cancel/batal/amend/ganti/reject/tolak are ignored by the check. Bupot rows: `status` containing cancel/batal/reject/tolak/amended/diganti is ignored; then one row counts per `nomorBupot` + `npwpPemotong`: `AMENDMENT` (pembetulan) wins over the `NORMAL` row it replaces, and identical duplicates count once. `buku-besar` rows with `isCancelled: true` are ignored.
- Original file: send `multipart/form-data` with part `data` (the JSON above, `application/json`) and part `file`, or pass `documentId` of an uploaded document. Not both. File types: `app.tax-reference.allowed-types` (CSV, XLSX, XLS, JSON, PDF). `fileSha256` is recorded.

Response: `type`, `period`, `rowCount`, `replacedRowCount`, `importedAt`, `documentId`, `fileSha256`. `GET` returns the import with `source`, `exportedAt`, `importedBy` and `rows[]` (`rowNo`, `data`, `raw`); `404` when nothing is imported.

## Check

`GET /api/close-checks/tax-filings?period=2026-03` returns `tolerance`, `openCount` and `periods[]` (`period`, `openCount`, `lines[]`). `?year=` returns twelve periods. Both or neither: `400`.

Each line: `code`, `label`, `status`, `bookAmount`, `reportedAmount`, `djpAmount`, `difference`, `basis` (how the figures were taken), `explanation`, `open`, `items[]` (`invoiceNumber`, `documentNumber`, `bookAmount`, `djpAmount`, `difference`, `note`).

| Status | Meaning |
|--------|---------|
| `MATCHED` | All compared figures within `app.tax-check.tolerance` |
| `DIFFERENCE` | A compared figure differs, or an item is unmatched |
| `NOT_FILED` | No filing of the masa with status other than `NOT_FILED` (latest pembetulan used) |
| `NOT_IMPORTED` | Coretax list missing for the masa |
| `NOT_CONFIGURED` | Account or template missing; `basis` names it |

`difference` is reported − book when both exist, otherwise DJP − book. A line is `open` when not `MATCHED` and without explanation.

| Code | Book | Reported | DJP |
|------|------|----------|-----|
| `PPN_DPP` | Posted revenue of the masa (as Sales Tax Chain) | Sum of DPP lines incl. `dppEksporJasa`, `dppTidakDipungut` | `dpp` of valid faktur keluaran, compared with reported DPP codes 01-08 |
| `PPN_FP03` | Harga jual of code-03 fakturs in Balaka dated in the masa: posted revenue of the faktur's transaction (the faktur detail holds DPP nilai lain, 11/12). A transaction with more than one code-03 faktur gives no per-faktur amount | `dppFp03` (harga jual) | `dpp` (harga jual) of code-03 faktur keluaran; items matched by faktur number, `referensi` shown for unmatched DJP rows |
| `PPN_PAYABLE` | Credits to the output tax account − debits to the input tax account | `ppnKeluaran` − `ppnMasukanDikreditkan`, else `kurangBayar` − `lebihBayar` | −(TaxReturn rows, KAP 411211) of the masa in `buku-besar`; payments KAP 411211 KJS 100 must cover `kurangBayar` |
| `PPH21` | Credits to the payroll template's `pph21` liability − debits from payroll journals | `pph21Pegawai` + `pph21BukanPegawai` | −(TaxReturn rows, KAP 411121) |
| `PPH23_CREDIT` | Debits to "Kredit Pajak PPh 23" | — | `pph` of PPh 23 bupot received; per bupot the invoice is found by `referensiNomor`, else by NPWP pemotong + DPP among invoices, else among posted revenue transactions whose tax detail (PPN keluaran or PPh 23) has the same counterparty NPWP and whose revenue equals the DPP; NPWP compared as 16 digits (a 15-digit NPWP gets a leading 0); each transaction backs at most one bupot of the masa; expected PPh = 2% of the matched amount. A bupot counts in its import masa (`masaPajak`, else the `tanggalBupot` month); each item `note` ends with `Masa dari masaPajak YYYY-MM` or `Masa dari tanggalBupot YYYY-MM-DD (masaPajak kosong)` |
| `PPH25` | Debits to accounts with `selfTestRole` `PREPAID_PPH25` | `angsuran` of the `PPH25` filing | Payments KAP 411126 KJS 100 of the masa; an installment with no payment is `DIFFERENCE` |
| `PPH4A2_SEWA` | 10% of rent of land/buildings paid or accrued in the masa: transactions debiting an account with `selfTestRole` `RENT_PPH42` (expense) or `PREPAID_RENT_PPH42` (asset, rent paid in advance) whose credits are all on cash/bank or liability accounts. The amortisation of prepaid rent (credit to the prepaid asset) and opening balances (credit to equity) are skipped. A reclass in the masa (net credit to the role accounts, no cash/bank or liability on the debit side) reduces the base and is listed as an item with negative expected PPh. Status compares masa totals: the sum of withheld amounts against book. Items per transaction: expected PPh, PPh withheld (credits to "Hutang PPh 4(2)"), counterparty from the PPh 4(2) tax detail or the description | `pph4a2` of the `PPH23_UNIFIKASI` filing; a filing without the key counts as 0 | Payments KAP 411128 KJS 403 of the masa; rent with no withholding and no setoran is `DIFFERENCE` |

`buku-besar` lines read the rows whose `periodCode` is exactly the masa from every import of that month onwards, and stay `NOT_IMPORTED` until a month after the masa is imported: DJP books the return and the setoran in later months.

`PUT /api/close-checks/tax-filings/{code}/explanation?period=` with `{"explanation": "..."}` stores one explanation per masa and line; empty removes it. Status is unchanged.

## Configuration

| Property | Meaning |
|----------|---------|
| `app.tax-check.tolerance` | Largest difference, in rupiah, still counted as matched. Required; negative fails startup |
| `app.tax-reference.allowed-types` | Content types accepted for the original export file. Required |

Schema: V027 (`tax_filing_lines`, `tax_reference_imports`, `tax_reference_rows`, `tax_check_explanations`, `PPH25` filing type, `PREPAID_PPH25` account role); V028 (`PREPAID_RENT_PPH42` account role).
