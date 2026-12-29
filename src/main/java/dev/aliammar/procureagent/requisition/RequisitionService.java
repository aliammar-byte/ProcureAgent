package dev.aliammar.procureagent.requisition;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RequisitionService {
    private final JdbcTemplate jdbc;

    public RequisitionService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record LineInput(String description, String specifications, BigDecimal quantity,
                            String unit, BigDecimal estimatedUnitCost) { }
    public record CreateInput(String justification, String department, String costCenter,
                              String category, LocalDate requiredDeliveryDate, String currency,
                              String procurementMethod, String priority, List<LineInput> lines) { }
    public record Requisition(UUID id, UUID organizationId, String reference, UUID requesterId,
                              String justification, String currency, String status, long version,
                              List<LineInput> lines) { }

    @Transactional
    public Requisition create(UUID actor, UUID organization, String key, CreateInput input) {
        requireRole(actor, organization, "OWNER", "PROCUREMENT_MANAGER", "REQUESTER");
        if (key == null || key.length() < 8 || key.length() > 128)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid idempotency key");
        if (input.lines() == null || input.lines().isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "At least one line is required");
        Currency.getInstance(input.currency());
        if (!List.of("DIRECT", "COMPETITIVE").contains(input.procurementMethod()) ||
                !List.of("LOW", "NORMAL", "HIGH").contains(input.priority()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid method or priority");
        String fingerprint = fingerprint(input);
        UUID id = UUID.randomUUID();
        int inserted = jdbc.update("""
                INSERT INTO idempotency_records(organization_id,actor_id,operation,idempotency_key,request_hash,resource_id)
                VALUES (?,?,?,?,?,?) ON CONFLICT DO NOTHING
                """, organization, actor, "CREATE_REQUISITION", key, fingerprint, id);
        if (inserted == 0) {
            var existing = jdbc.query("""
                    SELECT request_hash,resource_id FROM idempotency_records
                    WHERE organization_id=? AND actor_id=? AND operation='CREATE_REQUISITION' AND idempotency_key=?
                    """, (rs, row) -> new IdempotencyResult(rs.getString(1), rs.getObject(2, UUID.class)),
                    organization, actor, key);
            if (existing.size() != 1 || !existing.getFirst().hash().equals(fingerprint))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency key reused with different request");
            return get(actor, organization, existing.getFirst().resourceId());
        }
        String reference = "REQ-" + id.toString().substring(0, 12).toUpperCase();
        jdbc.update("""
                INSERT INTO requisitions(id,organization_id,reference,requester_id,justification,currency,status,
                  department,cost_center,category,required_delivery_date,procurement_method,priority)
                VALUES (?,?,?,?,?,?,'DRAFT',?,?,?,?,?,?)
                """, id, organization, reference, actor, input.justification(), input.currency(),
                input.department(), input.costCenter(), input.category(), input.requiredDeliveryDate(),
                input.procurementMethod(), input.priority());
        for (LineInput line : input.lines()) {
            if (line.quantity() == null || line.quantity().signum() <= 0 ||
                    line.estimatedUnitCost() == null || line.estimatedUnitCost().signum() < 0)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid line amount");
            jdbc.update("""
                    INSERT INTO requisition_lines(id,organization_id,requisition_id,description,specifications,
                      quantity,unit,estimated_unit_cost) VALUES (?,?,?,?,?,?,?,?)
                    """, UUID.randomUUID(), organization, id, line.description(), line.specifications(),
                    line.quantity(), line.unit(), line.estimatedUnitCost());
        }
        audit(organization, actor, "REQUISITION_CREATED", id);
        return get(actor, organization, id);
    }

    @Transactional(readOnly = true)
    public Requisition get(UUID actor, UUID organization, UUID id) {
        requireRole(actor, organization, "OWNER", "PROCUREMENT_MANAGER", "REQUESTER", "APPROVER", "FINANCE_OFFICER", "AUDITOR");
        var rows = jdbc.query("""
                SELECT id,organization_id,reference,requester_id,justification,currency,status,version
                FROM requisitions WHERE organization_id=? AND id=?
                """, (rs, row) -> new Header(rs.getObject("id", UUID.class),
                rs.getObject("organization_id", UUID.class), rs.getString("reference"),
                rs.getObject("requester_id", UUID.class), rs.getString("justification"),
                rs.getString("currency"), rs.getString("status"), rs.getLong("version")), organization, id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Requisition not found");
        Header header = rows.getFirst();
        if (!header.requesterId().equals(actor) && !hasRole(actor, organization,
                "OWNER", "PROCUREMENT_MANAGER", "APPROVER", "FINANCE_OFFICER", "AUDITOR"))
            throw new AccessDeniedException("Requisition access denied");
        var lines = jdbc.query("""
                SELECT description,specifications,quantity,unit,estimated_unit_cost
                FROM requisition_lines WHERE organization_id=? AND requisition_id=? ORDER BY id
                """, (rs, row) -> new LineInput(rs.getString("description"), rs.getString("specifications"),
                rs.getBigDecimal("quantity"), rs.getString("unit"), rs.getBigDecimal("estimated_unit_cost")),
                organization, id);
        return new Requisition(header.id(), header.organizationId(), header.reference(),
                header.requesterId(), header.justification(), header.currency(), header.status(),
                header.version(), lines);
    }

    @Transactional(readOnly = true)
    public List<Requisition> list(UUID actor, UUID organization, int limit, int offset) {
        requireRole(actor, organization, "OWNER", "PROCUREMENT_MANAGER", "REQUESTER", "APPROVER", "FINANCE_OFFICER", "AUDITOR");
        if (limit < 1 || limit > 100 || offset < 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid page");
        boolean broadAccess = hasRole(actor, organization,
                "OWNER", "PROCUREMENT_MANAGER", "APPROVER", "FINANCE_OFFICER", "AUDITOR");
        var headers = new LinkedHashMap<UUID, Header>();
        var lines = new LinkedHashMap<UUID, List<LineInput>>();
        jdbc.query("""
                SELECT r.id AS requisition_id,r.organization_id,r.reference,r.requester_id,
                       r.justification,r.currency,r.status,r.version,
                       l.id AS line_id,l.description,l.specifications,l.quantity,l.unit,l.estimated_unit_cost
                FROM (SELECT * FROM requisitions WHERE organization_id=? AND (? OR requester_id=?)
                      ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?) r
                LEFT JOIN requisition_lines l ON l.organization_id=r.organization_id AND l.requisition_id=r.id
                ORDER BY r.created_at DESC,r.id DESC,l.id
                """, rs -> {
                    UUID id = rs.getObject("requisition_id", UUID.class);
                    headers.putIfAbsent(id, new Header(id, rs.getObject("organization_id", UUID.class),
                            rs.getString("reference"), rs.getObject("requester_id", UUID.class),
                            rs.getString("justification"), rs.getString("currency"),
                            rs.getString("status"), rs.getLong("version")));
                    lines.computeIfAbsent(id, ignored -> new ArrayList<>());
                    if (rs.getObject("line_id") != null) {
                        lines.get(id).add(new LineInput(rs.getString("description"), rs.getString("specifications"),
                                rs.getBigDecimal("quantity"), rs.getString("unit"),
                                rs.getBigDecimal("estimated_unit_cost")));
                    }
                }, organization, broadAccess, actor, limit, offset);
        return headers.values().stream().map(header -> new Requisition(header.id(), header.organizationId(),
                header.reference(), header.requesterId(), header.justification(), header.currency(),
                header.status(), header.version(), lines.get(header.id()))).toList();
    }

    @Transactional
    public Requisition submit(UUID actor, UUID organization, UUID id) {
        requireRole(actor, organization, "OWNER", "PROCUREMENT_MANAGER", "REQUESTER");
        Requisition current = get(actor, organization, id);
        if (!current.requesterId().equals(actor) && !hasRole(actor, organization, "OWNER", "PROCUREMENT_MANAGER"))
            throw new AccessDeniedException("Submission denied");
        if (current.status().equals("SUBMITTED")) return current;
        RequisitionStatus.valueOf(current.status()).transitionTo(RequisitionStatus.SUBMITTED);
        if (current.lines().isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "At least one line is required");
        int changed = jdbc.update("""
                UPDATE requisitions SET status='SUBMITTED',version=version+1
                WHERE organization_id=? AND id=? AND version=? AND status=?
                """, organization, id, current.version(), current.status());
        if (changed != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "Requisition changed concurrently");
        audit(organization, actor, "REQUISITION_SUBMITTED", id);
        jdbc.update("""
                INSERT INTO outbox_events(id,organization_id,aggregate_type,aggregate_id,aggregate_version,
                  event_type,schema_version,payload) VALUES (?,?,?, ?,?,'RequisitionSubmitted',1,'{}'::jsonb)
                """, UUID.randomUUID(), organization, "Requisition", id, current.version() + 1);
        return get(actor, organization, id);
    }

    @Transactional
    public Requisition startReview(UUID actor, UUID organization, UUID id) {
        requireRole(actor, organization, "OWNER", "PROCUREMENT_MANAGER");
        return managerTransition(actor, organization, id, RequisitionStatus.UNDER_REVIEW,
                "REQUISITION_REVIEW_STARTED");
    }

    @Transactional
    public Requisition startSourcing(UUID actor, UUID organization, UUID id) {
        requireRole(actor, organization, "OWNER", "PROCUREMENT_MANAGER");
        return managerTransition(actor, organization, id, RequisitionStatus.SOURCING,
                "REQUISITION_SOURCING_STARTED");
    }

    private Requisition managerTransition(UUID actor, UUID organization, UUID id,
                                          RequisitionStatus next, String action) {
        Requisition current = get(actor, organization, id);
        RequisitionStatus.valueOf(current.status()).transitionTo(next);
        int changed = jdbc.update("""
                UPDATE requisitions SET status=?,version=version+1
                WHERE organization_id=? AND id=? AND version=? AND status=?
                """, next.name(), organization, id, current.version(), current.status());
        if (changed != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "Requisition changed concurrently");
        audit(organization, actor, action, id);
        return get(actor, organization, id);
    }

    private String fingerprint(CreateInput input) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(input.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to hash request", exception);
        }
    }

    private void requireRole(UUID actor, UUID organization, String... roles) {
        if (!hasRole(actor, organization, roles)) throw new AccessDeniedException("Membership required");
    }

    private boolean hasRole(UUID actor, UUID organization, String... roles) {
        var assigned = jdbc.query("""
                SELECT role FROM memberships WHERE organization_id=? AND user_id=? AND active=true
                """, (rs, row) -> rs.getString("role"), organization, actor);
        return assigned.stream().anyMatch(role -> java.util.List.of(roles).contains(role));
    }

    private void audit(UUID organization, UUID actor, String action, UUID resource) {
        jdbc.update("INSERT INTO audit_events(id,organization_id,actor_id,action,resource_type,resource_id) VALUES (?,?,?,?,?,?)",
                UUID.randomUUID(), organization, actor, action, "Requisition", resource);
    }

    private record Header(UUID id, UUID organizationId, String reference, UUID requesterId,
                          String justification, String currency, String status, long version) { }
    private record IdempotencyResult(String hash, UUID resourceId) { }
}
