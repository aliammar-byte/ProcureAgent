package dev.aliammar.procureagent.rfq;

import java.util.List;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;

@RestController
@RequestMapping("/api/organizations/{organizationId}/rfqs/{id}")
public class RfqEvaluationController {
    private final RfqEvaluationService service;
    public RfqEvaluationController(RfqEvaluationService service) { this.service=service; }
    @PostMapping("/close")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void close(Authentication auth,@PathVariable UUID organizationId,@PathVariable UUID id) {
        service.close((UUID)auth.getPrincipal(),organizationId,id);
    }
    @PostMapping("/evaluation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void start(Authentication auth,@PathVariable UUID organizationId,@PathVariable UUID id) {
        service.start((UUID)auth.getPrincipal(),organizationId,id);
    }
    @GetMapping("/evaluation")
    public List<RfqEvaluationService.Candidate> evaluate(Authentication auth,@PathVariable UUID organizationId,@PathVariable UUID id) {
        return service.evaluate((UUID)auth.getPrincipal(),organizationId,id);
    }
    @PostMapping("/award")
    @ResponseStatus(HttpStatus.CREATED)
    public RfqEvaluationService.Award award(Authentication auth,@PathVariable UUID organizationId,@PathVariable UUID id,
        @RequestBody RfqEvaluationService.Award input) {
        return service.award((UUID)auth.getPrincipal(),organizationId,id,input);
    }
}
