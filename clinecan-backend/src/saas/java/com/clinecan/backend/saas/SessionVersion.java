package com.clinecan.backend.saas;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.web.filter.OncePerRequestFilter;

final class SessionVersion extends OncePerRequestFilter {
    static final class Principal extends User {
        final long version;
        final java.util.UUID owner;
        Principal(Account account) {
            super(account.email, account.passwordHash, AuthorityUtils.createAuthorityList("ROLE_" + account.role));
            owner = account.id; version = account.sessionVersion;
        }
    }

    private final JdbcTemplate db;

    SessionVersion(JdbcTemplate db) {
        this.db = db;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Principal principal &&
                !db.queryForObject("select exists(select 1 from account where id=? and email=? and session_version=?)",
                        Boolean.class,principal.owner, principal.getUsername(), principal.version)) {
            SecurityContextHolder.clearContext();
            var session = request.getSession(false);
            if (session != null) session.invalidate();
            response.setStatus(401);
            return;
        }
        chain.doFilter(request, response);
    }
}
