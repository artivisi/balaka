package com.artivisi.accountingfinance.service;

import java.util.Set;

/**
 * Journal templates the application posts through. They are found by name: template ids differ per
 * database because the seed packs are imported, not migrated. A template listed here cannot be renamed,
 * deactivated or deleted ({@link JournalTemplateService}).
 */
public final class RequiredTemplates {

    public static final String MANUAL_ENTRY = "Jurnal Manual";
    public static final String DEPRECIATION = "Penyusutan Aset";
    public static final String YEAR_CLOSING = "Jurnal Penutup Tahun";
    public static final String PAYROLL = "Post Gaji Bulanan";
    public static final String INVOICE_RECEIPT = "Terima Pelunasan Piutang";
    public static final String ASSET_SALE = "Pelepasan Aset Tetap";
    public static final String ASSET_WRITE_OFF = "Penghapusan Aset Tetap";
    public static final String INVENTORY_PURCHASE = "Pembelian Persediaan";
    public static final String INVENTORY_SALE = "Penjualan Persediaan";
    public static final String INVENTORY_ADJUSTMENT_IN = "Penyesuaian Persediaan Masuk";
    public static final String INVENTORY_ADJUSTMENT_OUT = "Penyesuaian Persediaan Keluar";
    public static final String CUSTOMER_WITHHOLDING = "Pemotongan PPh 23 oleh Pelanggan";
    public static final String WITHHOLDING_PAYMENT = "Pembayaran dengan Pemotongan PPh";
    public static final String WITHHOLDING_DEPOSIT = "Setor PPh Dipotong";

    public static final Set<String> NAMES = Set.of(MANUAL_ENTRY, DEPRECIATION, YEAR_CLOSING, PAYROLL,
            INVOICE_RECEIPT, ASSET_SALE, ASSET_WRITE_OFF, INVENTORY_PURCHASE, INVENTORY_SALE,
            INVENTORY_ADJUSTMENT_IN, INVENTORY_ADJUSTMENT_OUT, CUSTOMER_WITHHOLDING, WITHHOLDING_PAYMENT,
            WITHHOLDING_DEPOSIT);

    private RequiredTemplates() {
    }
}
