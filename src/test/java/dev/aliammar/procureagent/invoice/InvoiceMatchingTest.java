package dev.aliammar.procureagent.invoice;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class InvoiceMatchingTest {
    private static BigDecimal d(String value) { return new BigDecimal(value); }

    @Test void acceptsPartialInvoiceWithinAcceptedQuantity() {
        assertTrue(InvoiceMatching.matches(d("10"), d("6"), d("2"), d("4"), d("9.99"), d("9.99")));
    }

    @Test void rejectsQuantitiesBeyondAcceptedGoodsOrOrder() {
        assertFalse(InvoiceMatching.matches(d("10"), d("6"), d("2"), d("4.01"), d("10"), d("10")));
        assertFalse(InvoiceMatching.matches(d("5"), d("7"), d("1"), d("5"), d("10"), d("10")));
    }

    @Test void rejectsPriceMismatchAndInvalidInputs() {
        assertFalse(InvoiceMatching.matches(d("10"), d("6"), d("0"), d("1"), d("10"), d("10.01")));
        assertThrows(IllegalArgumentException.class, () ->
                InvoiceMatching.matches(d("10"), d("6"), d("0"), d("0"), d("10"), d("10")));
    }
}
