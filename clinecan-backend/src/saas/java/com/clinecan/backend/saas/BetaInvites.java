package com.clinecan.backend.saas;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("saas")
class BetaInvites {
    private final JdbcTemplate db;
    private final boolean required;

    BetaInvites(JdbcTemplate db, Environment env) {
        this.db = db;
        required = env.acceptsProfiles(Profiles.of("staging", "production", "prod", "commercial")) ||
            env.getProperty("saas.beta.required", Boolean.class, false);
    }

    boolean required() { return required; }

    @Transactional(propagation = Propagation.MANDATORY)
    public void consume(String email, String code) {
        if (!required) return;
        if (code == null || !code.matches("[a-f0-9]{64}") || db.update("""
            update beta_invite set used_at=clock_timestamp()
            where email=? and digest=? and used_at is null and expires_at>clock_timestamp()
            """, Workspace.normalize(email), AccountMail.digest(code)) != 1)
            throw new ResponseStatusException(HttpStatus.GONE);
    }
}
