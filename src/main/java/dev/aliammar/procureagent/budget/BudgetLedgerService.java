package dev.aliammar.procureagent.budget;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.access.AccessDeniedException;

@Service
public class BudgetLedgerService {
    private final JdbcTemplate jdbc;
    public BudgetLedgerService(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public record Reservation(UUID budgetId, UUID requisitionId, BigDecimal amount) {}
    @Transactional
    public Reservation reserve(UUID actor, UUID org, UUID req, UUID budget, String key) {
        if(key==null || key.length()<8 || key.length()>128) throw new IllegalArgumentException("Invalid operation key");
        if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM memberships WHERE organization_id=? AND user_id=? AND active AND role IN ('OWNER','FINANCE_OFFICER'))",Boolean.class,org,actor)))
            throw new AccessDeniedException("Finance role required");
        // Serialize requests for this organization, including retries across budgets.
        jdbc.queryForObject("SELECT id FROM organizations WHERE id=? FOR UPDATE",UUID.class,org);
        var prior=jdbc.query("SELECT budget_id,requisition_id,amount,movement_type FROM budget_movements WHERE organization_id=? AND operation_key=?",
            (r,n)->new Object[]{r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getBigDecimal(3),r.getString(4)},org,key);
        if(!prior.isEmpty()){
            Object[] p=prior.getFirst();
            if(!budget.equals(p[0]) || !req.equals(p[1]) || !"RESERVE".equals(p[3])) throw new IllegalStateException("Operation key conflict");
            return new Reservation(budget,req,(BigDecimal)p[2]);
        }
        var rows=jdbc.query("""
            SELECT r.currency,r.cost_center,r.status,r.budget_id,v.total
            FROM requisitions r JOIN rfqs f ON f.organization_id=r.organization_id AND f.requisition_id=r.id
            JOIN rfq_awards a ON a.organization_id=f.organization_id AND a.rfq_id=f.id
            JOIN quotation_versions v ON v.organization_id=a.organization_id AND v.rfq_id=a.rfq_id
              AND v.quotation_id=a.quotation_id AND v.version=a.quotation_version
            WHERE r.organization_id=? AND r.id=? FOR UPDATE OF r
            """,(r,n)->new Object[]{r.getString(1),r.getString(2),r.getString(3),r.getObject(4,UUID.class),r.getBigDecimal(5)},org,req);
        if(rows.isEmpty()) throw new IllegalStateException("Awarded requisition required");
        Object[] row=rows.getFirst();
        if(!"PENDING_APPROVAL".equals(row[2]) || (row[3]!=null && !budget.equals(row[3]))) throw new IllegalStateException("Requisition not eligible for reservation");
        BigDecimal amount=(BigDecimal)row[4];
        if(amount.signum()<=0) throw new IllegalStateException("Positive award total required");
        if(jdbc.update("""
            UPDATE budgets SET reservations=reservations+?,version=version+1
            WHERE organization_id=? AND id=? AND currency=? AND cost_center=?
            AND allocated+adjustments-reservations-commitments-recognized>=?
            """,amount,org,budget,row[0],row[1],amount)!=1) throw new IllegalStateException("Insufficient or incompatible budget");
        jdbc.update("INSERT INTO budget_allocations(organization_id,requisition_id,budget_id,reserved) VALUES (?,?,?,?)",org,req,budget,amount);
        jdbc.update("UPDATE requisitions SET budget_id=?,version=version+1 WHERE organization_id=? AND id=?",budget,org,req);
        jdbc.update("INSERT INTO budget_movements(id,organization_id,requisition_id,budget_id,operation_key,movement_type,amount,actor_id) VALUES (?,?,?,?,?,'RESERVE',?,?)",UUID.randomUUID(),org,req,budget,key,amount,actor);
        jdbc.update("INSERT INTO audit_events(id,organization_id,actor_id,action,resource_type,resource_id) VALUES (?,?,?,'BudgetReserved','REQUISITION',?)",UUID.randomUUID(),org,actor,req);
        return new Reservation(budget,req,amount);
    }

