package com.clinecan.backend.saas;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties="saas.worker=false")
@ActiveProfiles({"saas","staging"})
@Transactional
class BetaTest {
    @Autowired Workspace workspace;
    @Autowired JdbcTemplate db;
    @Autowired BetaInvites invites;
    @Autowired OpenAiResponses ai;
    @Autowired PaymentProvider payments;
    private final String email = UUID.randomUUID()+"@example.org";
    private final String code = "a".repeat(64);

    @Test void stagingDefaultsAndSingleUse() {
        assertFalse(ai.enabled());
        assertEquals("DISABLED", payments.name());
        db.update("insert into beta_invite values (?,?,now()+interval '1 hour',null)", email, AccountMail.digest(code));
        workspace.register(email,"Tester","test-password-not-real",code);
        assertEquals(3,workspace.dashboard(email).balance());
        assertThrows(ResponseStatusException.class,()->invites.consume(email,code));
    }

    @Test void noInvitation() {
        assertThrows(ResponseStatusException.class,()->workspace.register(email,"Tester","test-password-not-real"));
    }

    @Test void expired() {
        db.update("insert into beta_invite values (?,?,now()-interval '1 hour',null)", email, AccountMail.digest(code));
        assertThrows(ResponseStatusException.class,()->invites.consume(email,code));
    }

    @Test void differentEmail() {
        db.update("insert into beta_invite values (?,?,now()+interval '1 hour',null)", email, AccountMail.digest(code));
        assertThrows(ResponseStatusException.class,()->invites.consume("other-"+email,code));
    }
}
