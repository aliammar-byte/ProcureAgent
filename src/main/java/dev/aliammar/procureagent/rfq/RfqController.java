package dev.aliammar.procureagent.rfq;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/organizations/{organizationId}/rfqs")
public class RfqController {
    private final RfqService service;

    public RfqController(RfqService service) { this.service = service; }

    public record CreateRequest(@NotNull UUID requisitionId, @NotNull @Future Instant submissionDeadline,
                                boolean allowPartial, @NotBlank String commercialTerms,
                                @NotEmpty List<UUID> supplierIds) { }
    public record QuoteLineRequest(@NotNull UUID rfqLineId,
                                   @NotNull @DecimalMin(value="0", inclusive=false) BigDecimal quantity,
                                   @NotNull @DecimalMin("0") BigDecimal unitPrice,
                                   @NotNull @DecimalMin("0") BigDecimal discountRate,
                                   @NotNull @DecimalMin("0") BigDecimal taxRate,
                                   boolean taxInclusive) { }
    public record QuoteRequest(@NotNull LocalDate validUntil, @Positive int deliveryDays,
                               @NotBlank String paymentTerms, @NotEmpty List<@Valid QuoteLineRequest> lines) { }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RfqService.Rfq create(Authentication authentication, @PathVariable UUID organizationId,
                                 @Valid @RequestBody CreateRequest request) {
        return service.create((UUID) authentication.getPrincipal(), organizationId, request.requisitionId(),
                request.submissionDeadline(), request.allowPartial(), request.commercialTerms(), request.supplierIds());
    }

    @GetMapping
    public List<RfqService.Rfq> list(Authentication authentication, @PathVariable UUID organizationId) {
        return service.list((UUID) authentication.getPrincipal(), organizationId);
    }

    @GetMapping("/{id}")
    public RfqService.Rfq get(Authentication authentication, @PathVariable UUID organizationId, @PathVariable UUID id) {
        return service.get((UUID) authentication.getPrincipal(), organizationId, id);
    }

    @PostMapping("/{id}/publish")
    public RfqService.Rfq publish(Authentication authentication, @PathVariable UUID organizationId, @PathVariable UUID id) {
        return service.publish((UUID) authentication.getPrincipal(), organizationId, id);
    }

    @PostMapping("/{id}/quotations")
    @ResponseStatus(HttpStatus.CREATED)
    public RfqService.Quote submitQuote(Authentication authentication, @PathVariable UUID organizationId,
                                        @PathVariable UUID id, @Valid @RequestBody QuoteRequest request) {
        var input = new RfqService.QuoteInput(request.validUntil(), request.deliveryDays(),
                request.paymentTerms(), request.lines().stream().map(line -> new RfqService.QuoteLineInput(
                        line.rfqLineId(), line.quantity(), line.unitPrice(), line.discountRate(),
                        line.taxRate(), line.taxInclusive())).toList());
        return service.submitQuote((UUID) authentication.getPrincipal(), organizationId, id, input);
    }

    @GetMapping("/{id}/quotations")
    public List<RfqService.Quote> quotes(Authentication authentication, @PathVariable UUID organizationId,
                                         @PathVariable UUID id) {
        return service.quotes((UUID) authentication.getPrincipal(), organizationId, id);
    }

    @GetMapping("/{id}/quotations/{quotationId}")
    public RfqService.Quote quote(Authentication authentication, @PathVariable UUID organizationId,
                                  @PathVariable UUID id, @PathVariable UUID quotationId) {
        return service.quote((UUID) authentication.getPrincipal(), organizationId, id, quotationId);
    }
}
