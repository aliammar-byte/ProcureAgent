package dev.aliammar.procureagent.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService service;

    public AuthController(AuthService service) {
        this.service = service;
    }

    public record RegisterRequest(@NotBlank @Email String email,
                                  @NotBlank @Size(min = 12, max = 128) String password,
                                  @NotBlank @Size(max = 160) String organizationName,
                                  @NotBlank @Pattern(regexp = "[A-Z]{3}") String baseCurrency,
                                  @NotBlank String timezone) { }
    public record LoginRequest(@NotBlank @Email String email, @NotBlank String password) { }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthService.Session register(@Valid @RequestBody RegisterRequest request) {
        return service.register(request.email(), request.password(), request.organizationName(),
                request.baseCurrency(), request.timezone());
    }

    @PostMapping("/login")
    public AuthService.Session login(@Valid @RequestBody LoginRequest request) {
        return service.login(request.email(), request.password());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(Authentication authentication, @RequestHeader("Authorization") String authorization) {
        service.logout((UUID) authentication.getPrincipal(), authorization.substring(7));
    }
}
