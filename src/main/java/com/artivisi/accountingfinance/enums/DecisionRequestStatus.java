package com.artivisi.accountingfinance.enums;

/** Status of a decision request. EXECUTED: the draft from the answer is posted, or the preparer recorded that the answer was carried out. */
public enum DecisionRequestStatus {
    OPEN("Terbuka"),
    ANSWERED("Dijawab"),
    EXECUTED("Dilaksanakan"),
    REJECTED("Ditolak konsultan"),
    REOPENED("Dibuka kembali"),
    WITHDRAWN("Ditarik");

    private final String indonesianName;

    DecisionRequestStatus(String indonesianName) {
        this.indonesianName = indonesianName;
    }

    public String getIndonesianName() {
        return indonesianName;
    }
}
