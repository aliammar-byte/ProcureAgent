package dev.aliammar.procureagent.invoice;

import dev.aliammar.procureagent.budget.BudgetLedgerService;
import dev.aliammar.procureagent.finance.FinancialCalculator;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InvoiceService {
    private final JdbcTemplate jdbc;
    private final BudgetLedgerService ledger;

    public InvoiceService(JdbcTemplate jdbc, BudgetLedgerService ledger) {
        this.jdbc = jdbc;
        this.ledger = ledger;
    }

    public record Line(UUID purchaseOrderLineId, BigDecimal quantity, BigDecimal unitPrice) { }
    public record Submit(String invoiceNumber, List<Line> lines) { }
    public record Credit(String creditNumber, BigDecimal amount, String reason) { }

    @Transactional
    public Map<String, Object> approve(UUID organization, UUID actor, UUID order, String key, Submit input) {
        requireFinance(organization, actor);
        if (key == null || key.length() < 8 || key.length() > 128 || input == null ||
                input.invoiceNumber() == null || input.invoiceNumber().trim().isEmpty() ||
                input.invoiceNumber().trim().length() > 120 || input.lines() == null ||
                input.lines().isEmpty() || input.lines().size() > 500) {
            throw new IllegalArgumentException("Invalid invoice");
        }
        jdbc.queryForObject("SELECT id FROM organizations WHERE id=? FOR UPDATE", UUID.class, organization);
        var prior = jdbc.queryForList("SELECT id,purchase_order_id,invoice_number FROM supplier_invoices WHERE organization_id=? AND created_by=? AND operation_key=?", organization, actor, key);
        if (!prior.isEmpty()) {
            var existing = prior.getFirst();
            UUID id = (UUID) existing.get("id");
            if (!order.equals(existing.get("purchase_order_id")) ||
                    !input.invoiceNumber().trim().equals(existing.get("invoice_number"))) {
                throw new IllegalStateException("Idempotency conflict");
            }
            var stored = jdbc.queryForList("SELECT purchase_order_line_id,quantity,unit_price FROM supplier_invoice_lines WHERE organization_id=? AND invoice_id=?", organization, id);
            if (stored.size() != input.lines().size() ||
                    input.lines().stream().filter(Objects::nonNull).map(Line::purchaseOrderLineId).distinct().count() != input.lines().size() ||
                    input.lines().stream().anyMatch(line ->
                    line == null || line.quantity() == null || line.unitPrice() == null ||
                    stored.stream().noneMatch(row -> Objects.equals(line.purchaseOrderLineId(), row.get("purchase_order_line_id")) &&
                            line.quantity().compareTo((BigDecimal) row.get("quantity")) == 0 &&
                            line.unitPrice().compareTo((BigDecimal) row.get("unit_price")) == 0))) {
                throw new IllegalStateException("Idempotency conflict");
            }
            return detail(organization, actor, order, id);
        }
        var orders = jdbc.queryForList("SELECT requisition_id,supplier_id,currency,status FROM purchase_orders WHERE organization_id=? AND id=? FOR UPDATE", organization, order);
        if (orders.isEmpty()) throw new AccessDeniedException("Order unavailable");
        var orderRow = orders.getFirst();
        if (!List.of("PARTIALLY_RECEIVED", "RECEIVED").contains(orderRow.get("status")))
            throw new IllegalStateException("Accepted receipts required");
        UUID id = UUID.randomUUID();
        var lineIds = new HashSet<UUID>();
        var calculated = new java.util.ArrayList<CalculatedLine>();
        Currency currency = Currency.getInstance((String) orderRow.get("currency"));
        BigDecimal total = BigDecimal.ZERO;
        for (Line line : input.lines()) {
            if (line == null || line.purchaseOrderLineId() == null || !lineIds.add(line.purchaseOrderLineId()) ||
                    line.quantity() == null || line.unitPrice() == null || line.quantity().scale() > 4 ||
                    line.unitPrice().scale() > 4 || line.quantity().precision() > 20 ||
                    line.unitPrice().precision() > 20) throw new IllegalArgumentException("Invalid invoice line");
            var rows = jdbc.queryForList("""
                    SELECT p.quantity,p.unit_price,p.discount_rate,p.tax_rate,p.tax_inclusive,
                      COALESCE((SELECT sum(g.accepted_quantity) FROM goods_receipt_lines g
                        WHERE g.organization_id=p.organization_id AND g.purchase_order_id=p.purchase_order_id
                        AND g.purchase_order_line_id=p.id),0) accepted,
                      COALESCE((SELECT sum(i.quantity) FROM supplier_invoice_lines i
                        WHERE i.organization_id=p.organization_id AND i.purchase_order_id=p.purchase_order_id
                        AND i.purchase_order_line_id=p.id),0) invoiced,
                      COALESCE((SELECT sum(i.line_total) FROM supplier_invoice_lines i
                        WHERE i.organization_id=p.organization_id AND i.purchase_order_id=p.purchase_order_id
                        AND i.purchase_order_line_id=p.id),0) invoiced_total
                    FROM purchase_order_lines p WHERE p.organization_id=? AND p.purchase_order_id=? AND p.id=?
                    """, organization, order, line.purchaseOrderLineId());
            if (rows.isEmpty()) throw new IllegalArgumentException("Line does not belong to order");
            var row = rows.getFirst();
            if (!InvoiceMatching.matches((BigDecimal) row.get("quantity"), (BigDecimal) row.get("accepted"),
                    (BigDecimal) row.get("invoiced"), line.quantity(), (BigDecimal) row.get("unit_price"), line.unitPrice()))
                throw new IllegalStateException("Invoice does not match order and accepted receipts");
            BigDecimal cumulativeTotal = FinancialCalculator.calculate(currency, List.of(new FinancialCalculator.Line(
                    line.quantity().add((BigDecimal) row.get("invoiced")), line.unitPrice(), (BigDecimal) row.get("discount_rate"),
                    (BigDecimal) row.get("tax_rate"), (Boolean) row.get("tax_inclusive"))),
                    BigDecimal.ZERO, BigDecimal.ZERO).grandTotal();
            BigDecimal lineTotal = cumulativeTotal.subtract((BigDecimal) row.get("invoiced_total"));
            if (lineTotal.signum() < 0) throw new IllegalStateException("Invoice totals are inconsistent");
            total = total.add(lineTotal);
            calculated.add(new CalculatedLine(line, lineTotal));
        }
        if (total.signum() <= 0) throw new IllegalArgumentException("Invoice total must be positive");
        jdbc.update("""
                INSERT INTO supplier_invoices(id,organization_id,purchase_order_id,supplier_id,invoice_number,
                  operation_key,status,currency,total,created_by) VALUES (?,?,?,?,?,?,'APPROVED',?,?,?)
                """, id, organization, order, orderRow.get("supplier_id"), input.invoiceNumber().trim(),
                key, currency.getCurrencyCode(), total, actor);
        for (CalculatedLine line : calculated) {
            jdbc.update("""
                    INSERT INTO supplier_invoice_lines(organization_id,invoice_id,purchase_order_id,
                      purchase_order_line_id,quantity,unit_price,line_total) VALUES (?,?,?,?,?,?,?)
                    """, organization, id, order, line.line().purchaseOrderLineId(),
                    line.line().quantity(), line.line().unitPrice(), line.total());
        }
        ledger.recognizeInvoice(actor, organization, (UUID) orderRow.get("requisition_id"), total, "invoice:" + id);
        jdbc.update("INSERT INTO audit_events(id,organization_id,actor_id,action,resource_type,resource_id) VALUES (?,?,?,'INVOICE_APPROVED','INVOICE',?)", UUID.randomUUID(), organization, actor, id);
        jdbc.update("""
                INSERT INTO outbox_events(id,organization_id,aggregate_type,aggregate_id,aggregate_version,
                  event_type,schema_version,payload) VALUES (?,?,'INVOICE',?,0,'InvoiceApproved',1,
                  jsonb_build_object('invoiceId',?::text,'purchaseOrderId',?::text))
                """, UUID.randomUUID(), organization, id, id.toString(), order.toString());
        return detail(organization, actor, order, id);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(UUID organization, UUID actor, UUID order, UUID id) {
        requireFinance(organization, actor);
        var rows = jdbc.queryForList("SELECT id,purchase_order_id,supplier_id,invoice_number,status,currency,total,total::text AS total_exact FROM supplier_invoices WHERE organization_id=? AND purchase_order_id=? AND id=?", organization, order, id);
        if (rows.isEmpty()) throw new AccessDeniedException("Invoice unavailable");
        var result = new java.util.LinkedHashMap<>(rows.getFirst());
        result.put("lines", jdbc.queryForList("SELECT purchase_order_line_id,quantity,unit_price,line_total FROM supplier_invoice_lines WHERE organization_id=? AND invoice_id=? ORDER BY purchase_order_line_id", organization, id));
        result.put("credits", jdbc.queryForList("SELECT id,credit_number,amount::text AS amount,reason,created_at FROM invoice_credit_notes WHERE organization_id=? AND invoice_id=? ORDER BY created_at,id", organization, id));
        return result;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(UUID organization, UUID actor, UUID order) {
        requireFinance(organization, actor);
        return jdbc.queryForList("""
                SELECT id,invoice_number,status,currency,total::text AS total,created_at FROM supplier_invoices
                WHERE organization_id=? AND purchase_order_id=? ORDER BY created_at DESC,id DESC LIMIT 200
                """, organization, order);
    }

    @Transactional
    public Map<String, Object> credit(UUID organization, UUID actor, UUID order, UUID invoice,
                                      String key, Credit input) {
        requireFinance(organization, actor);
        if (key == null || key.length() < 8 || key.length() > 128 || input == null ||
                input.creditNumber() == null || input.creditNumber().isBlank() ||
                input.creditNumber().trim().length() > 120 || input.reason() == null ||
                input.reason().isBlank() || input.reason().trim().length() > 4000 ||
                input.amount() == null || input.amount().signum() <= 0 ||
                input.amount().scale() > 4 || input.amount().precision() > 20) {
            throw new IllegalArgumentException("Invalid credit note");
        }
        jdbc.queryForObject("SELECT id FROM organizations WHERE id=? FOR UPDATE", UUID.class, organization);
        var previous = jdbc.queryForList("""
                SELECT id,purchase_order_id,invoice_id,credit_number,amount,reason
                FROM invoice_credit_notes WHERE organization_id=? AND created_by=? AND operation_key=?
                """, organization, actor, key);
        if (!previous.isEmpty()) {
            var row = previous.getFirst();
            if (!order.equals(row.get("purchase_order_id")) || !invoice.equals(row.get("invoice_id")) ||
                    !input.creditNumber().trim().equals(row.get("credit_number")) ||
                    input.amount().compareTo((BigDecimal) row.get("amount")) != 0 ||
                    !input.reason().trim().equals(row.get("reason"))) {
                throw new IllegalStateException("Idempotency conflict");
            }
            return row;
        }
        var invoices = jdbc.queryForList("""
                SELECT i.total,i.currency,p.requisition_id FROM supplier_invoices i
                JOIN purchase_orders p ON p.organization_id=i.organization_id AND p.id=i.purchase_order_id
                WHERE i.organization_id=? AND i.purchase_order_id=? AND i.id=? AND i.status='APPROVED'
                FOR UPDATE OF i,p
                """, organization, order, invoice);
        if (invoices.isEmpty()) throw new AccessDeniedException("Invoice unavailable");
        int minorUnits = Currency.getInstance((String) invoices.getFirst().get("currency")).getDefaultFractionDigits();
        try {
            if (minorUnits < 0) throw new IllegalArgumentException("Unsupported currency precision");
            input.amount().setScale(minorUnits, java.math.RoundingMode.UNNECESSARY);
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("Credit exceeds currency precision", exception);
        }
        BigDecimal credited = jdbc.queryForObject("""
                SELECT COALESCE(sum(amount),0) FROM invoice_credit_notes
                WHERE organization_id=? AND invoice_id=?
                """, BigDecimal.class, organization, invoice);
        if (credited.add(input.amount()).compareTo((BigDecimal) invoices.getFirst().get("total")) > 0)
            throw new IllegalStateException("Credit exceeds invoice balance");
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO invoice_credit_notes(id,organization_id,purchase_order_id,invoice_id,credit_number,
                    amount,reason,operation_key,created_by) VALUES (?,?,?,?,?,?,?,?,?)
                """, id, organization, order, invoice, input.creditNumber().trim(), input.amount(),
                input.reason().trim(), key, actor);
        ledger.creditInvoice(actor, organization, (UUID) invoices.getFirst().get("requisition_id"),
                input.amount(), "credit:" + id);
        jdbc.update("INSERT INTO audit_events(id,organization_id,actor_id,action,resource_type,resource_id) VALUES (?,?,?,'CREDIT_NOTE_RECORDED','CREDIT_NOTE',?)", UUID.randomUUID(), organization, actor, id);
        jdbc.update("""
                INSERT INTO outbox_events(id,organization_id,aggregate_type,aggregate_id,aggregate_version,
                    event_type,schema_version,payload) VALUES (?,?,'CREDIT_NOTE',?,0,'CreditNoteRecorded',1,
                    jsonb_build_object('creditNoteId',?::text,'invoiceId',?::text))
                """, UUID.randomUUID(), organization, id, id.toString(), invoice.toString());
        return jdbc.queryForMap("""
                SELECT id,purchase_order_id,invoice_id,credit_number,amount,reason
                FROM invoice_credit_notes WHERE organization_id=? AND id=?
                """, organization, id);
    }

    private void requireFinance(UUID organization, UUID actor) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM memberships WHERE organization_id=? AND user_id=? AND active AND role IN ('OWNER','FINANCE_OFFICER'))", Boolean.class, organization, actor)))
            throw new AccessDeniedException("Finance role required");
    }

    private record CalculatedLine(Line line, BigDecimal total) { }
}
