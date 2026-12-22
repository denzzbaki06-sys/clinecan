package com.clinecan.backend.saas;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
@Profile("saas")
@EnableScheduling
@ConditionalOnProperty(name="saas.worker", matchIfMissing=true)
class GenerationWorker {
    private final GenerationQueue queue;
    private final GenerationProvider provider;

    GenerationWorker(GenerationQueue queue, GenerationProvider provider) {
        this.queue = queue;
        this.provider = provider;
    }

    @Scheduled(fixedDelay=1000)
    public void tick() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException();
        queue.expire();
        queue.claim().ifPresent(job -> {
            GenerationProvider.Result result;
            try {
                result = provider.generate(job.prompt());
            } catch (GenerationProvider.BilledFailure failure) {
                result = failure.usage;
            } catch (RuntimeException failure) {
                queue.finish(job.id(), null);
                return;
            }
            queue.finish(job.id(), result);
        });
    }
}
