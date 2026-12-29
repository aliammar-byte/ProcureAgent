package dev.aliammar.procureagent.approval;
import java.math.BigDecimal;
import java.util.UUID;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;

@RestController
@RequestMapping("/api/organizations/{organizationId}/approvals")
public class ApprovalController {
    private final ApprovalService service;
    public ApprovalController(ApprovalService service){this.service=service;}
    public record Policy(String currency,BigDecimal financeThreshold){}
    public record Start(UUID requisitionId){}
    public record Decision(Boolean approve,String rationale){}
    @PostMapping("/policy")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void policy(Authentication auth,@PathVariable UUID organizationId,@RequestBody Policy input){
        service.policy(organizationId,(UUID)auth.getPrincipal(),input.currency(),input.financeThreshold());
    }
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,UUID> start(Authentication auth,@PathVariable UUID organizationId,@RequestBody Start input){
        if(input.requisitionId()==null)throw new IllegalArgumentException("Requisition required");
        return Map.of("id",service.start(organizationId,(UUID)auth.getPrincipal(),input.requisitionId()));
    }
    @PostMapping("/{id}/decision")
    public Map<String,String> decide(Authentication auth,@PathVariable UUID organizationId,@PathVariable UUID id,@RequestBody Decision input){
        if(input.approve()==null)throw new IllegalArgumentException("Decision required");
        return Map.of("status",service.decide(organizationId,(UUID)auth.getPrincipal(),id,input.approve(),input.rationale()));
    }
}
