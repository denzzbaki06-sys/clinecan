package com.clinecan.backend.saas;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.*;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@ActiveProfiles("saas")
@SpringBootTest(properties="saas.worker=false")
class PaymentsTest {
    @Autowired PaymentStore store;
    @Autowired Workspace workspace;
    @Autowired GenerationQueue queue;
    @Autowired GenerationProvider provider;
    @Autowired JdbcTemplate db;
    @Autowired WalletLedger ledger;
    @Autowired TransactionTemplate tx;
    private final String email = UUID.randomUUID() + "@example.org";
    private final String other = "other" + email;

    @BeforeEach void setup() {
        workspace.register(email, "Buyer", UUID.randomUUID().toString());
        workspace.register(other, "Operator", UUID.randomUUID().toString());
        db.update("update account set verified=true where email=?",email);
        db.update("update account set role='ADMIN' where email=?",other);
    }

    private void parallel(Runnable work) throws Exception {
        try (var pool = Executors.newFixedThreadPool(6)) {
            var futures = pool.invokeAll(Collections.nCopies(12, Executors.callable(work)));
            for (var task : futures) task.get(10, TimeUnit.SECONDS);
        }
    }

    @Test void repeatPurchaseAndRefundAreAtomic() throws Exception {
        UUID key = UUID.randomUUID();
        parallel(() -> store.create(email,"START",key));
        UUID id = store.create(email,"START",key).id();
        assertEquals(1,store.orders(email).size());
        assertThrows(ResponseStatusException.class, () -> store.confirm(other,id));
        assertThrows(ResponseStatusException.class, () -> store.create(other,"START",key));
        assertThrows(ResponseStatusException.class, () -> store.create(email,"PLUS",key));
        parallel(() -> store.confirm(email,id));
        assertEquals(30,workspace.dashboard(email).balance());
        parallel(() -> store.refund(other,id));
        store.confirm(email,id);
        assertEquals(10,workspace.dashboard(email).balance());
        assertEquals(3,workspace.dashboard(email).history().size());
        assertEquals("REFUNDED",store.orders(email).getFirst().get("state"));
        assertThrows(ResponseStatusException.class, () -> store.reverse(other,id,true,"duplicate"));
        assertThrows(org.springframework.dao.DataAccessException.class,
            () -> db.update("delete from payment_event where order_id=?",id));
    }

    @Test void chargebackAfterSpendOffsetsFutureCredits() {
        UUID id = store.create(email,"START",UUID.randomUUID()).id();
        store.confirm(email,id);
        db.update("update credit_wallet set balance=2 where owner=(select id from account where email=?)",email);
        store.reverse(other,id,true,id.toString());
        store.reverse(other,id,true,id.toString());
        assertEquals(0,workspace.dashboard(email).balance());
        assertEquals(18,workspace.dashboard(email).debt());
        assertThrows(ResponseStatusException.class, () -> queue.enqueue(email,UUID.randomUUID(),"test"));
        store.confirm(email,store.create(email,"START",UUID.randomUUID()).id());
        assertEquals(2,workspace.dashboard(email).balance());
        assertEquals(0,workspace.dashboard(email).debt());
    }

    @Test void webhookReplayAndUncertainRefund() throws Exception {
        AtomicInteger refunds = new AtomicInteger();
        String token = UUID.randomUUID().toString();
        String payment = "pay-" + token;
        var gateway = new MockPayments() {
            public Checkout initialize(Order order) { return new Checkout(token,null); }
            public boolean authentic(Notice notice,String signature) { return "valid".equals(signature); }
            public String verify(Order order) {
                assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
                return payment;
            }
            public boolean refund(Order order) {
                assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
                refunds.incrementAndGet();
                throw new IllegalStateException();
            }
        };
        var payments = new PaymentStore(db,tx,gateway,ledger);
        UUID id = payments.create(email,"PLUS",UUID.randomUUID()).id();
        var event = new PaymentProvider.Notice("CHECKOUT_FORM_AUTH",payment,token,id.toString(),"SUCCESS");
        assertThrows(ResponseStatusException.class, () -> payments.webhook(event,"invalid"));
        assertEquals(10,workspace.dashboard(email).balance());
        parallel(() -> payments.webhook(event,"valid"));
        assertEquals(70,workspace.dashboard(email).balance());
        assertThrows(ResponseStatusException.class, () -> payments.refund(other,id));
        payments.refund(other,id);
        assertEquals(1,refunds.get());
        assertEquals("REFUND_PENDING",payments.orders(email).getFirst().get("state"));
        payments.reverse(other,id,false,"sandbox-case");
        assertEquals(10,workspace.dashboard(email).balance());
    }

    @Test void failureBillSurvivesRefundAndUnknownUsageRemainsUnreported() {
        queue.enqueue(email, UUID.randomUUID(), "metered error");
        new GenerationWorker(queue, prompt -> { throw new GenerationProvider.BilledFailure(30,5,731); }).tick();
        queue.enqueue(email, UUID.randomUUID(), "connection error");
        new GenerationWorker(queue, prompt -> { throw new IllegalStateException(); }).tick();
        var row = queue.report().stream().filter(r -> email.equals(r.get("email"))).findFirst().orElseThrow();
        assertEquals(731,((Number)row.get("failed_cost")).longValue());
        assertEquals(1,((Number)row.get("unreported")).longValue());
        assertEquals(10,workspace.dashboard(email).balance());
    }

    @Test void cancelledAndFailedWorkCountsAgainstProviderCap() {
        var response = provider.generate("test").response();
        for (int i=0;i<10;i++) {
            var job = queue.enqueue(email, UUID.randomUUID(), "test");
            assertEquals(job.id(),queue.claim().orElseThrow().id());
            if (i%2==0) queue.cancel(email,job.id());
            queue.finish(job.id(),new GenerationProvider.Result(response, 1, 3500, 100));
            queue.finish(job.id(),new GenerationProvider.Result(response, 1, 3500, 999));
        }
        assertEquals(429,assertThrows(ResponseStatusException.class,
            () -> queue.enqueue(email,UUID.randomUUID(),"test")).getStatusCode().value());
        var usage = queue.report().stream().filter(row -> email.equals(row.get("email"))).findFirst().orElseThrow();
        assertEquals(500,((Number)usage.get("cancelled_cost")).longValue());
        assertEquals(500,((Number)usage.get("failed_cost")).longValue());
        assertEquals(10,workspace.dashboard(email).balance());
    }
}
