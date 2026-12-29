package dev.aliammar.procureagent.finance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.List;
import java.util.Objects;

/** Calculates authoritative totals from validated commercial inputs. */
public final class FinancialCalculator {
    private FinancialCalculator() { }

    public record Line(BigDecimal quantity, BigDecimal unitPrice, BigDecimal discountRate,
                       BigDecimal taxRate, boolean taxInclusive) { }
    public record Totals(BigDecimal netSubtotal, BigDecimal taxTotal, BigDecimal shipping,
                         BigDecimal grandTotal) { }

    public static Totals calculate(Currency currency, List<Line> lines,
                                   BigDecimal orderDiscountRate, BigDecimal shipping) {
        Objects.requireNonNull(currency);
        Objects.requireNonNull(lines);
        if (lines.isEmpty()) throw new IllegalArgumentException("At least one line is required");
        validateRate(orderDiscountRate);
        requireNonnegative(shipping, "shipping");
        int scale = currency.getDefaultFractionDigits();
        if (scale < 0) throw new IllegalArgumentException("Unsupported currency precision");
        BigDecimal net = BigDecimal.ZERO;
        BigDecimal tax = BigDecimal.ZERO;
        for (Line line : lines) {
            Objects.requireNonNull(line);
            if (line.quantity() == null || line.quantity().signum() <= 0)
                throw new IllegalArgumentException("Quantity must be positive");
            requireNonnegative(line.unitPrice(), "unit price");
            validateRate(line.discountRate());
            validateRate(line.taxRate());
            BigDecimal gross = line.quantity().multiply(line.unitPrice())
                    .multiply(BigDecimal.ONE.subtract(line.discountRate()))
                    .multiply(BigDecimal.ONE.subtract(orderDiscountRate));
            BigDecimal lineNet = line.taxInclusive()
                    ? gross.divide(BigDecimal.ONE.add(line.taxRate()), scale, RoundingMode.HALF_EVEN)
                    : gross.setScale(scale, RoundingMode.HALF_EVEN);
            BigDecimal lineTax = line.taxInclusive()
                    ? gross.subtract(lineNet).setScale(scale, RoundingMode.HALF_EVEN)
                    : lineNet.multiply(line.taxRate()).setScale(scale, RoundingMode.HALF_EVEN);
            net = net.add(lineNet);
            tax = tax.add(lineTax);
        }
        BigDecimal roundedShipping = shipping.setScale(scale, RoundingMode.HALF_EVEN);
        return new Totals(net, tax, roundedShipping, net.add(tax).add(roundedShipping));
    }

    private static void validateRate(BigDecimal rate) {
        if (rate == null || rate.signum() < 0 || rate.compareTo(BigDecimal.ONE) > 0)
            throw new IllegalArgumentException("Rate must be between 0 and 1");
    }

    private static void requireNonnegative(BigDecimal value, String label) {
        if (value == null || value.signum() < 0)
            throw new IllegalArgumentException(label + " must be nonnegative");
    }
}
