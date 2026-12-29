package dev.aliammar.procureagent.supplier;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/organizations/{organizationId}/suppliers")
public class SupplierController {
    private final SupplierService service;

    public SupplierController(SupplierService service) { this.service = service; }

    public record CreateRequest(@NotBlank @Size(max = 200) String legalName,
                                @Size(max = 200) String tradingName,
                                @NotBlank @Email String contactEmail,
                                @NotBlank String category,
                                @NotBlank @Pattern(regexp = "[A-Z]{2}") String countryCode) { }
    public record Reason(@NotBlank String reason) { }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SupplierService.Supplier create(Authentication authentication, @PathVariable UUID organizationId,
                                           @Valid @RequestBody CreateRequest request) {
        return service.create((UUID) authentication.getPrincipal(), organizationId,
                request.legalName(), request.tradingName(), request.contactEmail(),
                request.category(), request.countryCode());
    }

    @GetMapping
    public List<SupplierService.Supplier> list(Authentication authentication, @PathVariable UUID organizationId,
                                               @RequestParam(defaultValue = "20") int limit,
                                               @RequestParam(defaultValue = "0") int offset) {
        return service.list((UUID) authentication.getPrincipal(), organizationId, limit, offset);
    }

    @GetMapping("/{id}")
    public SupplierService.Supplier get(Authentication authentication, @PathVariable UUID organizationId,
                                        @PathVariable UUID id) {
        return service.get((UUID) authentication.getPrincipal(), organizationId, id);
    }

    @PostMapping(value = "/{id}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public SupplierService.Document upload(Authentication authentication, @PathVariable UUID organizationId,
                                           @PathVariable UUID id, @RequestPart("file") MultipartFile file,
                                           @RequestParam LocalDate expiresOn) throws IOException {
        return service.uploadRegistration((UUID) authentication.getPrincipal(), organizationId, id,
                file.getOriginalFilename(), file.getBytes(), expiresOn);
    }

    @PostMapping("/{id}/documents/{documentId}/review")
    public SupplierService.Document review(Authentication authentication, @PathVariable UUID organizationId,
                                           @PathVariable UUID id, @PathVariable UUID documentId) {
        return service.reviewDocument((UUID) authentication.getPrincipal(), organizationId, id, documentId);
    }

    @GetMapping("/{id}/documents")
    public List<SupplierService.Document> documents(Authentication authentication, @PathVariable UUID organizationId,
                                                    @PathVariable UUID id) {
        return service.documents((UUID) authentication.getPrincipal(), organizationId, id);
    }

    @GetMapping("/{id}/documents/{documentId}/download")
    public ResponseEntity<byte[]> download(Authentication authentication, @PathVariable UUID organizationId,
                                           @PathVariable UUID id, @PathVariable UUID documentId) {
        byte[] content = service.download((UUID) authentication.getPrincipal(), organizationId, id, documentId);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=registration.pdf")
                .body(content);
    }

    @PostMapping("/{id}/activate")
    public SupplierService.Supplier activate(Authentication authentication, @PathVariable UUID organizationId,
                                             @PathVariable UUID id, @Valid @RequestBody Reason reason) {
        return service.activate((UUID) authentication.getPrincipal(), organizationId, id, reason.reason());
    }

    @PostMapping("/{id}/suspend")
    public SupplierService.Supplier suspend(Authentication authentication, @PathVariable UUID organizationId,
                                            @PathVariable UUID id, @Valid @RequestBody Reason reason) {
        return service.suspend((UUID) authentication.getPrincipal(), organizationId, id, reason.reason());
    }
}
