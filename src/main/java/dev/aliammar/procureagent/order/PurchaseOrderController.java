package dev.aliammar.procureagent.order;
import java.util.UUID;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/organizations/{organizationId}/purchase-orders")
public class PurchaseOrderController {
    private final PurchaseOrderService service;
    public PurchaseOrderController(PurchaseOrderService service){this.service=service;}
    public record Issue(UUID requisitionId){}
    @PostMapping
    public Map<String,Object> issue(Authentication auth,@PathVariable UUID organizationId,@RequestHeader("Idempotency-Key") String key,@RequestBody Issue input){
        if(input.requisitionId()==null)throw new IllegalArgumentException("Requisition required");
        return service.issue(organizationId,(UUID)auth.getPrincipal(),input.requisitionId(),key);
    }
    @GetMapping
    public java.util.List<Map<String,Object>> list(Authentication auth,@PathVariable UUID organizationId){
        return service.list(organizationId,(UUID)auth.getPrincipal());
    }
    @GetMapping("/{id}")
    public Map<String,Object> detail(Authentication auth,@PathVariable UUID organizationId,@PathVariable UUID id){
        return service.detail(organizationId,(UUID)auth.getPrincipal(),id);
    }
}
