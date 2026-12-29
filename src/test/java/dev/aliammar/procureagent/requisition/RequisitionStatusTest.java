package dev.aliammar.procureagent.requisition;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class RequisitionStatusTest {
    @Test void followsReviewPath() {
        assertEquals(RequisitionStatus.SUBMITTED,
                RequisitionStatus.DRAFT.transitionTo(RequisitionStatus.SUBMITTED));
        assertEquals(RequisitionStatus.ORDERED,
                RequisitionStatus.APPROVED.transitionTo(RequisitionStatus.ORDERED));
    }

    @Test void rejectedCannotBeOrdered() {
        assertThrows(IllegalStateException.class, () ->
                RequisitionStatus.REJECTED.transitionTo(RequisitionStatus.ORDERED));
    }

    @Test void cancelledCannotResume() {
        assertThrows(IllegalStateException.class, () ->
                RequisitionStatus.CANCELLED.transitionTo(RequisitionStatus.SUBMITTED));
    }
}
