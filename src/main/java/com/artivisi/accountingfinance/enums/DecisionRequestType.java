package com.artivisi.accountingfinance.enums;

/** Type of a consultant decision request (issue #69) and the answer it takes. */
public enum DecisionRequestType {
    JOURNAL_OPTIONS("Pilihan jurnal"),
    PROPOSAL_REVIEW("Tinjau usulan"),
    VALUE_CHOICE("Pilihan nilai"),
    FREE_TEXT("Pertanyaan terbuka");

    private final String indonesianName;

    DecisionRequestType(String indonesianName) {
        this.indonesianName = indonesianName;
    }

    public String getIndonesianName() {
        return indonesianName;
    }
}
