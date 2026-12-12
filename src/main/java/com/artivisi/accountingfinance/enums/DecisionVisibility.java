package com.artivisi.accountingfinance.enums;

/** CONSULTANT: the consultant sees and answers the request. INTERNAL: owner side only; answered by a user with DECISION_MANAGE. */
public enum DecisionVisibility {
    CONSULTANT("Konsultan"),
    INTERNAL("Internal");

    private final String indonesianName;

    DecisionVisibility(String indonesianName) {
        this.indonesianName = indonesianName;
    }

    public String getIndonesianName() {
        return indonesianName;
    }
}