    @Transactional
    public Reservation release(UUID actor, UUID org, UUID req, String key) {
        if(key==null || key.length()<8 || key.length()>128) throw new IllegalArgumentException("Invalid operation key");
        if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM memberships WHERE organization_id=? AND user_id=? AND active AND role IN ('OWNER','FINANCE_OFFICER'))",Boolean.class,org,actor)))
            throw new AccessDeniedException("Finance role required");
        jdbc.queryForObject("SELECT id FROM organizations WHERE id=? FOR UPDATE",UUID.class,org);
        var prior=jdbc.query("SELECT budget_id,requisition_id,amount,movement_type FROM budget_movements WHERE organization_id=? AND operation_key=?",
            (r,n)->new Object[]{r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getBigDecimal(3),r.getString(4)},org,key);
        if(!prior.isEmpty()){
            Object[] p=prior.getFirst();
            if(!req.equals(p[1]) || !"RELEASE".equals(p[3])) throw new IllegalStateException("Operation key conflict");
            return new Reservation((UUID)p[0],req,(BigDecimal)p[2]);
        }
        var rows=jdbc.query("""
            SELECT a.budget_id,a.reserved,r.status,a.committed,a.recognized
            FROM budget_allocations a JOIN requisitions r ON r.organization_id=a.organization_id AND r.id=a.requisition_id
            WHERE a.organization_id=? AND a.requisition_id=? FOR UPDATE OF a,r
            """,(r,n)->new Object[]{r.getObject(1,UUID.class),r.getBigDecimal(2),r.getString(3),r.getBigDecimal(4),r.getBigDecimal(5)},org,req);
        if(rows.isEmpty()) throw new IllegalStateException("Reservation not found");
        Object[] row=rows.getFirst();
        UUID budget=(UUID)row[0];
        BigDecimal amount=(BigDecimal)row[1];
        if(!java.util.Set.of("REJECTED","CANCELLED","RETURNED_FOR_REVISION").contains(row[2]) ||
           amount.signum()<=0 || ((BigDecimal)row[3]).signum()!=0 || ((BigDecimal)row[4]).signum()!=0)
            throw new IllegalStateException("Reservation not eligible for release");
        if(jdbc.update("UPDATE budgets SET reservations=reservations-?,version=version+1 WHERE organization_id=? AND id=? AND reservations>=?",amount,org,budget,amount)!=1)
            throw new IllegalStateException("Budget balance inconsistent");
        jdbc.update("UPDATE budget_allocations SET reserved=0,version=version+1 WHERE organization_id=? AND requisition_id=?",org,req);
        jdbc.update("INSERT INTO budget_movements(id,organization_id,requisition_id,budget_id,operation_key,movement_type,amount,actor_id) VALUES (?,?,?,?,?,'RELEASE',?,?)",UUID.randomUUID(),org,req,budget,key,amount,actor);
        jdbc.update("INSERT INTO audit_events(id,organization_id,actor_id,action,resource_type,resource_id) VALUES (?,?,?,'BudgetReleased','REQUISITION',?)",UUID.randomUUID(),org,actor,req);
        return new Reservation(budget,req,amount);
    }

    // Called inside the purchase-order issuance transaction, never exposed as a standalone HTTP action.
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public Reservation commitForOrder(UUID actor, UUID org, UUID req, String key) {
        if(key==null || key.length()<8 || key.length()>128) throw new IllegalArgumentException("Invalid operation key");
        if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM memberships WHERE organization_id=? AND user_id=? AND active AND role IN ('OWNER','PROCUREMENT_MANAGER'))",Boolean.class,org,actor)))
            throw new AccessDeniedException("Procurement manager required");
        jdbc.queryForObject("SELECT id FROM organizations WHERE id=? FOR UPDATE",UUID.class,org);
        var prior=jdbc.query("SELECT budget_id,requisition_id,amount,movement_type FROM budget_movements WHERE organization_id=? AND operation_key=?",
            (r,n)->new Object[]{r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getBigDecimal(3),r.getString(4)},org,key);
        if(!prior.isEmpty()){
            Object[] p=prior.getFirst();
            if(!req.equals(p[1]) || !"COMMIT".equals(p[3])) throw new IllegalStateException("Operation key conflict");
            return new Reservation((UUID)p[0],req,(BigDecimal)p[2]);
        }
        var rows=jdbc.query("""
            SELECT a.budget_id,a.reserved,r.status,a.committed,a.recognized
            FROM budget_allocations a JOIN requisitions r ON r.organization_id=a.organization_id AND r.id=a.requisition_id
            WHERE a.organization_id=? AND a.requisition_id=? FOR UPDATE OF a,r
            """,(r,n)->new Object[]{r.getObject(1,UUID.class),r.getBigDecimal(2),r.getString(3),r.getBigDecimal(4),r.getBigDecimal(5)},org,req);
        if(rows.isEmpty()) throw new IllegalStateException("Reservation not found");
        Object[] row=rows.getFirst();
        UUID budget=(UUID)row[0];
        BigDecimal amount=(BigDecimal)row[1];
        if(!"APPROVED".equals(row[2]) || amount.signum()<=0 || ((BigDecimal)row[3]).signum()!=0 || ((BigDecimal)row[4]).signum()!=0)
            throw new IllegalStateException("Approved uncommitted reservation required");
        if(jdbc.update("UPDATE budgets SET reservations=reservations-?,commitments=commitments+?,version=version+1 WHERE organization_id=? AND id=? AND reservations>=?",amount,amount,org,budget,amount)!=1)
            throw new IllegalStateException("Budget balance inconsistent");
        jdbc.update("UPDATE budget_allocations SET reserved=0,committed=committed+?,version=version+1 WHERE organization_id=? AND requisition_id=?",amount,org,req);
        jdbc.update("INSERT INTO budget_movements(id,organization_id,requisition_id,budget_id,operation_key,movement_type,amount,actor_id) VALUES (?,?,?,?,?,'COMMIT',?,?)",UUID.randomUUID(),org,req,budget,key,amount,actor);
        jdbc.update("INSERT INTO audit_events(id,organization_id,actor_id,action,resource_type,resource_id) VALUES (?,?,?,'BudgetCommitted','REQUISITION',?)",UUID.randomUUID(),org,actor,req);
        return new Reservation(budget,req,amount);
    }

    // Invoice reconciliation must validate the amount and persist the invoice in the same transaction.
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public Reservation recognizeInvoice(UUID actor, UUID org, UUID req, BigDecimal amount, String key) {
        return settle(actor,org,req,amount,key,false);
    }

    // Credit-note validation and persistence must occur in the caller's transaction.
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public Reservation creditInvoice(UUID actor, UUID org, UUID req, BigDecimal amount, String key) {
        return settle(actor,org,req,amount,key,true);
    }

    private Reservation settle(UUID actor, UUID org, UUID req, BigDecimal amount, String key, boolean credit) {
        if(key==null || key.length()<8 || key.length()>128 || amount==null || amount.signum()<=0)
            throw new IllegalArgumentException("Positive amount and valid operation key required");
        try { amount=amount.setScale(4,java.math.RoundingMode.UNNECESSARY); }
        catch(ArithmeticException e) { throw new IllegalArgumentException("Amount exceeds ledger precision"); }
        if(amount.precision()>20) throw new IllegalArgumentException("Amount exceeds ledger capacity");
        if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM memberships WHERE organization_id=? AND user_id=? AND active AND role IN ('OWNER','FINANCE_OFFICER'))",Boolean.class,org,actor)))
            throw new AccessDeniedException("Finance role required");
        String type=credit?"CREDIT":"RECOGNIZE";
        jdbc.queryForObject("SELECT id FROM organizations WHERE id=? FOR UPDATE",UUID.class,org);
        var prior=jdbc.query("SELECT budget_id,requisition_id,amount,movement_type FROM budget_movements WHERE organization_id=? AND operation_key=?",
            (r,n)->new Object[]{r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getBigDecimal(3),r.getString(4)},org,key);
        if(!prior.isEmpty()){
            Object[] p=prior.getFirst();
            if(!req.equals(p[1]) || !type.equals(p[3]) || amount.compareTo((BigDecimal)p[2])!=0)
                throw new IllegalStateException("Operation key conflict");
            return new Reservation((UUID)p[0],req,amount);
        }
        var rows=jdbc.query("""
            SELECT a.budget_id,a.committed,a.recognized,r.status
            FROM budget_allocations a JOIN requisitions r ON r.organization_id=a.organization_id AND r.id=a.requisition_id
            WHERE a.organization_id=? AND a.requisition_id=? FOR UPDATE OF a,r
            """,(r,n)->new Object[]{r.getObject(1,UUID.class),r.getBigDecimal(2),r.getBigDecimal(3),r.getString(4)},org,req);
        if(rows.isEmpty()) throw new IllegalStateException("Allocation not found");
        Object[] row=rows.getFirst();
        UUID budget=(UUID)row[0];
        if(!("ORDERED".equals(row[3]) || (credit && "CLOSED".equals(row[3]))))
            throw new IllegalStateException("Issued order required");
        if(amount.compareTo((BigDecimal)row[credit?2:1])>0)
            throw new IllegalStateException("Amount exceeds remaining balance");
        int changed;
        if(credit) {
            changed=jdbc.update("UPDATE budgets SET recognized=recognized-?,version=version+1 WHERE organization_id=? AND id=? AND recognized>=?",amount,org,budget,amount);
            jdbc.update("UPDATE budget_allocations SET recognized=recognized-?,version=version+1 WHERE organization_id=? AND requisition_id=?",amount,org,req);
        } else {
            changed=jdbc.update("UPDATE budgets SET commitments=commitments-?,recognized=recognized+?,version=version+1 WHERE organization_id=? AND id=? AND commitments>=?",amount,amount,org,budget,amount);
            jdbc.update("UPDATE budget_allocations SET committed=committed-?,recognized=recognized+?,version=version+1 WHERE organization_id=? AND requisition_id=?",amount,amount,org,req);
        }
        if(changed!=1) throw new IllegalStateException("Budget balance inconsistent");
        jdbc.update("INSERT INTO budget_movements(id,organization_id,requisition_id,budget_id,operation_key,movement_type,amount,actor_id) VALUES (?,?,?,?,?,?,?,?)",UUID.randomUUID(),org,req,budget,key,type,amount,actor);
        jdbc.update("INSERT INTO audit_events(id,organization_id,actor_id,action,resource_type,resource_id) VALUES (?,?,?,?,'REQUISITION',?)",UUID.randomUUID(),org,actor,credit?"BudgetCredited":"BudgetRecognized",req);
        return new Reservation(budget,req,amount);
    }
}
