package com.clinecan.backend.saas;

import jakarta.persistence.*;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("saas")
@Transactional
public class Workspace {
    static final int GIFT = 3;
    private final EntityManager db;
    private final PasswordEncoder passwords;
    private final GenerationQueue queue;

    private final BetaInvites invites;

    Workspace(EntityManager db, PasswordEncoder passwords, GenerationQueue queue, BetaInvites invites) {
        this.invites = invites;
        this.queue = queue;
        this.db = db;
        this.passwords = passwords;
    }

    static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    public void register(String email, String name, String password) {
        register(email, name, password, null);
    }

    public void register(String email, String name, String password, String invitation) {
        register(email,name,password,invitation,"tr");
    }

    public void register(String email,String name,String password,String invitation,String language) {
        invites.consume(email, invitation);
        Account user = new Account(normalize(email), name.strip(), passwords.encode(password));
        user.mailLanguage="en".equals(language)?"en":"tr";
        db.persist(user);
        CreditWallet wallet = new CreditWallet(user.id, GIFT);
        db.persist(wallet);
        db.persist(new CreditTransaction(wallet, GIFT, null));
    }

    private Account account(String email) {
        return db.createQuery("from Account where email = :email", Account.class)
                .setParameter("email", email).getSingleResult();
    }

    public void rename(String email, String name) {
        account(email).displayName = name.strip();
    }

    record Dashboard(String email, String name, String role, long balance, long debt, boolean verified, int reserve, List<GenerationQueue.Job> jobs,
                     List<Project.Summary> projects, List<CreditTransaction.Entry> history) {}

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Dashboard dashboard(String email) {
        Account user = account(email);
        var projects = db.createQuery("from Project where erased=false and owner = :owner order by createdAt desc", Project.class)
                .setParameter("owner", user.id).getResultList().stream().map(Project::summary).toList();
        var history = db.createQuery("from CreditTransaction where owner = :owner order by createdAt desc", CreditTransaction.class)
                .setParameter("owner", user.id).getResultList().stream().map(CreditTransaction::entry).toList();
        return new Dashboard(email, user.displayName, user.role, db.find(CreditWallet.class, user.id).balance,
                db.find(CreditWallet.class, user.id).debt, user.verified, GenerationQueue.HOLD, queue.list(email), projects, history);
    }

    @Transactional(readOnly = true)
    public String files(String email, UUID id) {
        return db.createQuery("select files from Project where erased=false and id = :id and owner = :owner", String.class)
                .setParameter("id", id).setParameter("owner", account(email).id).getResultList().stream()
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
