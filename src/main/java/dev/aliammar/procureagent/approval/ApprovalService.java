package dev.aliammar.procureagent.approval;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import dev.aliammar.procureagent.budget.BudgetLedgerService;

@Service
public class ApprovalService {
    private final JdbcTemplate db;
    private final BudgetLedgerService ledger;
    public ApprovalService(JdbcTemplate db,BudgetLedgerService ledger){this.db=db;this.ledger=ledger;}
    private void lock(UUID org){if(db.queryForList("SELECT id FROM organizations WHERE id=? FOR UPDATE",org).isEmpty())throw new AccessDeniedException("Organization unavailable");}
    private void role(UUID org,UUID actor,String role){
        if(!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM memberships WHERE organization_id=? AND user_id=? AND active AND role=?)",Boolean.class,org,actor,role)))throw new AccessDeniedException("Required role missing");
    }
    @Transactional
    public void policy(UUID org,UUID actor,String currency,BigDecimal threshold){
        lock(org);role(org,actor,"OWNER");
        if(currency==null||!currency.matches("[A-Z]{3}")||threshold==null||threshold.signum()<0||threshold.scale()>4||threshold.precision()>20)throw new IllegalArgumentException("Invalid policy");
        db.update("INSERT INTO approval_policies(organization_id,currency,finance_threshold) VALUES (?,?,?) ON CONFLICT (organization_id,currency) DO UPDATE SET finance_threshold=excluded.finance_threshold,version=approval_policies.version+1",org,currency,threshold);
        db.update("INSERT INTO audit_events(id,organization_id,actor_id,action,resource_type,resource_id) VALUES (?,?,?,'APPROVAL_POLICY_UPDATED','ORGANIZATION',?)",UUID.randomUUID(),org,actor,org);
    }
    @Transactional
    public UUID start(UUID org,UUID actor,UUID req){
        lock(org);role(org,actor,"PROCUREMENT_MANAGER");
        var rows=db.queryForList("""
            SELECT r.version rv,a.version av,a.budget_id,a.reserved,p.version pv,p.finance_threshold
            FROM requisitions r JOIN budget_allocations a ON a.organization_id=r.organization_id AND a.requisition_id=r.id
            JOIN approval_policies p ON p.organization_id=r.organization_id AND p.currency=r.currency
            JOIN rfqs f ON f.organization_id=r.organization_id AND f.requisition_id=r.id
            JOIN rfq_awards w ON w.organization_id=f.organization_id AND w.rfq_id=f.id
            JOIN quotation_versions q ON q.organization_id=w.organization_id AND q.rfq_id=w.rfq_id AND q.quotation_id=w.quotation_id AND q.version=w.quotation_version
            WHERE r.organization_id=? AND r.id=? AND r.status='PENDING_APPROVAL' AND a.reserved=q.total AND a.reserved>0
            AND a.committed=0 AND a.recognized=0 AND r.budget_id=a.budget_id
            """,org,req);
        if(rows.isEmpty())throw new IllegalStateException("Valid award, reservation and policy required");
        var r=rows.getFirst();UUID id=UUID.randomUUID();
        db.update("UPDATE approval_workflows SET status='STALE' WHERE organization_id=? AND requisition_id=? AND status='PENDING' AND (requisition_version<>? OR allocation_version<>? OR policy_version<>?)",org,req,r.get("rv"),r.get("av"),r.get("pv"));
        db.update("INSERT INTO approval_workflows(id,organization_id,requisition_id,requisition_version,budget_id,allocation_version,amount,policy_version,requires_finance,status) VALUES (?,?,?,?,?,?,?,?,?,'PENDING')",id,org,req,r.get("rv"),r.get("budget_id"),r.get("av"),r.get("reserved"),r.get("pv"),((BigDecimal)r.get("reserved")).compareTo((BigDecimal)r.get("finance_threshold"))>=0);
        return id;
    }
    @Transactional
    public String decide(UUID org,UUID actor,UUID workflow,boolean approve,String rationale){
        lock(org);
        if(rationale==null||rationale.trim().length()<10||rationale.length()>4000)throw new IllegalArgumentException("Decision rationale required");
        var rows=db.queryForList("""
            SELECT w.*,r.requester_id,r.version rv,r.status rs,a.version av,a.reserved,p.version pv
            FROM approval_workflows w JOIN requisitions r ON r.organization_id=w.organization_id AND r.id=w.requisition_id
            JOIN budget_allocations a ON a.organization_id=w.organization_id AND a.requisition_id=w.requisition_id AND a.budget_id=w.budget_id
            JOIN approval_policies p ON p.organization_id=r.organization_id AND p.currency=r.currency
            WHERE w.organization_id=? AND w.id=? FOR UPDATE OF w,r,a
            """,org,workflow);
        if(rows.isEmpty())throw new AccessDeniedException("Workflow unavailable");
        var w=rows.getFirst();
        int step=1+db.queryForObject("SELECT count(*) FROM approval_decisions WHERE organization_id=? AND workflow_id=?",Integer.class,org,workflow);
        if(!"PENDING".equals(w.get("status")))throw new IllegalStateException("Workflow is closed");
        role(org,actor,step==1?"APPROVER":"FINANCE_OFFICER");
        if(actor.equals(w.get("requester_id")))throw new AccessDeniedException("Self approval prohibited");
        if(!"PENDING".equals(w.get("status"))||!"PENDING_APPROVAL".equals(w.get("rs"))||!w.get("rv").equals(w.get("requisition_version"))||!w.get("av").equals(w.get("allocation_version"))||!w.get("pv").equals(w.get("policy_version"))||((BigDecimal)w.get("reserved")).compareTo((BigDecimal)w.get("amount"))!=0)throw new IllegalStateException("Workflow is stale or closed");
        db.update("INSERT INTO approval_decisions(organization_id,workflow_id,step,actor_id,decision,rationale) VALUES (?,?,?,?,?,?)",org,workflow,step,actor,approve?"APPROVE":"REJECT",rationale.trim());
        String result=!approve?"REJECTED":step==1&&Boolean.TRUE.equals(w.get("requires_finance"))?"PENDING":"APPROVED";
        UUID req=(UUID)w.get("requisition_id");
        if(!result.equals("PENDING")){
            db.update("UPDATE approval_workflows SET status=? WHERE organization_id=? AND id=?",result,org,workflow);
            db.update("UPDATE requisitions SET status=?,version=version+1 WHERE organization_id=? AND id=?",result,org,req);
        }
        if(result.equals("REJECTED")) releaseRejected(org,actor,req,workflow,w);
        db.update("INSERT INTO audit_events(id,organization_id,actor_id,action,resource_type,resource_id) VALUES (?,?,?,'APPROVAL_DECISION','APPROVAL_WORKFLOW',?)",UUID.randomUUID(),org,actor,workflow);
        return result;
    }
    private void releaseRejected(UUID org,UUID actor,UUID req,UUID workflow,java.util.Map<String,Object> w){
        UUID budget=(UUID)w.get("budget_id");
        BigDecimal amount=(BigDecimal)w.get("amount");
        if(db.update("UPDATE budgets SET reservations=reservations-?,version=version+1 WHERE organization_id=? AND id=? AND reservations>=?",amount,org,budget,amount)!=1)
            throw new IllegalStateException("Budget reservation inconsistent");
        if(db.update("UPDATE budget_allocations SET reserved=0,version=version+1 WHERE organization_id=? AND requisition_id=? AND budget_id=? AND reserved=? AND committed=0 AND recognized=0",org,req,budget,amount)!=1)
            throw new IllegalStateException("Allocation inconsistent");
        db.update("INSERT INTO budget_movements(id,organization_id,requisition_id,budget_id,operation_key,movement_type,amount,actor_id) VALUES (?,?,?,?,?,'RELEASE',?,?)",UUID.randomUUID(),org,req,budget,"approval-rejection:"+workflow,amount,actor);
        db.update("INSERT INTO audit_events(id,organization_id,actor_id,action,resource_type,resource_id) VALUES (?,?,?,'BUDGET_RELEASED','REQUISITION',?)",UUID.randomUUID(),org,actor,req);
    }
}
