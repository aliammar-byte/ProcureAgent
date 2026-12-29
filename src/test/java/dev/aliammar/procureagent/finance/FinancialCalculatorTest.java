package dev.aliammar.procureagent.finance;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.List;
import org.junit.jupiter.api.Test;

class FinancialCalculatorTest {
    private static BigDecimal d(String value) { return new BigDecimal(value); }
    private static final Currency USD = Currency.getInstance("USD");

    @Test void discountsAndMixedTaxes() {
        var totals = FinancialCalculator.calculate(USD, List.of(
                new FinancialCalculator.Line(d("2"), d("10"), d("0.10"), d("0.10"), false),
                new FinancialCalculator.Line(d("1"), d("5"), d("0"), d("0"), false)), d("0"), d("2"));
        assertEquals(d("23.00"), totals.netSubtotal());
        assertEquals(d("1.80"), totals.taxTotal());
        assertEquals(d("26.80"), totals.grandTotal());
    }

    @Test void inclusiveTaxAndFractionalQuantity() {
        var totals = FinancialCalculator.calculate(USD, List.of(
                new FinancialCalculator.Line(d("0.5"), d("22"), d("0"), d("0.10"), true)), d("0"), d("0"));
        assertEquals(d("10.00"), totals.netSubtotal());
        assertEquals(d("1.00"), totals.taxTotal());
    }

    @Test void rejectsInvalidAmounts() {
        assertThrows(IllegalArgumentException.class, () -> FinancialCalculator.calculate(USD,
                List.of(new FinancialCalculator.Line(d("0"), d("1"), d("0"), d("0"), false)), d("0"), d("0")));
        assertThrows(IllegalArgumentException.class, () -> FinancialCalculator.calculate(USD,
                List.of(new FinancialCalculator.Line(d("1"), d("1"), d("1.01"), d("0"), false)), d("0"), d("0")));
    }
}
