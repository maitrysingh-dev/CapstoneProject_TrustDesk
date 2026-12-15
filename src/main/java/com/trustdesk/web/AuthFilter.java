package com.trustdesk.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.trustdesk.config.TrustDeskProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Demo bearer-token authentication with three roles. Static assets and /health are public.
 *   support_agent   - read, triage, draft, request actions
 *   support_manager - everything above + approve/reject actions + run evals
 *   admin           - everything + ingest documents
 */
@Component
public class AuthFilter extends OncePerRequestFilter {
    public static final String ATTR = "trustdesk.auth";

    public record AuthUser(String user, String role) {}

    private final TrustDeskProperties props;
    private final ObjectMapper mapper;

    public AuthFilter(TrustDeskProperties props, ObjectMapper mapper) {
        this.props = props;
        this.mapper = mapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String p = request.getRequestURI();
        return p.equals("/") || p.equals("/health") || p.endsWith(".html") || p.endsWith(".js") || p.endsWith(".css")
                || p.endsWith(".ico") || request.getMethod().equals("OPTIONS");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String header = req.getHeader("Authorization");
        String token = header != null && header.startsWith("Bearer ") ? header.substring(7).trim() : null;
        AuthUser user = token == null ? null : resolve(token);
        if (user == null) {
            res.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            res.setContentType(MediaType.APPLICATION_JSON_VALUE);
            res.setCharacterEncoding(StandardCharsets.UTF_8.name());
            mapper.writeValue(res.getWriter(), ApiExceptionHandler.body("UNAUTHENTICATED",
                    "Missing or invalid bearer token. Send 'Authorization: Bearer <token>'.", null));
            return;
        }
        req.setAttribute(ATTR, user);
        chain.doFilter(req, res);
    }

    private AuthUser resolve(String token) {
        TrustDeskProperties.Auth a = props.auth();
        if (same(token, a.adminToken())) return new AuthUser("admin_root", "admin");
        if (same(token, a.managerToken())) return new AuthUser("manager_ravi", "support_manager");
        if (same(token, a.agentToken())) return new AuthUser("agent_asha", "support_agent");
        return null;
    }

    private static boolean same(String a, String b) {
        return b != null && !b.isBlank()
                && MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
