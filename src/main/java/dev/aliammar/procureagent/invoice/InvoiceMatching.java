package dev.aliammar.procureagent.invoice;

import java.math.BigDecimal;
import java.util.Objects;

/** Deterministic quantity and unit-price checks for an invoice line. */
public final class InvoiceMatching {
    private InvoiceMatching() { }

    public static boolean matches(BigDecimal ordered, BigDecimal accepted, BigDecimal alreadyInvoiced,
                                  BigDecimal quantity, BigDecimal orderPrice, BigDecimal invoicePrice) {
        Objects.requireNonNull(ordered);
        Objects.requireNonNull(accepted);
        Objects.requireNonNull(alreadyInvoiced);
        Objects.requireNonNull(quantity);
        Objects.requireNonNull(orderPrice);
        Objects.requireNonNull(invoicePrice);
        if (ordered.signum() <= 0 || accepted.signum() < 0 || alreadyInvoiced.signum() < 0 ||
                quantity.signum() <= 0 || orderPrice.signum() < 0 || invoicePrice.signum() < 0) {
            throw new IllegalArgumentException("Invalid invoice matching values");
        }
        BigDecimal totalInvoiced = alreadyInvoiced.add(quantity);
        return totalInvoiced.compareTo(ordered) <= 0 && totalInvoiced.compareTo(accepted) <= 0 &&
                orderPrice.compareTo(invoicePrice) == 0;
    }
}
