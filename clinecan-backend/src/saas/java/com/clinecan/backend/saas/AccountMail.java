package com.clinecan.backend.saas;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.*;
import org.springframework.scheduling.annotation.Scheduled;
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
    private final JavaMailSender sender;
    private final PasswordEncoder passwords;
    private final TransactionTemplate tx;
    private final String from;
    private final SecureRandom random = new SecureRandom();

    AccountMail(JdbcTemplate db, JavaMailSender sender, PasswordEncoder passwords, TransactionTemplate tx,
                @Value("${saas.mail.from}") String from,
                @Value("${saas.mail.external:false}") boolean external) {
        if(sender instanceof JavaMailSenderImpl smtp) {
            var props=smtp.getJavaMailProperties();
            if(!external) {
                if(!Set.of("127.0.0.1","localhost","mailbox").contains(smtp.getHost()) || smtp.getPort()!=1025)
                    throw new IllegalStateException("External mail disabled");
            } else if(smtp.getPort()!=587 || smtp.getUsername()==null || smtp.getUsername().isBlank()
                    || smtp.getPassword()==null || smtp.getPassword().isBlank() || from.endsWith(".invalid")
                    || !props.stringPropertyNames().containsAll(Set.of("mail.smtp.starttls.required","mail.smtp.auth"))
                    || !List.of("auth","starttls.enable","starttls.required","ssl.checkserveridentity").stream()
                        .allMatch(key->"true".equals(props.getProperty("mail.smtp."+key)))
                    || props.containsKey("mail.smtp.ssl.trust") || "true".equals(props.getProperty("mail.debug")))
                throw new IllegalStateException("Secure SMTP configuration required");
        }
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

    record Attempt(UUID id,String email,boolean english,String kind,int credits) {}

    // Serialize short reservation transactions across replicas, never SMTP calls.
    private boolean capacity(){
        db.execute("select pg_advisory_xact_lock(630010)");
        return db.queryForObject("select count(*)<60 from mail_delivery where attempted_at>now()-interval '1 minute'",Boolean.class);
    }

    void send(String address, Purpose purpose) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String hash = digest(token);
        Attempt attempt=tx.execute(status->{
            if(!capacity()) return null;
            var accounts=db.query("""
                select id,email,mail_language from account a where email=? and password_hash<>'!'
                and (?='RESET' or not verified)
                and (select count(*) from mail_delivery where owner=a.id and kind=?
                     and attempted_at>now()-interval '1 hour')<5
                and not exists(select 1 from mail_delivery where owner=a.id and kind=?
                     and attempted_at>now()-interval '1 minute')
                for update
                """,(r,i)->new Attempt(r.getObject(1,UUID.class),r.getString(2),"en".equals(r.getString(3)),purpose.name(),0),
                Workspace.normalize(address),purpose.name(),purpose.name(),purpose.name());
            if(accounts.isEmpty()) return null;
            var a=accounts.getFirst();
            db.update("""
                insert into mail_token(owner,purpose,digest,expires_at) values (?,?,?,now()+interval '15 minutes')
                on conflict(owner,purpose) do update set digest=excluded.digest,expires_at=excluded.expires_at
                """,a.id,a.kind,hash);
            var id=db.queryForObject("""
                insert into mail_delivery(owner,kind,state,attempted_at) values (?,?,'SENDING',now()) returning id
                """, UUID.class,a.id,a.kind);
            return new Attempt(id,a.email,a.english,a.kind,0);
        });
        if(attempt!=null) deliver(attempt,token);
    }

    private void deliver(Attempt a,String token) {
        String result="ACCEPTED";
        try {
            sender.send(MailTemplate.render(a.kind,a.english,a.credits).message(from,a.email,token,a.english));
        } catch (MailException | jakarta.mail.MessagingException error) {
            result="FAILED";
            if(token!=null) db.update("delete from mail_token where digest=?",digest(token));
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("SMTP failure for delivery {}",a.id);
        }
        db.update("update mail_delivery set state=? where id=?",result,a.id);
    }

    @Scheduled(fixedDelay=2000)
    public void dispatch() {
        Attempt attempt=tx.execute(status->{
            if(!capacity()) return null;
            var jobs=db.query("""
                select d.id,a.email,a.mail_language,d.kind,d.credits,
                  a.password_hash<>'!' and (d.kind in ('WELCOME','SECURITY') or a.billing_mail) as allowed
                from mail_delivery d join account a on d.owner=a.id
                where d.state='QUEUED' order by d.created_at limit 1 for update of d skip locked
                """,(r,i)->new Attempt(r.getObject(1,UUID.class),r.getBoolean(6)?r.getString(2):null,
                    "en".equals(r.getString(3)),r.getString(4),r.getInt(5)));
            if(jobs.isEmpty()) return null;
            var job=jobs.getFirst();
            if(job.email==null){
                db.update("update mail_delivery set state='SKIPPED' where id=?",job.id);
                return null;
            }
            db.update("update mail_delivery set state='SENDING',attempted_at=now() where id=?",job.id);
            return job;
        });
        if(attempt!=null) deliver(attempt,null);
    }

    @Scheduled(fixedDelay=3600000)
    public void cleanup(){
        db.update("update mail_delivery set state='UNKNOWN' where state='SENDING' and attempted_at<now()-interval '10 minutes'");
        db.update("delete from mail_delivery where state not in ('QUEUED','SENDING') and created_at<now()-interval '30 days'");
        db.update("delete from mail_token where expires_at<now()");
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
            db.update("insert into mail_delivery(owner,kind) values (?,?)",owners.getFirst(),
                    purpose==Purpose.VERIFY?"WELCOME":"SECURITY");
        });
    }
}
