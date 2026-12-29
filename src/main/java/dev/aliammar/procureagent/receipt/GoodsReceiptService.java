package dev.aliammar.procureagent.receipt;
import java.util.*;
import java.math.BigDecimal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.access.AccessDeniedException;

@Service
public class GoodsReceiptService {
    private final JdbcTemplate db;
    public GoodsReceiptService(JdbcTemplate db){this.db=db;}
    public record Line(UUID purchaseOrderLineId,BigDecimal acceptedQuantity,BigDecimal rejectedQuantity,String rejectionReason){}
    public record Receive(String deliveryReference,List<Line> lines){}
    private void authorize(UUID org,UUID actor){
        if(!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM memberships WHERE organization_id=? AND user_id=? AND active AND role IN ('OWNER','RECEIVING_OFFICER'))",Boolean.class,org,actor)))throw new AccessDeniedException("Receiving role required");
    }
    private BigDecimal quantity(BigDecimal q){
        if(q==null||q.signum()<0||q.scale()>4||q.precision()>20||q.compareTo(new BigDecimal("10000000000000000"))>=0)throw new IllegalArgumentException("Invalid quantity");
        return q;
    }
    @Transactional
    public Map<String,Object> receive(UUID org,UUID actor,UUID order,String key,Receive input){
        authorize(org,actor);
        if(key==null||key.length()<8||key.length()>128||input==null||input.deliveryReference()==null||input.deliveryReference().trim().isEmpty()||input.deliveryReference().trim().length()>200||input.lines()==null||input.lines().isEmpty()||input.lines().size()>500)throw new IllegalArgumentException("Invalid receipt");
        var ids=new HashSet<UUID>();
        for(var l:input.lines()){
            if(l==null||l.purchaseOrderLineId()==null||!ids.add(l.purchaseOrderLineId()))throw new IllegalArgumentException("Duplicate or missing line");
            if(quantity(l.acceptedQuantity()).add(quantity(l.rejectedQuantity())).signum()==0)throw new IllegalArgumentException("Empty receipt line");
            if(l.rejectedQuantity().signum()>0&&(l.rejectionReason()==null||l.rejectionReason().isBlank()))throw new IllegalArgumentException("Rejection reason required");
            if(l.rejectionReason()!=null&&l.rejectionReason().length()>4000)throw new IllegalArgumentException("Rejection reason too long");
        }
        db.queryForList("SELECT id FROM organizations WHERE id=? FOR UPDATE",org);
        var existing=db.queryForList("SELECT id,purchase_order_id,delivery_reference FROM goods_receipts WHERE organization_id=? AND operation_key=?",org,key);
        if(!existing.isEmpty()){
            var e=existing.getFirst();UUID id=(UUID)e.get("id");
            if(!order.equals(e.get("purchase_order_id"))||!input.deliveryReference().trim().equals(e.get("delivery_reference")))throw new IllegalStateException("Idempotency conflict");
            var stored=db.queryForList("SELECT purchase_order_line_id,accepted_quantity,rejected_quantity,rejection_reason FROM goods_receipt_lines WHERE organization_id=? AND receipt_id=?",org,id);
            if(stored.size()!=input.lines().size())throw new IllegalStateException("Idempotency conflict");
            for(var l:input.lines())if(stored.stream().noneMatch(s->l.purchaseOrderLineId().equals(s.get("purchase_order_line_id"))&&l.acceptedQuantity().compareTo((BigDecimal)s.get("accepted_quantity"))==0&&l.rejectedQuantity().compareTo((BigDecimal)s.get("rejected_quantity"))==0&&Objects.equals(l.rejectionReason(),s.get("rejection_reason"))))throw new IllegalStateException("Idempotency conflict");
            return detail(org,actor,order,id);
        }
        var orders=db.queryForList("SELECT status,version FROM purchase_orders WHERE organization_id=? AND id=? FOR UPDATE",org,order);
        if(orders.isEmpty())throw new AccessDeniedException("Order unavailable");
        if(!Set.of("ISSUED","PARTIALLY_RECEIVED").contains(orders.getFirst().get("status")))throw new IllegalStateException("Order not open for receiving");
        UUID id=UUID.randomUUID();
        db.update("INSERT INTO goods_receipts(id,organization_id,purchase_order_id,operation_key,delivery_reference,received_by) VALUES (?,?,?,?,?,?)",id,org,order,key,input.deliveryReference().trim(),actor);
        for(var l:input.lines()){
            var rows=db.queryForList("""
                SELECT p.quantity,COALESCE((SELECT sum(g.accepted_quantity) FROM goods_receipt_lines g WHERE g.organization_id=p.organization_id AND g.purchase_order_id=p.purchase_order_id AND g.purchase_order_line_id=p.id),0) accepted
                FROM purchase_order_lines p WHERE p.organization_id=? AND p.purchase_order_id=? AND p.id=?
                """,org,order,l.purchaseOrderLineId());
            if(rows.isEmpty())throw new IllegalArgumentException("Line does not belong to order");
            var row=rows.getFirst();
            if(((BigDecimal)row.get("accepted")).add(l.acceptedQuantity()).compareTo((BigDecimal)row.get("quantity"))>0)throw new IllegalStateException("Over receipt");
            db.update("INSERT INTO goods_receipt_lines(organization_id,receipt_id,purchase_order_id,purchase_order_line_id,accepted_quantity,rejected_quantity,rejection_reason) VALUES (?,?,?,?,?,?,?)",org,id,order,l.purchaseOrderLineId(),l.acceptedQuantity(),l.rejectedQuantity(),l.rejectionReason());
        }
        var counts=db.queryForMap("""
            SELECT count(*) FILTER(WHERE accepted<quantity) outstanding,count(*) FILTER(WHERE accepted>0) received FROM (
            SELECT p.quantity,COALESCE((SELECT sum(g.accepted_quantity) FROM goods_receipt_lines g WHERE g.organization_id=p.organization_id AND g.purchase_order_id=p.purchase_order_id AND g.purchase_order_line_id=p.id),0) accepted
            FROM purchase_order_lines p WHERE p.organization_id=? AND p.purchase_order_id=?) q
            """,org,order);
        String status=((Number)counts.get("outstanding")).longValue()==0?"RECEIVED":((Number)counts.get("received")).longValue()>0?"PARTIALLY_RECEIVED":"ISSUED";
        db.update("UPDATE purchase_orders SET status=?,version=version+1 WHERE organization_id=? AND id=?",status,org,order);
        db.update("INSERT INTO audit_events(id,organization_id,actor_id,action,resource_type,resource_id) VALUES (?,?,?,'GOODS_RECEIVED','GOODS_RECEIPT',?)",UUID.randomUUID(),org,actor,id);
        db.update("INSERT INTO outbox_events(id,organization_id,aggregate_type,aggregate_id,aggregate_version,event_type,schema_version,payload) VALUES (?,?,'GOODS_RECEIPT',?,0,'GoodsReceived',1,jsonb_build_object('receiptId',?::text,'purchaseOrderId',?::text))",UUID.randomUUID(),org,id,id.toString(),order.toString());
        return detail(org,actor,order,id);
    }
    @Transactional(readOnly=true)
    public Map<String,Object> detail(UUID org,UUID actor,UUID order,UUID id){
        authorize(org,actor);
        var rows=db.queryForList("SELECT id,purchase_order_id,delivery_reference,received_at,received_by FROM goods_receipts WHERE organization_id=? AND purchase_order_id=? AND id=?",org,order,id);
        if(rows.isEmpty())throw new AccessDeniedException("Receipt unavailable");
        var result=new LinkedHashMap<>(rows.getFirst());
        result.put("lines",db.queryForList("SELECT purchase_order_line_id,accepted_quantity,rejected_quantity,rejection_reason FROM goods_receipt_lines WHERE organization_id=? AND receipt_id=? ORDER BY purchase_order_line_id",org,id));
        return result;
    }
}
