package dev.aliammar.procureagent.budget;

import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/organizations/{organizationId}/requisitions/{id}/budget")
public class BudgetController {
    private final BudgetLedgerService service;
    public BudgetController(BudgetLedgerService service) { this.service=service; }
    public record ReserveRequest(UUID budgetId) {}
    @PostMapping("/reserve")
    public BudgetLedgerService.Reservation reserve(Authentication auth,@PathVariable UUID organizationId,
        @PathVariable UUID id,@RequestHeader("Idempotency-Key") String key,@RequestBody ReserveRequest input) {
        if(input.budgetId()==null) throw new IllegalArgumentException("Budget required");
        return service.reserve((UUID)auth.getPrincipal(),organizationId,id,input.budgetId(),key);
    }
    @PostMapping("/release")
    public BudgetLedgerService.Reservation release(Authentication auth,@PathVariable UUID organizationId,
        @PathVariable UUID id,@RequestHeader("Idempotency-Key") String key) {
        return service.release((UUID)auth.getPrincipal(),organizationId,id,key);
    }
}
