package dev.aliammar.procureagent.security;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MembershipService {
    private final JdbcTemplate jdbc;

    public MembershipService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Invitation(UUID id, UUID organizationId, String email, String role,
                             UUID supplierId, String token, Instant expiresAt) { }
    public record Member(UUID userId, String email, String role) { }

    @Transactional
    public Invitation invite(UUID actor, UUID organization, String email, String role, UUID supplierId) {
        requireOwner(actor, organization);
        if (!List.of("OWNER", "PROCUREMENT_MANAGER", "REQUESTER", "APPROVER",
                "FINANCE_OFFICER", "RECEIVING_OFFICER", "AUDITOR", "SUPPLIER").contains(role))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid role");
        if (role.equals("SUPPLIER")) {
            if (supplierId == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Supplier ID required");
            Integer count = jdbc.queryForObject("SELECT count(*) FROM suppliers WHERE organization_id=? AND id=?",
                    Integer.class, organization, supplierId);
            if (count == null || count == 0)
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Supplier not found");
        } else if (supplierId != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Supplier ID is only valid for supplier role");
        }
        UUID id = UUID.randomUUID();
        String token = SessionToken.generate();
        Instant expires = Instant.now().plus(7, ChronoUnit.DAYS);
        jdbc.update("""
                INSERT INTO organization_invitations(id,organization_id,email,role,supplier_id,token_hash,invited_by,expires_at)
                VALUES (?,?,?,?,?,?,?,?)
                """, id, organization, email.toLowerCase(Locale.ROOT).trim(), role,
                supplierId, SessionToken.hash(token), actor, Timestamp.from(expires));
        audit(organization, actor, "MEMBER_INVITED", id);
        return new Invitation(id, organization, email.toLowerCase(Locale.ROOT).trim(), role,
                supplierId, token, expires);
    }

    @Transactional
    public Member accept(UUID actor, String token) {
        var invitations = jdbc.query("""
                SELECT i.id,i.organization_id,i.email,i.role,i.supplier_id,u.email AS actor_email
                FROM organization_invitations i CROSS JOIN app_users u
                WHERE i.token_hash=? AND u.id=? AND i.accepted_at IS NULL AND i.revoked_at IS NULL
                AND i.expires_at>now()
                FOR UPDATE OF i
                """, (rs, row) -> new PendingInvitation(rs.getObject("id", UUID.class),
                rs.getObject("organization_id", UUID.class), rs.getString("email"),
                rs.getString("role"), rs.getObject("supplier_id", UUID.class),
                rs.getString("actor_email")), SessionToken.hash(token), actor);
        if (invitations.size() != 1)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Invitation unavailable");
        var invitation = invitations.getFirst();
        if (!invitation.email().equalsIgnoreCase(invitation.actorEmail()))
            throw new AccessDeniedException("Invitation belongs to another email");
        jdbc.update("""
                INSERT INTO memberships(organization_id,user_id,role,active) VALUES (?,?,?,true)
                ON CONFLICT (organization_id,user_id,role) DO UPDATE SET active=true
                """, invitation.organizationId(), actor, invitation.role());
        if (invitation.supplierId() != null) {
            jdbc.update("""
                    INSERT INTO supplier_accounts(organization_id,supplier_id,user_id) VALUES (?,?,?)
                    ON CONFLICT DO NOTHING
                    """, invitation.organizationId(), invitation.supplierId(), actor);
        }
        jdbc.update("UPDATE organization_invitations SET accepted_at=now() WHERE id=?", invitation.id());
        audit(invitation.organizationId(), actor, "MEMBER_JOINED", actor);
        return new Member(actor, invitation.actorEmail(), invitation.role());
    }

    @Transactional(readOnly = true)
    public List<Member> members(UUID actor, UUID organization) {
        requireOwner(actor, organization);
        return jdbc.query("""
                SELECT m.user_id,u.email,m.role FROM memberships m JOIN app_users u ON u.id=m.user_id
                WHERE m.organization_id=? AND m.active=true ORDER BY u.email,m.role
                """, (rs, row) -> new Member(rs.getObject("user_id", UUID.class),
                rs.getString("email"), rs.getString("role")), organization);
    }

    @Transactional
    public void remove(UUID actor, UUID organization, UUID userId, String role) {
        requireOwner(actor, organization);
        jdbc.queryForObject("SELECT id FROM organizations WHERE id=? FOR UPDATE", UUID.class, organization);
        requireOwner(actor, organization);
        if (role.equals("OWNER")) {
            Integer count = jdbc.queryForObject("""
                    SELECT count(*) FROM memberships WHERE organization_id=? AND role='OWNER' AND active=true
                    """, Integer.class, organization);
            if (count == null || count <= 1)
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Cannot remove final owner");
        }
        int changed = jdbc.update("""
                UPDATE memberships SET active=false WHERE organization_id=? AND user_id=? AND role=? AND active=true
                """, organization, userId, role);
        if (changed != 1) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Membership not found");
        audit(organization, actor, "MEMBER_REMOVED", userId);
    }

    private void requireOwner(UUID actor, UUID organization) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM memberships WHERE organization_id=? AND user_id=? AND role='OWNER' AND active=true
                """, Integer.class, organization, actor);
        if (count == null || count == 0) throw new AccessDeniedException("Owner permission required");
    }

    private void audit(UUID organization, UUID actor, String action, UUID resource) {
        jdbc.update("INSERT INTO audit_events(id,organization_id,actor_id,action,resource_type,resource_id) VALUES (?,?,?,?,?,?)",
                UUID.randomUUID(), organization, actor, action, "Membership", resource);
    }

    private record PendingInvitation(UUID id, UUID organizationId, String email, String role,
                                     UUID supplierId, String actorEmail) { }
}
