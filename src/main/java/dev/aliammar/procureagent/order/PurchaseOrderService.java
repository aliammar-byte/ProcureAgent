package dev.aliammar.procureagent.order;
import java.util.UUID;
import java.util.Map;
import java.util.List;
import java.util.Currency;
import dev.aliammar.procureagent.finance.FinancialCalculator;
import java.math.BigDecimal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import dev.aliammar.procureagent.budget.BudgetLedgerService;

@Service
public class PurchaseOrderService {
    private final JdbcTemplate db;
    private final BudgetLedgerService ledger;
    public PurchaseOrderService(JdbcTemplate db,BudgetLedgerService ledger){this.db=db;this.ledger=ledger;}
    @Transactional
    public Map<String,Object> issue(UUID org,UUID actor,UUID req,String key){
        if(key==null||key.length()<8||key.length()>128)throw new IllegalArgumentException("Invalid idempotency key");
        if(!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM memberships WHERE organization_id=? AND user_id=? AND active AND role IN ('OWNER','PROCUREMENT_MANAGER'))",Boolean.class,org,actor)))throw new AccessDeniedException("Procurement role required");
        db.queryForList("SELECT id FROM organizations WHERE id=? FOR UPDATE",org);
        var existing=db.queryForList("SELECT id,requisition_id,reference,total,currency,status FROM purchase_orders WHERE organization_id=? AND operation_key=?",org,key);
        if(!existing.isEmpty()){
            if(!req.equals(existing.getFirst().get("requisition_id")))throw new IllegalStateException("Idempotency key already used");
            return existing.getFirst();
        }
        var rows=db.queryForList("""
            SELECT f.id rfq_id,w.quotation_id,w.quotation_version,q.currency,q.total,q.payment_terms,q.delivery_days,
            f.commercial_terms,t.supplier_id,s.legal_name,a.id approval_id
            FROM requisitions r
            JOIN rfqs f ON f.organization_id=r.organization_id AND f.requisition_id=r.id
            JOIN rfq_awards w ON w.organization_id=f.organization_id AND w.rfq_id=f.id
            JOIN quotations t ON t.organization_id=f.organization_id AND t.rfq_id=f.id AND t.id=w.quotation_id
            JOIN quotation_versions q ON q.organization_id=w.organization_id AND q.rfq_id=w.rfq_id AND q.quotation_id=w.quotation_id AND q.version=w.quotation_version
            JOIN suppliers s ON s.organization_id=t.organization_id AND s.id=t.supplier_id
            JOIN budget_allocations b ON b.organization_id=r.organization_id AND b.requisition_id=r.id AND b.budget_id=r.budget_id
            JOIN approval_workflows a ON a.organization_id=r.organization_id AND a.requisition_id=r.id AND a.budget_id=b.budget_id
            JOIN approval_policies p ON p.organization_id=r.organization_id AND p.currency=r.currency
            WHERE r.organization_id=? AND r.id=? AND r.status='APPROVED' AND f.status='AWARDED'
            AND a.status='APPROVED' AND a.requisition_version+1=r.version AND a.allocation_version=b.version AND a.policy_version=p.version
            AND a.amount=q.total AND b.reserved=q.total AND b.committed=0 AND b.recognized=0 AND q.currency=r.currency
            AND q.valid_until >= (now() AT TIME ZONE 'UTC')::date AND s.status='ACTIVE'
            AND EXISTS(SELECT 1 FROM supplier_documents d WHERE d.organization_id=s.organization_id AND d.supplier_id=s.id AND d.document_type='REGISTRATION' AND d.reviewed_at IS NOT NULL AND d.expires_on > current_date)
            FOR UPDATE OF r,b,s
            """,org,req);
        if(rows.size()!=1)throw new IllegalStateException("Current approved award, eligible supplier and reservation required");
        var x=rows.getFirst();UUID id=UUID.randomUUID();String ref="PO-"+id;
        db.update("""
            INSERT INTO purchase_orders(id,organization_id,requisition_id,rfq_id,quotation_id,quotation_version,supplier_id,approval_id,reference,operation_key,currency,total,supplier_name,payment_terms,delivery_days,commercial_terms,status,issued_by)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,'ISSUED',?)
            """,id,org,req,x.get("rfq_id"),x.get("quotation_id"),x.get("quotation_version"),x.get("supplier_id"),x.get("approval_id"),ref,key,x.get("currency"),x.get("total"),x.get("legal_name"),x.get("payment_terms"),x.get("delivery_days"),x.get("commercial_terms"),actor);
        int lines=db.update("""
            INSERT INTO purchase_order_lines(id,organization_id,purchase_order_id,description,specifications,unit,quantity,unit_price,discount_rate,tax_rate,tax_inclusive)
            SELECT gen_random_uuid(),l.organization_id,?,r.description,r.specifications,r.unit,l.quantity,l.unit_price,l.discount_rate,l.tax_rate,l.tax_inclusive
            FROM quotation_version_lines l JOIN rfq_lines r ON r.organization_id=l.organization_id AND r.rfq_id=l.rfq_id AND r.id=l.rfq_line_id
            WHERE l.organization_id=? AND l.rfq_id=? AND l.quotation_id=? AND l.quotation_version=?
            """,id,org,x.get("rfq_id"),x.get("quotation_id"),x.get("quotation_version"));
        if(lines==0)throw new IllegalStateException("Order lines missing");
        var money=db.query("SELECT quantity,unit_price,discount_rate,tax_rate,tax_inclusive FROM purchase_order_lines WHERE organization_id=? AND purchase_order_id=?",
            (rs,n)->new FinancialCalculator.Line(rs.getBigDecimal("quantity"),rs.getBigDecimal("unit_price"),rs.getBigDecimal("discount_rate"),rs.getBigDecimal("tax_rate"),rs.getBoolean("tax_inclusive")),org,id);
        if(FinancialCalculator.calculate(Currency.getInstance(x.get("currency").toString().trim()),money,BigDecimal.ZERO,BigDecimal.ZERO).grandTotal().compareTo((BigDecimal)x.get("total"))!=0)
            throw new IllegalStateException("Quotation total does not match snapshot lines");
        ledger.commitForOrder(actor,org,req,"po-commit:"+id);
        if(db.update("UPDATE requisitions SET status='ORDERED',version=version+1 WHERE organization_id=? AND id=? AND status='APPROVED'",org,req)!=1)throw new IllegalStateException("Requisition changed");
        db.update("INSERT INTO audit_events(id,organization_id,actor_id,action,resource_type,resource_id) VALUES (?,?,?,'PURCHASE_ORDER_ISSUED','PURCHASE_ORDER',?)",UUID.randomUUID(),org,actor,id);
        db.update("INSERT INTO outbox_events(id,organization_id,aggregate_type,aggregate_id,aggregate_version,event_type,schema_version,payload) VALUES (?,?,'PURCHASE_ORDER',?,0,'PurchaseOrderIssued',1,jsonb_build_object('purchaseOrderId',?::text,'requisitionId',?::text))",UUID.randomUUID(),org,id,id.toString(),req.toString());
        return db.queryForMap("SELECT id,requisition_id,reference,total,currency,status FROM purchase_orders WHERE organization_id=? AND id=?",org,id);
    }

