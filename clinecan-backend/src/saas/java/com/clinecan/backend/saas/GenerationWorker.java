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

    private final OpenAiResponses ai;

    GenerationWorker(GenerationQueue queue, GenerationProvider provider) {
        this(queue,provider,null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    GenerationWorker(GenerationQueue queue, GenerationProvider provider, OpenAiResponses ai) {
        this.ai = ai;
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
                var context=queue.context(job);
                result = context.isPresent() ? queue.edit(context.get(),job) : "OPENAI".equals(job.engine()) ? ai.generate(job.prompt(),job.model())
                        : provider.generate(job.prompt(),job.model());
            } catch (OpenAiResponses.InputRejected rejected) {
                queue.fail(job.id(),"INPUT_LIMIT");
                return;
            } catch (OpenAiResponses.Timeout timeout) {
                queue.fail(job.id(),"TIMEOUT");
                return;
            } catch (GenerationProvider.BilledFailure failure) {
                result = failure.usage;
            } catch (RuntimeException failure) {
                queue.fail(job.id(),"COST_UNKNOWN");
                return;
            }
            queue.finish(job.id(), result);
        });
    }
}
