package dev.aliammar.procureagent.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.ZoneId;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/organizations")
public class OrganizationController {
    private final JdbcTemplate jdbc;
    private final AuthService auth;

    public OrganizationController(JdbcTemplate jdbc, AuthService auth) {
        this.jdbc = jdbc;
        this.auth = auth;
    }

    public record Organization(UUID id, String name, String baseCurrency, String timezone,
                               List<String> roles) { }
    public record CreateRequest(@NotBlank @Size(max = 160) String name,
                                @NotBlank @Pattern(regexp = "[A-Z]{3}") String baseCurrency,
                                @NotBlank String timezone) { }

    @GetMapping
    public List<Organization> list(Authentication authentication) {
        return jdbc.query("""
                SELECT o.id,o.name,o.base_currency,o.timezone,array_agg(m.role ORDER BY m.role) AS roles FROM organizations o
                JOIN memberships m ON m.organization_id = o.id
                WHERE m.user_id = ? AND m.active = true
                GROUP BY o.id ORDER BY o.name,o.id
                """, (rs, row) -> map(rs), authentication.getPrincipal());
    }

    @GetMapping("/{id}")
    public Organization get(Authentication authentication, @PathVariable UUID id) {
        var result = jdbc.query("""
                SELECT o.id,o.name,o.base_currency,o.timezone,array_agg(m.role ORDER BY m.role) AS roles
                FROM organizations o JOIN memberships m ON m.organization_id=o.id
                WHERE o.id = ? AND m.user_id = ? AND m.active = true
                GROUP BY o.id
                """, (rs, row) -> map(rs), id, authentication.getPrincipal());
        if (result.isEmpty()) throw new AccessDeniedException("Organization access denied");
        return result.getFirst();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Organization create(Authentication authentication, @Valid @RequestBody CreateRequest request) {
        Currency.getInstance(request.baseCurrency());
        ZoneId.of(request.timezone());
        UUID id = auth.createOrganization((UUID) authentication.getPrincipal(), request.name(),
                request.baseCurrency(), request.timezone());
        return get(authentication, id);
    }

    private static Organization map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Organization(rs.getObject("id", UUID.class), rs.getString("name"),
                rs.getString("base_currency"), rs.getString("timezone"),
                java.util.Arrays.asList((String[]) rs.getArray("roles").getArray()));
    }
}
