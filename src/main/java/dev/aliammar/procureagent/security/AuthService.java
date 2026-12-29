package dev.aliammar.procureagent.security;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.Currency;
import java.time.ZoneId;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuthService {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;

    public AuthService(JdbcTemplate jdbc, PasswordEncoder passwords) {
        this.jdbc = jdbc;
        this.passwords = passwords;
    }

    public record Session(String token, UUID userId, UUID organizationId, Instant expiresAt) { }

    @Transactional
    public Session register(String email, String password, String organizationName,
                            String currency, String timezone) {
        Currency.getInstance(currency);
        ZoneId.of(timezone);
        UUID userId = UUID.randomUUID();
        UUID organizationId = UUID.randomUUID();
        jdbc.update("INSERT INTO app_users(id,email,password_hash) VALUES (?,?,?)",
                userId, email.toLowerCase(Locale.ROOT).trim(), passwords.encode(password));
        jdbc.update("INSERT INTO organizations(id,name,base_currency,timezone) VALUES (?,?,?,?)",
                organizationId, organizationName.trim(), currency, timezone);
        jdbc.update("INSERT INTO memberships(organization_id,user_id,role) VALUES (?,?,?)",
                organizationId, userId, "OWNER");
        audit(organizationId, userId, "ORGANIZATION_CREATED", "Organization", organizationId);
        return newSession(userId, organizationId);
    }

    @Transactional
    public Session login(String email, String password) {
        List<UserRecord> users = jdbc.query(
                "SELECT id,password_hash FROM app_users WHERE lower(email) = ?",
                (rs, row) -> new UserRecord(rs.getObject("id", UUID.class), rs.getString("password_hash")),
                email.toLowerCase(Locale.ROOT).trim());
        if (users.size() != 1 || !passwords.matches(password, users.getFirst().passwordHash()))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
        UUID userId = users.getFirst().id();
        List<UUID> organizations = jdbc.query("""
                SELECT organization_id FROM memberships
                WHERE user_id = ? AND active = true ORDER BY organization_id LIMIT 1
                """, (rs, row) -> rs.getObject("organization_id", UUID.class), userId);
        if (organizations.isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "No active organization membership");
        return newSession(userId, organizations.getFirst());
    }

    @Transactional
    public void logout(UUID userId, String token) {
        jdbc.update("UPDATE auth_sessions SET revoked_at = now() WHERE user_id = ? AND token_hash = ? AND revoked_at IS NULL",
                userId, SessionToken.hash(token));
    }

    @Transactional
    public UUID createOrganization(UUID actorId, String name, String currency, String timezone) {
        UUID organizationId = UUID.randomUUID();
        jdbc.update("INSERT INTO organizations(id,name,base_currency,timezone) VALUES (?,?,?,?)",
                organizationId, name.trim(), currency, timezone);
        jdbc.update("INSERT INTO memberships(organization_id,user_id,role) VALUES (?,?,?)",
                organizationId, actorId, "OWNER");
        audit(organizationId, actorId, "ORGANIZATION_CREATED", "Organization", organizationId);
        return organizationId;
    }

    private Session newSession(UUID userId, UUID organizationId) {
        String token = SessionToken.generate();
        Instant expiresAt = Instant.now().plus(12, ChronoUnit.HOURS);
        jdbc.update("INSERT INTO auth_sessions(id,user_id,token_hash,expires_at) VALUES (?,?,?,?)",
                UUID.randomUUID(), userId, SessionToken.hash(token),
                java.sql.Timestamp.from(expiresAt));
        return new Session(token, userId, organizationId, expiresAt);
    }

    private void audit(UUID organizationId, UUID actorId, String action, String type, UUID resourceId) {
        jdbc.update("INSERT INTO audit_events(id,organization_id,actor_id,action,resource_type,resource_id) VALUES (?,?,?,?,?,?)",
                UUID.randomUUID(), organizationId, actorId, action, type, resourceId);
    }

    private record UserRecord(UUID id, String passwordHash) { }
}
