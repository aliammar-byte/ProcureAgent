package dev.aliammar.procureagent.receipt;
import java.util.UUID;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/organizations/{organizationId}/purchase-orders/{orderId}/receipts")
public class GoodsReceiptController {
    private final GoodsReceiptService service;
    public GoodsReceiptController(GoodsReceiptService service){this.service=service;}
    @PostMapping
    public Map<String,Object> receive(Authentication auth,@PathVariable UUID organizationId,@PathVariable UUID orderId,@RequestHeader("Idempotency-Key") String key,@RequestBody GoodsReceiptService.Receive input){
        return service.receive(organizationId,(UUID)auth.getPrincipal(),orderId,key,input);
    }
    @GetMapping("/{id}")
    public Map<String,Object> detail(Authentication auth,@PathVariable UUID organizationId,@PathVariable UUID orderId,@PathVariable UUID id){
        return service.detail(organizationId,(UUID)auth.getPrincipal(),orderId,id);
    }
}
