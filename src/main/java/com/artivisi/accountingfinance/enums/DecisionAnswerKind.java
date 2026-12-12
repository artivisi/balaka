package com.artivisi.accountingfinance.enums;

/** How a decision request was answered. */
public enum DecisionAnswerKind {
    OPTION("Memilih opsi"),
    VALUE("Mengisi nilai"),
    ACCEPT("Menerima usulan"),
    CORRECTION("Mengoreksi usulan"),
    TEXT("Jawaban teks"),
    REJECT("Menolak");

    private final String indonesianName;

    DecisionAnswerKind(String indonesianName) {
        this.indonesianName = indonesianName;
    }

    public String getIndonesianName() {
        return indonesianName;
    }
}