    private static final String VISIBLE = """
        FROM purchase_orders p WHERE p.organization_id=? AND (
          EXISTS(SELECT 1 FROM memberships m WHERE m.organization_id=p.organization_id AND m.user_id=? AND m.active AND m.role IN ('OWNER','PROCUREMENT_MANAGER','FINANCE_OFFICER','RECEIVING_OFFICER','AUDITOR'))
          OR EXISTS(SELECT 1 FROM memberships m JOIN supplier_accounts s ON s.organization_id=m.organization_id AND s.user_id=m.user_id
          WHERE m.organization_id=p.organization_id AND m.user_id=? AND m.active AND m.role='SUPPLIER' AND s.supplier_id=p.supplier_id))
        """;
    @Transactional(readOnly=true)
    public List<Map<String,Object>> list(UUID org,UUID actor){
        return db.queryForList("SELECT p.id,p.reference,p.currency,p.total,p.status,p.supplier_name,p.issued_at "+VISIBLE+" ORDER BY p.issued_at DESC,p.id LIMIT 200",org,actor,actor);
    }
    @Transactional(readOnly=true)
    public Map<String,Object> detail(UUID org,UUID actor,UUID id){
        var rows=db.queryForList("SELECT p.id,p.reference,p.currency,p.total,p.status,p.supplier_name,p.issued_at,p.payment_terms,p.delivery_days,p.commercial_terms "+VISIBLE+" AND p.id=?",org,actor,actor,id);
        if(rows.isEmpty())throw new AccessDeniedException("Order unavailable");
        var result=new java.util.LinkedHashMap<>(rows.getFirst());
        result.put("lines",db.queryForList("SELECT id,description,specifications,unit,quantity,unit_price,discount_rate,tax_rate,tax_inclusive FROM purchase_order_lines WHERE organization_id=? AND purchase_order_id=? ORDER BY id",org,id));
        return result;
    }
}
