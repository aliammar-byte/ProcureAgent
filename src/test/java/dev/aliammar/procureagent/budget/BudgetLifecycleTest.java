package dev.aliammar.procureagent.budget;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="BUDGET_DB_TEST",matches="true")
class BudgetLifecycleTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired BudgetLedgerService ledger;
    @Autowired TransactionTemplate tx;
    @Test void lifecycle() {
        UUID org=UUID.randomUUID(), actor=UUID.randomUUID(), req=UUID.randomUUID(), budget=UUID.randomUUID();
        tx.executeWithoutResult(status->{
            jdbc.update("INSERT INTO organizations(id,name,base_currency,timezone) VALUES (?,'Test','USD','UTC')",org);
            jdbc.update("INSERT INTO app_users(id,email,password_hash) VALUES (?,?,'fixture')",actor,actor+"@example.test");
            jdbc.update("INSERT INTO memberships(organization_id,user_id,role) VALUES (?,?,'OWNER')",org,actor);
            jdbc.update("INSERT INTO budgets(id,organization_id,cost_center,fiscal_period,currency,allocated,reservations) VALUES (?,?,'QA','2027','USD',1000,200)",budget,org);
            jdbc.update("INSERT INTO requisitions(id,organization_id,reference,requester_id,justification,currency,status,budget_id) VALUES (?,?,?,?,'Test','USD','APPROVED',?)",req,org,req.toString(),actor,budget);
            jdbc.update("INSERT INTO budget_allocations(organization_id,requisition_id,budget_id,reserved) VALUES (?,?,?,200)",org,req,budget);
            String commit=UUID.randomUUID().toString(), invoice=UUID.randomUUID().toString(), credit=UUID.randomUUID().toString();
            ledger.commitForOrder(actor,org,req,commit);
            ledger.commitForOrder(actor,org,req,commit);
            balances(budget,"0","200","0");
            jdbc.update("UPDATE requisitions SET status='ORDERED' WHERE id=?",req);
            ledger.recognizeInvoice(actor,org,req,new BigDecimal("120"),invoice);
            ledger.recognizeInvoice(actor,org,req,new BigDecimal("120"),invoice);
            balances(budget,"0","80","120");
            ledger.creditInvoice(actor,org,req,new BigDecimal("20"),credit);
            ledger.creditInvoice(actor,org,req,new BigDecimal("20"),credit);
            balances(budget,"0","80","100");
            assertEquals(3,jdbc.queryForObject("SELECT count(*) FROM budget_movements WHERE organization_id=? AND requisition_id=?",Integer.class,org,req));
            status.setRollbackOnly();
        });
    }
    private void balances(UUID budget,String reserved,String committed,String recognized) {
        var row=jdbc.queryForMap("SELECT reservations,commitments,recognized FROM budgets WHERE id=?",budget);
        assertEquals(0,new BigDecimal(reserved).compareTo((BigDecimal)row.get("reservations")));
        assertEquals(0,new BigDecimal(committed).compareTo((BigDecimal)row.get("commitments")));
        assertEquals(0,new BigDecimal(recognized).compareTo((BigDecimal)row.get("recognized")));
    }
}
