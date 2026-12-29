package dev.aliammar.procureagent.rfq;

import dev.aliammar.procureagent.finance.FinancialCalculator;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RfqService {
    private final JdbcTemplate jdbc;

    public RfqService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record RfqLine(UUID id, String description, String specifications, BigDecimal quantity, String unit) { }
    public record Rfq(UUID id, UUID organizationId, UUID requisitionId, String status,
                      Instant deadline, String currency, boolean allowPartial, String commercialTerms,
                      long version, List<RfqLine> lines) { }
    public record QuoteLineInput(UUID rfqLineId, BigDecimal quantity, BigDecimal unitPrice,
                                 BigDecimal discountRate, BigDecimal taxRate, boolean taxInclusive) { }
    public record QuoteInput(LocalDate validUntil, int deliveryDays, String paymentTerms,
                             List<QuoteLineInput> lines) { }
    public record Quote(UUID id, UUID supplierId, UUID rfqId, int version, String status,
                        String currency, BigDecimal total, LocalDate validUntil,
                        int deliveryDays, List<QuoteLineInput> lines) { }

    @Transactional
    public Rfq create(UUID actor, UUID organization, UUID requisitionId, Instant deadline,
                      boolean allowPartial, String commercialTerms, List<UUID> suppliers) {
        requireManager(actor, organization);
        if (deadline == null || !deadline.isAfter(Instant.now()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Future deadline required");
        if (suppliers == null || suppliers.size() < 2 || suppliers.stream().distinct().count() != suppliers.size())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Two distinct suppliers required");
        var requests = jdbc.query("""
                SELECT status,currency FROM requisitions WHERE organization_id=? AND id=? FOR UPDATE
                """, (rs, row) -> new RequestState(rs.getString("status"), rs.getString("currency")),
                organization, requisitionId);
        if (requests.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Requisition not found");
        if (!requests.getFirst().status().equals("SOURCING"))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Requisition is not sourcing");
        for (UUID supplier : suppliers) requireEligibleSupplier(organization, supplier);
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO rfqs(id,organization_id,requisition_id,status,submission_deadline,currency,
                  allow_partial,commercial_terms,created_by) VALUES (?,?,?,'DRAFT',?,?,?,?,?)
                """, id, organization, requisitionId, java.sql.Timestamp.from(deadline),
                requests.getFirst().currency(), allowPartial, commercialTerms, actor);
        var sourceLines = jdbc.query("""
                SELECT id,description,specifications,quantity,unit FROM requisition_lines
                WHERE organization_id=? AND requisition_id=? ORDER BY id
                """, (rs, row) -> new SourceLine(rs.getObject("id", UUID.class),
                rs.getString("description"), rs.getString("specifications"),
                rs.getBigDecimal("quantity"), rs.getString("unit")), organization, requisitionId);
        if (sourceLines.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT, "No requisition lines");
        for (SourceLine line : sourceLines) {
            jdbc.update("""
                    INSERT INTO rfq_lines(id,organization_id,rfq_id,requisition_line_id,description,specifications,quantity,unit)
                    VALUES (?,?,?,?,?,?,?,?)
                    """, UUID.randomUUID(), organization, id, line.id(), line.description(),
                    line.specifications(), line.quantity(), line.unit());
        }
        for (UUID supplier : suppliers) {
            jdbc.update("INSERT INTO rfq_supplier_invitations(organization_id,rfq_id,supplier_id) VALUES (?,?,?)",
                    organization, id, supplier);
        }
        audit(organization, actor, "RFQ_CREATED", id);
        return get(actor, organization, id);
    }

    @Transactional
    public Rfq publish(UUID actor, UUID organization, UUID id) {
        requireManager(actor, organization);
        Rfq current = get(actor, organization, id);
        if (!current.status().equals("DRAFT") || !current.deadline().isAfter(Instant.now()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "RFQ cannot be published");
        var invitedSupplierIds = jdbc.query("""
                SELECT supplier_id FROM rfq_supplier_invitations WHERE organization_id=? AND rfq_id=?
                """, (rs, row) -> rs.getObject("supplier_id", UUID.class), organization, id);
        if (invitedSupplierIds.size() < 2)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "At least two invited suppliers required");
        for (UUID supplierId : invitedSupplierIds) requireEligibleSupplier(organization, supplierId);
        int changed = jdbc.update("""
                UPDATE rfqs SET status='OPEN',version=version+1
                WHERE organization_id=? AND id=? AND status='DRAFT' AND version=?
                """, organization, id, current.version());
        if (changed != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "RFQ changed concurrently");
        audit(organization, actor, "RFQ_PUBLISHED", id);
        jdbc.update("""
                INSERT INTO outbox_events(id,organization_id,aggregate_type,aggregate_id,aggregate_version,
                  event_type,schema_version,payload) VALUES (?,?,?, ?,?,'RFQPublished',1,'{}'::jsonb)
                """, UUID.randomUUID(), organization, "RFQ", id, current.version() + 1);
        return get(actor, organization, id);
    }

    @Transactional(readOnly = true)
    public Rfq get(UUID actor, UUID organization, UUID id) {
        boolean manager = hasManager(actor, organization);
        boolean invited = isInvitedSupplierAccount(actor, organization, id);
        if (!manager && !invited) throw new AccessDeniedException("RFQ access denied");
        var rows = jdbc.query("""
                SELECT id,organization_id,requisition_id,status,submission_deadline,currency,allow_partial,
                       commercial_terms,version FROM rfqs WHERE organization_id=? AND id=?
                """, (rs, row) -> new RfqHeader(rs.getObject("id", UUID.class),
                rs.getObject("organization_id", UUID.class), rs.getObject("requisition_id", UUID.class),
                rs.getString("status"), rs.getTimestamp("submission_deadline").toInstant(),
                rs.getString("currency"), rs.getBoolean("allow_partial"),
                rs.getString("commercial_terms"), rs.getLong("version")), organization, id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "RFQ not found");
        var lines = jdbc.query("""
                SELECT id,description,specifications,quantity,unit FROM rfq_lines
                WHERE organization_id=? AND rfq_id=? ORDER BY id
                """, (rs, row) -> new RfqLine(rs.getObject("id", UUID.class), rs.getString("description"),
                rs.getString("specifications"), rs.getBigDecimal("quantity"), rs.getString("unit")),
                organization, id);
        var row = rows.getFirst();
        if (!manager && row.status().equals("DRAFT")) throw new AccessDeniedException("RFQ not published");
        return new Rfq(row.id(), row.organizationId(), row.requisitionId(), row.status(), row.deadline(),
                row.currency(), row.allowPartial(), row.commercialTerms(), row.version(), lines);
    }

    @Transactional(readOnly = true)
    public List<Rfq> list(UUID actor, UUID organization) {
        boolean manager = hasManager(actor, organization);
        var ids = jdbc.query("""
                SELECT id FROM rfqs r WHERE r.organization_id=? AND
                (? OR EXISTS (SELECT 1 FROM rfq_supplier_invitations i
                       JOIN supplier_accounts a ON a.organization_id=i.organization_id AND a.supplier_id=i.supplier_id
                       JOIN memberships m ON m.organization_id=a.organization_id AND m.user_id=a.user_id
                       WHERE i.organization_id=r.organization_id AND i.rfq_id=r.id AND a.user_id=?
                       AND m.role='SUPPLIER' AND m.active=true AND r.status='OPEN'))
                ORDER BY r.created_at DESC,r.id DESC LIMIT 100
                """, (rs, row) -> rs.getObject("id", UUID.class), organization, manager, actor);
        return ids.stream().map(id -> get(actor, organization, id)).toList();
    }

    @Transactional
    public Quote submitQuote(UUID actor, UUID organization, UUID rfqId, QuoteInput input) {
        Rfq rfq = get(actor, organization, rfqId);
        var deadlineState = jdbc.query("""
                SELECT status,submission_deadline FROM rfqs WHERE organization_id=? AND id=? FOR UPDATE
                """, (rs, row) -> new DeadlineState(rs.getString("status"),
                rs.getTimestamp("submission_deadline").toInstant()), organization, rfqId);
        if (deadlineState.size() != 1 || !deadlineState.getFirst().status().equals("OPEN") ||
                !deadlineState.getFirst().deadline().isAfter(Instant.now()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "RFQ deadline passed or RFQ closed");
        UUID supplierId = supplierAccount(actor, organization, rfqId);
        requireEligibleSupplier(organization, supplierId);
        LocalDate earliestValidity = deadlineState.getFirst().deadline().atZone(ZoneOffset.UTC).toLocalDate();
        if (input.validUntil() == null || input.validUntil().isBefore(earliestValidity) ||
                input.deliveryDays() <= 0 || input.paymentTerms() == null || input.paymentTerms().isBlank())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid quotation terms");
        if (input.lines() == null || input.lines().isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Quotation lines required");
        var requested = rfq.lines().stream().collect(Collectors.toMap(RfqLine::id, line -> line));
        if (input.lines().stream().anyMatch(line -> line == null || line.rfqLineId() == null))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid quotation lines");
        Set<UUID> quotedIds = input.lines().stream().map(QuoteLineInput::rfqLineId).collect(Collectors.toSet());
        if (quotedIds.size() != input.lines().size() ||
                (!rfq.allowPartial() && quotedIds.size() != requested.size()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid quotation line coverage");
        var moneyLines = new ArrayList<FinancialCalculator.Line>();
        for (QuoteLineInput line : input.lines()) {
            RfqLine requestedLine = requested.get(line.rfqLineId());
            if (requestedLine == null || line.quantity() == null || line.quantity().signum() <= 0 ||
                    line.quantity().compareTo(requestedLine.quantity()) > 0 ||
                    (!rfq.allowPartial() && line.quantity().compareTo(requestedLine.quantity()) != 0))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid quoted quantity");
            moneyLines.add(new FinancialCalculator.Line(line.quantity(), line.unitPrice(),
                    line.discountRate(), line.taxRate(), line.taxInclusive()));
        }
        var totals = FinancialCalculator.calculate(Currency.getInstance(rfq.currency()), moneyLines,
                BigDecimal.ZERO, BigDecimal.ZERO);
        UUID quotationId = UUID.randomUUID();
        int inserted = jdbc.update("""
                INSERT INTO quotations(id,organization_id,rfq_id,supplier_id,status,current_version)
                VALUES (?,?,?,?,'SUBMITTED',1) ON CONFLICT (organization_id,rfq_id,supplier_id) DO NOTHING
                """, quotationId, organization, rfqId, supplierId);
        int version;
        if (inserted == 1) {
            version = 1;
        } else {
            var existing = jdbc.query("""
                    SELECT id,current_version,status FROM quotations
                    WHERE organization_id=? AND rfq_id=? AND supplier_id=? FOR UPDATE
                    """, (rs, row) -> new QuoteState(rs.getObject("id", UUID.class),
                    rs.getInt("current_version"), rs.getString("status")), organization, rfqId, supplierId);
            if (existing.size() != 1 || !existing.getFirst().status().equals("SUBMITTED"))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Quotation cannot be revised");
            quotationId = existing.getFirst().id();
            version = existing.getFirst().version() + 1;
            jdbc.update("UPDATE quotations SET current_version=? WHERE id=?", version, quotationId);
        }
        jdbc.update("""
                INSERT INTO quotation_versions(id,organization_id,rfq_id,quotation_id,version,currency,total,
                  valid_until,delivery_days,payment_terms) VALUES (?,?,?,?,?,?,?,?,?,?)
                """, UUID.randomUUID(), organization, rfqId, quotationId, version, rfq.currency(),
                totals.grandTotal(), input.validUntil(), input.deliveryDays(), input.paymentTerms());
        for (QuoteLineInput line : input.lines()) {
            jdbc.update("""
                    INSERT INTO quotation_version_lines(id,organization_id,rfq_id,quotation_id,quotation_version,
                      rfq_line_id,quantity,unit_price,discount_rate,tax_rate,tax_inclusive)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?)
                    """, UUID.randomUUID(), organization, rfqId, quotationId, version,
                    line.rfqLineId(), line.quantity(), line.unitPrice(), line.discountRate(),
                    line.taxRate(), line.taxInclusive());
        }
        audit(organization, actor, version == 1 ? "QUOTATION_SUBMITTED" : "QUOTATION_REVISED", quotationId);
        return quote(actor, organization, rfqId, quotationId);
    }

    @Transactional(readOnly = true)
    public Quote quote(UUID actor, UUID organization, UUID rfqId, UUID quotationId) {
        boolean manager = hasManager(actor, organization);
        if (manager) requireUnsealed(organization, rfqId);
        UUID ownSupplier = manager ? null : supplierAccount(actor, organization, rfqId);
        var rows = jdbc.query("""
                SELECT q.id,q.supplier_id,q.status,q.current_version,v.currency,v.total,v.valid_until,v.delivery_days
                FROM quotations q JOIN quotation_versions v ON v.organization_id=q.organization_id
                  AND v.rfq_id=q.rfq_id AND v.quotation_id=q.id AND v.version=q.current_version
                WHERE q.organization_id=? AND q.rfq_id=? AND q.id=? AND (? OR q.supplier_id=?)
                """, (rs, row) -> new QuoteHeader(rs.getObject("id", UUID.class),
                rs.getObject("supplier_id", UUID.class), rs.getString("status"), rs.getInt("current_version"),
                rs.getString("currency"), rs.getBigDecimal("total"),
                rs.getObject("valid_until", LocalDate.class), rs.getInt("delivery_days")),
                organization, rfqId, quotationId, manager, ownSupplier);
        if (rows.isEmpty()) throw new AccessDeniedException("Quotation access denied");
        var header = rows.getFirst();
        var lines = jdbc.query("""
                SELECT rfq_line_id,quantity,unit_price,discount_rate,tax_rate,tax_inclusive
                FROM quotation_version_lines WHERE organization_id=? AND rfq_id=? AND quotation_id=?
                AND quotation_version=? ORDER BY rfq_line_id
                """, (rs, row) -> new QuoteLineInput(rs.getObject("rfq_line_id", UUID.class),
                rs.getBigDecimal("quantity"), rs.getBigDecimal("unit_price"),
                rs.getBigDecimal("discount_rate"), rs.getBigDecimal("tax_rate"),
                rs.getBoolean("tax_inclusive")), organization, rfqId, quotationId, header.version());
        return new Quote(quotationId, header.supplierId(), rfqId, header.version(), header.status(),
                header.currency(), header.total(), header.validUntil(), header.deliveryDays(), lines);
    }

    @Transactional(readOnly = true)
    public List<Quote> quotes(UUID actor, UUID organization, UUID rfqId) {
        requireManager(actor, organization);
        requireUnsealed(organization, rfqId);
        var ids = jdbc.query("SELECT id FROM quotations WHERE organization_id=? AND rfq_id=? ORDER BY id LIMIT 100",
                (rs, row) -> rs.getObject("id", UUID.class), organization, rfqId);
        return ids.stream().map(id -> quote(actor, organization, rfqId, id)).toList();
    }

    private void requireUnsealed(UUID organization, UUID rfqId) {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM rfqs WHERE organization_id=? AND id=? AND status IN ('CLOSED','EVALUATING','AWARDED')", Integer.class, organization, rfqId);
        if (count == null || count == 0) throw new AccessDeniedException("Quotations sealed until RFQ closes");
    }

    private UUID supplierAccount(UUID actor, UUID organization, UUID rfqId) {
        var suppliers = jdbc.query("""
                SELECT a.supplier_id FROM supplier_accounts a
                JOIN memberships m ON m.organization_id=a.organization_id AND m.user_id=a.user_id
                JOIN rfq_supplier_invitations i ON i.organization_id=a.organization_id
                  AND i.supplier_id=a.supplier_id
                WHERE a.organization_id=? AND a.user_id=? AND i.rfq_id=?
                  AND m.role='SUPPLIER' AND m.active=true
                """, (rs, row) -> rs.getObject("supplier_id", UUID.class), organization, actor, rfqId);
        if (suppliers.size() != 1) throw new AccessDeniedException("Supplier invitation required");
        return suppliers.getFirst();
    }

    private boolean isInvitedSupplierAccount(UUID actor, UUID organization, UUID rfqId) {
        try { supplierAccount(actor, organization, rfqId); return true; }
        catch (AccessDeniedException exception) { return false; }
    }

    private void requireEligibleSupplier(UUID organization, UUID supplier) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM suppliers s WHERE s.organization_id=? AND s.id=? AND s.status='ACTIVE'
                AND EXISTS (SELECT 1 FROM supplier_documents d WHERE d.organization_id=s.organization_id
                  AND d.supplier_id=s.id AND d.document_type='REGISTRATION'
                  AND d.reviewed_at IS NOT NULL AND d.expires_on>current_date)
                """, Integer.class, organization, supplier);
        if (count == null || count == 0)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Supplier is not eligible");
    }

    private boolean hasManager(UUID actor, UUID organization) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM memberships WHERE organization_id=? AND user_id=? AND active=true
                AND role IN ('OWNER','PROCUREMENT_MANAGER')
                """, Integer.class, organization, actor);
        return count != null && count > 0;
    }

    private void requireManager(UUID actor, UUID organization) {
        if (!hasManager(actor, organization)) throw new AccessDeniedException("Procurement manager required");
    }

    private void audit(UUID organization, UUID actor, String action, UUID resource) {
        jdbc.update("INSERT INTO audit_events(id,organization_id,actor_id,action,resource_type,resource_id) VALUES (?,?,?,?,?,?)",
                UUID.randomUUID(), organization, actor, action, "RFQ", resource);
    }

    private record RequestState(String status, String currency) { }
    private record SourceLine(UUID id, String description, String specifications, BigDecimal quantity, String unit) { }
    private record RfqHeader(UUID id, UUID organizationId, UUID requisitionId, String status,
                             Instant deadline, String currency, boolean allowPartial,
                             String commercialTerms, long version) { }
    private record QuoteState(UUID id, int version, String status) { }
    private record QuoteHeader(UUID id, UUID supplierId, String status, int version, String currency,
                               BigDecimal total, LocalDate validUntil, int deliveryDays) { }
    private record DeadlineState(String status, Instant deadline) { }
}
