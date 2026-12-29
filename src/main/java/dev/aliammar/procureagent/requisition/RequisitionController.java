package dev.aliammar.procureagent.requisition;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/organizations/{organizationId}/requisitions")
public class RequisitionController {
    private final RequisitionService service;

    public RequisitionController(RequisitionService service) {
        this.service = service;
    }

    public record LineRequest(@NotBlank String description, String specifications,
                              @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal quantity,
                              @NotBlank String unit,
                              @NotNull @DecimalMin("0") BigDecimal estimatedUnitCost) { }
    public record CreateRequest(@NotBlank String justification,
                                @NotBlank String department, @NotBlank String costCenter,
                                @NotBlank String category, @NotNull LocalDate requiredDeliveryDate,
                                @NotBlank String currency, @NotBlank String procurementMethod,
                                @NotBlank String priority, @NotEmpty List<@Valid LineRequest> lines) { }

    @GetMapping
    public List<RequisitionService.Requisition> list(Authentication authentication,
            @PathVariable UUID organizationId,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return service.list((UUID) authentication.getPrincipal(), organizationId, limit, offset);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RequisitionService.Requisition create(Authentication authentication,
            @PathVariable UUID organizationId,
            @RequestHeader("Idempotency-Key") @Size(min = 8, max = 128) String key,
            @Valid @RequestBody CreateRequest request) {
        var input = new RequisitionService.CreateInput(request.justification(), request.department(),
                request.costCenter(), request.category(), request.requiredDeliveryDate(), request.currency(),
                request.procurementMethod(), request.priority(), request.lines().stream()
                        .map(line -> new RequisitionService.LineInput(line.description(), line.specifications(),
                                line.quantity(), line.unit(), line.estimatedUnitCost())).toList());
        return service.create((UUID) authentication.getPrincipal(), organizationId, key, input);
    }

    @GetMapping("/{id}")
    public RequisitionService.Requisition get(Authentication authentication,
                                             @PathVariable UUID organizationId, @PathVariable UUID id) {
        return service.get((UUID) authentication.getPrincipal(), organizationId, id);
    }

    @PostMapping("/{id}/submit")
    public RequisitionService.Requisition submit(Authentication authentication,
                                                @PathVariable UUID organizationId, @PathVariable UUID id) {
        return service.submit((UUID) authentication.getPrincipal(), organizationId, id);
    }

    @PostMapping("/{id}/start-review")
    public RequisitionService.Requisition startReview(Authentication authentication,
            @PathVariable UUID organizationId, @PathVariable UUID id) {
        return service.startReview((UUID) authentication.getPrincipal(), organizationId, id);
    }

    @PostMapping("/{id}/start-sourcing")
    public RequisitionService.Requisition startSourcing(Authentication authentication,
            @PathVariable UUID organizationId, @PathVariable UUID id) {
        return service.startSourcing((UUID) authentication.getPrincipal(), organizationId, id);
    }
}
