package dev.aliammar.procureagent.rfq;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class RfqEvaluationService {
    private final JdbcTemplate jdbc;
    public RfqEvaluationService(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public record State(UUID requisitionId, String status, long version, boolean deadlinePassed) {}
    public record Candidate(UUID quotationId, UUID supplierId, int version, BigDecimal total,
                            int deliveryDays, boolean eligible, boolean complete) {}
    public record Award(UUID quotationId, int version, String rationale) {}

    private void manager(UUID actor, UUID org) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM memberships WHERE organization_id=? AND user_id=?
            AND active=true AND role IN ('OWNER','PROCUREMENT_MANAGER'))
            """, Boolean.class, org, actor))) throw new AccessDeniedException("Procurement manager required");
    }
    private State lock(UUID org, UUID rfq) {
        var rows = jdbc.query("""
            SELECT requisition_id,status,version,submission_deadline<=clock_timestamp() AS expired
            FROM rfqs WHERE organization_id=? AND id=? FOR UPDATE
            """, (r,n)->new State(r.getObject(1,UUID.class),r.getString(2),r.getLong(3),r.getBoolean(4)),org,rfq);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"RFQ not found");
        return rows.getFirst();
    }
    private void require(boolean condition,String message) {
        if (!condition) throw new ResponseStatusException(HttpStatus.CONFLICT,message);
    }
    private void transition(UUID actor, UUID org, UUID rfq, State state, String next, String event) {
        require(jdbc.update("UPDATE rfqs SET status=?,version=version+1 WHERE organization_id=? AND id=? AND version=?",
            next,org,rfq,state.version())==1,"RFQ changed");
        jdbc.update("INSERT INTO audit_events(id,organization_id,actor_id,action,resource_type,resource_id) VALUES (?,?,?,?,?,?)",
            UUID.randomUUID(),org,actor,event,"RFQ",rfq);
        jdbc.update("""
            INSERT INTO outbox_events(id,organization_id,aggregate_type,aggregate_id,aggregate_version,event_type,schema_version,payload)
            VALUES (?,?,?,?,?,?,1,'{}'::jsonb)
            """,UUID.randomUUID(),org,"RFQ",rfq,state.version()+1,event);
    }
    @Transactional
    public void close(UUID actor, UUID org, UUID rfq) {
        manager(actor,org);
        State s=lock(org,rfq);
        require(s.status().equals("OPEN") && s.deadlinePassed(),"RFQ must be open and deadline elapsed");
        transition(actor,org,rfq,s,"CLOSED","RFQClosed");
    }
    @Transactional
    public void start(UUID actor, UUID org, UUID rfq) {
        manager(actor,org);
        State s=lock(org,rfq);
        require(s.status().equals("CLOSED"),"RFQ must be closed");
        require(jdbc.update("UPDATE requisitions SET status='EVALUATION',version=version+1 WHERE organization_id=? AND id=? AND status='SOURCING'",org,s.requisitionId())==1,"Requisition not sourcing");
        transition(actor,org,rfq,s,"EVALUATING","RFQEvaluationStarted");
    }
    private List<Candidate> candidates(UUID org,UUID rfq) {
        return jdbc.query("""
            SELECT q.id,q.supplier_id,q.current_version,v.total,v.delivery_days,
              (s.status='ACTIVE' AND v.valid_until >= (now() AT TIME ZONE 'UTC')::date AND EXISTS
                (SELECT 1 FROM supplier_documents d WHERE d.organization_id=q.organization_id
                 AND d.supplier_id=q.supplier_id AND d.document_type='REGISTRATION'
                 AND d.reviewed_at IS NOT NULL AND d.expires_on>current_date)) AS eligible,
              NOT EXISTS (SELECT 1 FROM rfq_lines l WHERE l.organization_id=q.organization_id AND l.rfq_id=q.rfq_id
                AND NOT EXISTS (SELECT 1 FROM quotation_version_lines x WHERE x.organization_id=q.organization_id
                  AND x.rfq_id=q.rfq_id AND x.quotation_id=q.id AND x.quotation_version=q.current_version
                  AND x.rfq_line_id=l.id AND x.quantity=l.quantity)) AS complete
            FROM quotations q JOIN quotation_versions v ON v.organization_id=q.organization_id AND v.rfq_id=q.rfq_id
              AND v.quotation_id=q.id AND v.version=q.current_version
            JOIN suppliers s ON s.organization_id=q.organization_id AND s.id=q.supplier_id
            WHERE q.organization_id=? AND q.rfq_id=? AND q.status='SUBMITTED'
            ORDER BY v.total,v.delivery_days,q.id
            """,(r,n)->new Candidate(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getInt(3),
            r.getBigDecimal(4),r.getInt(5),r.getBoolean(6),r.getBoolean(7)),org,rfq);
    }
    @Transactional
    public List<Candidate> evaluate(UUID actor,UUID org,UUID rfq) {
        manager(actor,org);
        State s=lock(org,rfq);
        require(s.status().equals("EVALUATING"),"RFQ not evaluating");
        return candidates(org,rfq);
    }
    @Transactional
    public Award award(UUID actor,UUID org,UUID rfq,Award input) {
        manager(actor,org);
        State s=lock(org,rfq);
        require(s.status().equals("EVALUATING"),"RFQ not evaluating");
        if(input.rationale()==null || input.rationale().trim().length()<10 || input.rationale().length()>4000)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Selection rationale required");
        Candidate selected=candidates(org,rfq).stream().filter(c->c.quotationId().equals(input.quotationId())
            && c.version()==input.version() && c.eligible() && c.complete()).findFirst()
            .orElseThrow(()->new ResponseStatusException(HttpStatus.CONFLICT,"Quotation not eligible for full award"));
        jdbc.queryForObject("SELECT id FROM suppliers WHERE organization_id=? AND id=? FOR UPDATE",UUID.class,org,selected.supplierId());
        require(candidates(org,rfq).stream().anyMatch(c->c.quotationId().equals(selected.quotationId()) && c.version()==selected.version() && c.eligible() && c.complete()),"Supplier eligibility changed");
        jdbc.update("INSERT INTO rfq_awards(organization_id,rfq_id,quotation_id,quotation_version,selected_by,rationale) VALUES (?,?,?,?,?,?)",
            org,rfq,selected.quotationId(),selected.version(),actor,input.rationale().trim());
        require(jdbc.update("UPDATE requisitions SET status='PENDING_APPROVAL',version=version+1 WHERE organization_id=? AND id=? AND status='EVALUATION'",org,s.requisitionId())==1,"Requisition not evaluating");
        transition(actor,org,rfq,s,"AWARDED","RFQAwarded");
        return new Award(selected.quotationId(),selected.version(),input.rationale().trim());
    }
}
