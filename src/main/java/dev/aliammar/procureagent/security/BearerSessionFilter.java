package dev.aliammar.procureagent.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

public class BearerSessionFilter extends OncePerRequestFilter {
    private final JdbcTemplate jdbc;

    public BearerSessionFilter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            try {
                String hash = SessionToken.hash(header.substring(7));
                var users = jdbc.query("""
                        SELECT user_id FROM auth_sessions
                        WHERE token_hash = ? AND revoked_at IS NULL AND expires_at > now()
                        """, (rs, row) -> rs.getObject("user_id", UUID.class), hash);
                if (users.size() == 1) {
                    var authentication = UsernamePasswordAuthenticationToken.authenticated(
                            users.getFirst(), null, java.util.List.of());
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                }
            } catch (IllegalArgumentException ignored) {
                // Malformed credentials remain unauthenticated.
            }
        }
        try {
            chain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
