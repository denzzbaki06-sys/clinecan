package com.clinecan.backend.saas;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
class CreditTransaction {
    @Id private UUID id;
    private UUID owner;
    private long amount;
    private long balanceAfter;
    private String kind;
    private UUID projectId;
    private UUID generationId;
    private UUID orderId;
    private long debtAfter;
    private Instant createdAt;

    protected CreditTransaction() {}

    CreditTransaction(CreditWallet wallet, long delta, UUID project) {
        id = UUID.randomUUID();
        owner = wallet.owner;
        amount = delta;
        balanceAfter = wallet.balance;
        projectId = project;
        kind = project == null ? "WELCOME" : "PROJECT";
        createdAt = Instant.now();
    }

    record Entry(Instant createdAt, String kind, long amount, long balanceAfter, UUID projectId, UUID generationId, UUID orderId, long debtAfter) {}

    Entry entry() {
        return new Entry(createdAt, kind, amount, balanceAfter, projectId, generationId, orderId, debtAfter);
    }
}
