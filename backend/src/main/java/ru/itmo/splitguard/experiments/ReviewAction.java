package ru.itmo.splitguard.experiments;

enum ReviewAction {
    SUBMITTED("PM", "DRAFT", "IN_REVIEW"),
    RETURNED("ANALYST", "IN_REVIEW", "DRAFT"),
    APPROVED("ANALYST", "IN_REVIEW", "RUNNING");

    final String role;
    final String from;
    final String to;

    ReviewAction(String role, String from, String to) {
        this.role = role;
        this.from = from;
        this.to = to;
    }
}
