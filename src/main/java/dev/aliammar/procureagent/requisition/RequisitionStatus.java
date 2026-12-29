package dev.aliammar.procureagent.requisition;

import java.util.Map;
import java.util.Set;

/** Allowed requisition lifecycle transitions; services must also enforce actor permissions. */
public enum RequisitionStatus {
    DRAFT, SUBMITTED, UNDER_REVIEW, SOURCING, EVALUATION, PENDING_APPROVAL,
    APPROVED, REJECTED, RETURNED_FOR_REVISION, ORDERED, CANCELLED, CLOSED;

    private static final Map<RequisitionStatus, Set<RequisitionStatus>> ALLOWED = Map.ofEntries(
            Map.entry(DRAFT, Set.of(SUBMITTED, CANCELLED)),
            Map.entry(SUBMITTED, Set.of(UNDER_REVIEW, RETURNED_FOR_REVISION, CANCELLED)),
            Map.entry(UNDER_REVIEW, Set.of(SOURCING, RETURNED_FOR_REVISION, REJECTED, CANCELLED)),
            Map.entry(SOURCING, Set.of(EVALUATION, RETURNED_FOR_REVISION, CANCELLED)),
            Map.entry(EVALUATION, Set.of(PENDING_APPROVAL, RETURNED_FOR_REVISION, CANCELLED)),
            Map.entry(PENDING_APPROVAL, Set.of(APPROVED, REJECTED, RETURNED_FOR_REVISION, CANCELLED)),
            Map.entry(APPROVED, Set.of(ORDERED, CANCELLED)),
            Map.entry(REJECTED, Set.of()),
            Map.entry(RETURNED_FOR_REVISION, Set.of(SUBMITTED, CANCELLED)),
            Map.entry(ORDERED, Set.of(CLOSED, CANCELLED)),
            Map.entry(CANCELLED, Set.of()),
            Map.entry(CLOSED, Set.of())
    );

    public RequisitionStatus transitionTo(RequisitionStatus next) {
        if (next == null || !ALLOWED.get(this).contains(next))
            throw new IllegalStateException("Transition from " + this + " to " + next + " is not allowed");
        return next;
    }
}
