package com.clinecan.backend.saas;

import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
@Profile("saas")
class PaymentReconciliation {
    private final PaymentStore store;
    PaymentReconciliation(PaymentStore store) { this.store=store; }

    @Scheduled(fixedDelay=30000,initialDelay=30000)
    void retry() {
        try { store.reconcileNext(); }
        catch (ResponseStatusException ignored) {
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("Pending checkout not confirmed, retaining order");
        }
    }
}
