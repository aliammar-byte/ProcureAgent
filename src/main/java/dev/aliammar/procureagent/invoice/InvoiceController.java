package dev.aliammar.procureagent.invoice;

import java.util.Map;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/organizations/{organizationId}/purchase-orders/{orderId}/invoices")
public class InvoiceController {
    private final InvoiceService service;

    public InvoiceController(InvoiceService service) { this.service = service; }

    @PostMapping
    public Map<String, Object> approve(Authentication authentication, @PathVariable UUID organizationId,
                                       @PathVariable UUID orderId, @RequestHeader("Idempotency-Key") String key,
                                       @RequestBody InvoiceService.Submit input) {
        return service.approve(organizationId, (UUID) authentication.getPrincipal(), orderId, key, input);
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(Authentication authentication, @PathVariable UUID organizationId,
                                      @PathVariable UUID orderId, @PathVariable UUID id) {
        return service.detail(organizationId, (UUID) authentication.getPrincipal(), orderId, id);
    }

    @GetMapping
    public java.util.List<Map<String, Object>> list(Authentication authentication,
                                                    @PathVariable UUID organizationId,
                                                    @PathVariable UUID orderId) {
        return service.list(organizationId, (UUID) authentication.getPrincipal(), orderId);
    }

    @PostMapping("/{id}/credits")
    public Map<String, Object> credit(Authentication authentication, @PathVariable UUID organizationId,
                                      @PathVariable UUID orderId, @PathVariable UUID id,
                                      @RequestHeader("Idempotency-Key") String key,
                                      @RequestBody InvoiceService.Credit input) {
        return service.credit(organizationId, (UUID) authentication.getPrincipal(), orderId, id, key, input);
    }
}
