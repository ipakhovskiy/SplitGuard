package ru.itmo.splitguard.experiments;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

public record ExperimentCard(@JsonUnwrapped ExperimentPlan plan, List<ReviewEntry> reviewHistory) {
    public record ReviewEntry(long id, String action, String actor, Instant actedAt, String comment) {}
}
