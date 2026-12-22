package com.clinecan.backend.saas;

import com.clinecan.backend.service.AgentService;
import jakarta.persistence.*;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Service
@Profile("saas")
@Transactional
public class Workspace {
    static final int GIFT = 10;
    static final int PRICE = 1;
    private final EntityManager db;
    private final PasswordEncoder passwords;
    private final AgentService agent;
    private final ObjectMapper json;

    Workspace(EntityManager db, PasswordEncoder passwords, AgentService agent, ObjectMapper json) {
        if (!"DEMO".equals(agent.generationMode())) throw new IllegalStateException("Only demo generation is allowed");
        this.db = db;
        this.passwords = passwords;
        this.agent = agent;
        this.json = json;
    }

    static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    public void register(String email, String name, String password) {
        Account user = new Account(normalize(email), name.strip(), passwords.encode(password));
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

    record Dashboard(String email, String name, String role, long balance, int cost,
                     List<Project.Summary> projects, List<CreditTransaction.Entry> history) {}

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Dashboard dashboard(String email) {
        Account user = account(email);
        var projects = db.createQuery("from Project where owner = :owner order by createdAt desc", Project.class)
                .setParameter("owner", user.id).getResultList().stream().map(Project::summary).toList();
        var history = db.createQuery("from CreditTransaction where owner = :owner order by createdAt desc", CreditTransaction.class)
                .setParameter("owner", user.id).getResultList().stream().map(CreditTransaction::entry).toList();
        return new Dashboard(email, user.displayName, user.role, db.find(CreditWallet.class, user.id).balance,
                PRICE, projects, history);
    }

    @Transactional(readOnly = true)
    public String files(String email, UUID id) {
        return db.createQuery("select files from Project where id = :id and owner = :owner", String.class)
                .setParameter("id", id).setParameter("owner", account(email).id).getResultList().stream()
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    public Project.Summary create(String email, UUID requestId, String prompt) {
        UUID owner = account(email).id;
        // Serialize retries and debits per account, including across application instances.
        CreditWallet wallet = db.find(CreditWallet.class, owner, LockModeType.PESSIMISTIC_WRITE);
        var prior = db.createQuery("from Project where owner = :owner and requestId = :key", Project.class)
                .setParameter("owner", owner).setParameter("key", requestId).getResultList().stream().findFirst();
        if (prior.isPresent()) {
            if (!prior.get().prompt.equals(prompt)) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY);
            return prior.get().summary();
        }
        wallet.debit(PRICE);
        var result = agent.run(prompt);
        if (!"COMPLETED".equals(result.status())) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
        Project project = new Project(owner, requestId, result, json.writeValueAsString(result.files()));
        db.persist(project);
        db.persist(new CreditTransaction(wallet, -PRICE, project.id));
        return project.summary();
    }
}
