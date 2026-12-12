package com.artivisi.accountingfinance.enums;

/** What a decision request is about. TAX_CHECK_LINE is keyed by subjectRef YYYY-MM/LINE_CODE, the others by subjectId. */
public enum DecisionSubjectType {
    TRANSACTION("Transaksi"),
    ACCOUNT("Akun"),
    TAX_CHECK_LINE("Baris pemeriksaan pajak bulanan"),
    FISCAL_ADJUSTMENT("Koreksi fiskal"),
    TAX_FILING("Pelaporan pajak");

    private final String indonesianName;

    DecisionSubjectType(String indonesianName) {
        this.indonesianName = indonesianName;
    }

    public String getIndonesianName() {
        return indonesianName;
    }
}
