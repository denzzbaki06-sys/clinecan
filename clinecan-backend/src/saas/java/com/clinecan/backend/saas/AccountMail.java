package com.clinecan.backend.saas;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
@EnableAsync
@Profile("saas")
class AccountMail {
    enum Purpose { VERIFY, RESET }
    private final JdbcTemplate db;
    private final MailSender sender;
    private final PasswordEncoder passwords;
    private final TransactionTemplate tx;
    private final String from;
    private final SecureRandom random = new SecureRandom();

    AccountMail(JdbcTemplate db, MailSender sender, PasswordEncoder passwords, TransactionTemplate tx,
                @Value("${saas.mail.from}") String from) {
        this.db = db;
        this.sender = sender;
        this.passwords = passwords;
        this.tx = tx;
        this.from = from;
    }

    static String digest(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    // Account lookup and SMTP are both off the HTTP path for anonymous recovery.
    @Async
    public void requestReset(String address) {
        send(address, Purpose.RESET);
    }

    void send(String address, Purpose purpose) {
        String email = Workspace.normalize(address);
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String hash = digest(token);
        int changed = db.update("""
            insert into mail_token(owner,purpose,digest,expires_at)
            select id,?,?,now()+interval '15 minutes' from account where email=? and password_hash<>'!' and (?='RESET' or not verified)
            on conflict(owner,purpose) do update set digest=excluded.digest, expires_at=excluded.expires_at
            where mail_token.expires_at <= now()+interval '14 minutes'
            """, purpose.name(), hash, email, purpose.name());
        if (changed == 0) return;
        var mail = new SimpleMailMessage();
        mail.setFrom(from);
        mail.setTo(email);
        mail.setSubject(purpose == Purpose.VERIFY ? "ClineCan email verification" : "ClineCan password reset");
        mail.setText("ClineCan / " + purpose + " / 15 min\n" + token);
        try {
            sender.send(mail);
        } catch (MailException ignored) {
            db.update("delete from mail_token where digest=?", hash);
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("Account mail delivery failed");
        }
    }

    void consume(String token, String newPassword) {
        Purpose purpose = newPassword == null ? Purpose.VERIFY : Purpose.RESET;
        String passwordHash = newPassword == null ? null : passwords.encode(newPassword);
        tx.executeWithoutResult(status -> {
            var owners = db.queryForList("""
                delete from mail_token where digest=? and purpose=? and expires_at>now() returning owner
                """, UUID.class, digest(token), purpose.name());
            if (owners.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            if (purpose == Purpose.VERIFY) {
                db.update("update account set verified=true where id=?", owners.getFirst());
            } else {
                db.update("update account set password_hash=?,session_version=session_version+1 where id=?",
                        passwordHash, owners.getFirst());
            }
        });
    }
}
