package com.artivisi.accountingfinance.enums;

/** One entry in the append-only history of a decision request. */
public enum DecisionEventType {
    CREATED("Dibuat"),
    ANSWERED("Dijawab"),
    DRAFT_CREATED("Draft jurnal dibuat"),
    EXECUTED("Dilaksanakan"),
    CHALLENGED("Jawaban dipertanyakan"),
    REVISED("Opsi direvisi"),
    COMMENT("Komentar"),
    RESULT_LINKED("Transaksi hasil ditautkan"),
    WITHDRAWN("Ditarik");

    private final String indonesianName;

    DecisionEventType(String indonesianName) {
        this.indonesianName = indonesianName;
    }

    public String getIndonesianName() {
        return indonesianName;
    }
}
