package dev.aliammar.procureagent.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MembershipController {
    private final MembershipService service;

    public MembershipController(MembershipService service) { this.service = service; }

    public record InviteRequest(@NotBlank @Email String email, @NotBlank String role, UUID supplierId) { }
    public record AcceptRequest(@NotBlank String token) { }

    @PostMapping("/api/organizations/{organizationId}/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    public MembershipService.Invitation invite(Authentication authentication, @PathVariable UUID organizationId,
                                               @Valid @RequestBody InviteRequest request) {
        return service.invite((UUID) authentication.getPrincipal(), organizationId,
                request.email(), request.role(), request.supplierId());
    }

    @PostMapping("/api/invitations/accept")
    public MembershipService.Member accept(Authentication authentication, @Valid @RequestBody AcceptRequest request) {
        return service.accept((UUID) authentication.getPrincipal(), request.token());
    }

    @GetMapping("/api/organizations/{organizationId}/members")
    public List<MembershipService.Member> members(Authentication authentication, @PathVariable UUID organizationId) {
        return service.members((UUID) authentication.getPrincipal(), organizationId);
    }

    @DeleteMapping("/api/organizations/{organizationId}/members/{userId}/roles/{role}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(Authentication authentication, @PathVariable UUID organizationId,
                       @PathVariable UUID userId, @PathVariable String role) {
        service.remove((UUID) authentication.getPrincipal(), organizationId, userId, role);
    }
}
