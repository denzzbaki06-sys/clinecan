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

@ActiveProfiles({"saas","local"})
@SpringBootTest(properties={"saas.worker=false","saas.payments.mode=mock"})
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
        assertEquals(23,workspace.dashboard(email).balance());
        parallel(() -> store.refund(other,id));
        store.confirm(email,id);
        assertEquals(3,workspace.dashboard(email).balance());
        assertEquals(3,workspace.dashboard(email).history().size());
        assertEquals("REFUNDED",store.orders(email).getFirst().get("state"));
        assertEquals(List.of("PAID","REFUNDED"),db.queryForList("select kind from mail_delivery where order_id=? order by kind",String.class,id));
        assertThrows(ResponseStatusException.class, () -> store.reverse(other,id,true,"duplicate"));
        assertThrows(org.springframework.dao.DataAccessException.class,
            () -> db.update("delete from payment_event where order_id=?",id));
    }

    @Test void billingOptOutDoesNotChangeWallet() {
        var settings=new MailPreferences(db);
        settings.update(()->email,new MailPreferences.Settings("en",false));
        UUID id=store.create(email,"START",UUID.randomUUID()).id();
        store.confirm(email,id);
        store.refund(other,id);
        settings.update(()->email,new MailPreferences.Settings("tr",true));
        assertEquals(List.of("SKIPPED","SKIPPED"),db.queryForList(
            "select state from mail_delivery where order_id=?",String.class,id));
        assertEquals(3,workspace.dashboard(email).balance());
        assertTrue(settings.get(()->other).billing());
    }

    @Test void chargebackAfterSpendOffsetsFutureCredits() {
        UUID id = store.create(email,"START",UUID.randomUUID()).id();
        store.confirm(email,id);
        UUID owner=db.queryForObject("select id from account where email=?",UUID.class,email);
        tx.executeWithoutResult(status->{
            UUID project=UUID.randomUUID();
            db.update("insert into project(id,owner,request_id,name,prompt,files,created_at) values(?,?,?,'fixture','fixture','[]',now())",
                project,owner,UUID.randomUUID());
            ledger.post(owner,"PROJECT",-21,null,project,null);
        });
        store.reverse(other,id,true,id.toString());
        store.reverse(other,id,true,id.toString());
        assertEquals(0,workspace.dashboard(email).balance());
        assertEquals(18,workspace.dashboard(email).debt());
        assertThrows(ResponseStatusException.class, () -> queue.enqueue(email,UUID.randomUUID(),"test"));
        store.confirm(email,store.create(email,"START",UUID.randomUUID()).id());
        assertEquals(2,workspace.dashboard(email).balance());
        assertEquals(0,workspace.dashboard(email).debt());
        assertEquals(2L,db.queryForObject("select sum(amount) from credit_transaction where owner=?",Long.class,owner));
    }

    @Test void sandboxFailureAndRacingSignedNotificationsSettleOnce() throws Exception {
        String secret = UUID.randomUUID().toString();
        String payment = Long.toString(ThreadLocalRandom.current().nextLong(1,Long.MAX_VALUE));
        var refunds = new AtomicInteger();
        var gateway = new IyzicoSandbox("test", secret, "https://example.org/api/saas/payments/callback") {
            public Checkout initialize(Order order) { return new Checkout(order.id().toString(), null); }
            public String verify(Order order) { return payment; }
            public boolean refund(Order order) { refunds.incrementAndGet(); return true; }
            void notifyStore(PaymentStore payments, UUID id, String state) {
                var notice = new Notice("CHECKOUT_FORM_AUTH",payment,id.toString(),id.toString(),state);
                String signature = new com.iyzipay.model.CheckoutForm().generateSignature(secret,
                    List.of(secret + notice.iyziEventType() + payment + id + id + state));
                payments.webhook(notice, signature);
            }
        };
        var payments = new PaymentStore(db,tx,gateway,ledger);
        UUID declined = payments.create(email,"START",UUID.randomUUID()).id();
        gateway.notifyStore(payments,declined,"FAILURE");
        payments.callback(declined.toString());
        assertEquals("FAILED",payments.orders(email).getFirst().get("state"));
        assertEquals(3,workspace.dashboard(email).balance());
        UUID paid = payments.create(email,"START",UUID.randomUUID()).id();
        AtomicInteger count = new AtomicInteger();
        parallel(() -> {
            if (count.incrementAndGet()%2 == 0) payments.callback(paid.toString());
            else gateway.notifyStore(payments,paid,"SUCCESS");
        });
        assertEquals(23,workspace.dashboard(email).balance());
        parallel(() -> payments.refund(other,paid));
        gateway.notifyStore(payments,paid,"SUCCESS");
        assertEquals(1,refunds.get());
        assertEquals(3,workspace.dashboard(email).balance());
        assertEquals(3,workspace.dashboard(email).history().size());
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
        assertEquals(3,workspace.dashboard(email).balance());
        parallel(() -> payments.webhook(event,"valid"));
        assertEquals(63,workspace.dashboard(email).balance());
        assertThrows(ResponseStatusException.class, () -> payments.refund(other,id));
        payments.refund(other,id);
        assertEquals(1,refunds.get());
        assertEquals("REFUND_PENDING",payments.orders(email).getFirst().get("state"));
        payments.reverse(other,id,false,"sandbox-case");
        assertEquals(3,workspace.dashboard(email).balance());
    }

    @Test void failureBillSurvivesRefundAndUnknownUsageRemainsUnreported() {
        queue.enqueue(email, UUID.randomUUID(), "metered error");
        new GenerationWorker(queue, prompt -> { throw new GenerationProvider.BilledFailure(30,5,731); }).tick();
        queue.enqueue(email, UUID.randomUUID(), "connection error");
        new GenerationWorker(queue, prompt -> { throw new IllegalStateException(); }).tick();
        var row = queue.report().stream().filter(r -> email.equals(r.get("email"))).findFirst().orElseThrow();
        assertEquals(731,((Number)row.get("failed_cost")).longValue());
        assertEquals(1,((Number)row.get("unreported")).longValue());
        assertEquals(3,workspace.dashboard(email).balance());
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
        assertEquals(3,workspace.dashboard(email).balance());
    }

    @Test void pendingCheckoutReconcilesOnlyAfterProviderConfirmation() {
        AtomicInteger checks = new AtomicInteger();
        var gateway = new MockPayments() {
            public String name() { return "IYZICO_SANDBOX"; }
            public String verify(Order order) {
                assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
                if (checks.incrementAndGet()==1) throw new IllegalStateException();
                return order.id().toString();
            }
        };
        var payments = new PaymentStore(db,tx,gateway,ledger);
        UUID id = payments.create(email,"START",UUID.randomUUID()).id();
        payments.reconcileNext();
        assertEquals(0,checks.get());
        db.update("update payment_order set next_check=now() where id=?",id);
        assertThrows(ResponseStatusException.class,payments::reconcileNext);
        assertEquals(3,workspace.dashboard(email).balance());
        db.update("update payment_order set next_check=now() where id=?",id);
        payments.reconcileNext();
        payments.reconcileNext();
        assertEquals(2,checks.get());
        assertEquals(23,workspace.dashboard(email).balance());
    }

    @Test void timeoutRetainsMaximumExposureUntilLateBill() {
        db.update("update account set daily_micros=? where email=?",ModelRate.ECONOMY.maximum(),email);
        var job = queue.enqueue(email,UUID.randomUUID(),"test",ModelRate.ECONOMY);
        queue.claim();
        queue.fail(job.id(),"TIMEOUT");
        assertEquals(3,workspace.dashboard(email).balance());
        assertEquals("TIMEOUT",queue.list(email).getFirst().failureReason());
        assertThrows(ResponseStatusException.class, () -> queue.enqueue(email,UUID.randomUUID(),"again",ModelRate.ECONOMY));
        queue.finish(job.id(),new GenerationProvider.Result(null,0,0,0,0,ModelRate.ECONOMY));
        var next = queue.enqueue(email,UUID.randomUUID(),"retry",ModelRate.ECONOMY);
        queue.cancel(email,next.id());
    }

    @Test void systemReservationSerializesDifferentOwners() throws Exception {
        db.update("update account set verified=true where email=?",other);
        long prior = db.queryForObject("select daily_micros from system_budget",Long.class);
        long exposure = db.queryForObject("""
            select coalesce(sum(coalesce(i.billed_micros,provider_micros,provider_max,max_micros)),0) from generation g left join provider_invoice i on i.job=g.id
            where started_at>=date_trunc('day',now(),'UTC') or
              (provider_micros is null and i.job is null and (started_at is not null or state='QUEUED'))
            """,Long.class);
        db.update("update system_budget set daily_micros=?",exposure+ModelRate.ECONOMY.maximum());
        try (var pool = Executors.newFixedThreadPool(2)) {
            var successes = new AtomicInteger();
            List<Callable<Void>> calls = new ArrayList<>();
            for (String actor : List.of(email,other)) calls.add(() -> {
                try {
                    queue.enqueue(actor,UUID.randomUUID(),"test",ModelRate.ECONOMY);
                    successes.incrementAndGet();
                } catch (ResponseStatusException ex) { assertEquals(429,ex.getStatusCode().value()); }
                return null;
            });
            for (var f : pool.invokeAll(calls)) f.get();
            assertEquals(1,successes.get());
        } finally {
            db.update("update system_budget set daily_micros=?",prior);
            for (String actor : List.of(email,other))
                for (var job : queue.list(actor)) queue.cancel(actor,job.id());
        }
    }

    @Test void advancedQuoteAndLateUsageSettleOnlyOnce() {
        store.confirm(email,store.create(email,"START",UUID.randomUUID()).id());
        var job = queue.enqueue(email,UUID.randomUUID(),"app",ModelRate.ADVANCED);
        assertEquals(46240,job.maxMicros());
        assertEquals(12,job.reserved());
        assertEquals(11,workspace.dashboard(email).balance());
        queue.claim();
        var result = new GenerationProvider.Result(provider.generate("app").response(),3000,1000,18000,2000,ModelRate.ADVANCED);
        queue.finish(job.id(),result);
        queue.finish(job.id(),result);
        var done = queue.list(email).getFirst();
        assertEquals(2000,done.cachedTokens());
        assertEquals(5,done.charged());
        assertEquals(18,workspace.dashboard(email).balance());
    }

    @Test void monthlyProviderCapPreventsDispatchBeforeReservation() {
        db.update("update account set monthly_micros=? where email=?",ModelRate.ADVANCED.maximum()-1,email);
        assertEquals(429,assertThrows(ResponseStatusException.class,
                () -> queue.enqueue(email,UUID.randomUUID(),"app",ModelRate.ADVANCED)).getStatusCode().value());
        assertTrue(queue.list(email).isEmpty());
        assertEquals(3,workspace.dashboard(email).balance());
    }

    @Autowired Finance finance;

    @Test void priceChangesDoNotRepriceReservedWork() {
        assertThrows(ResponseStatusException.class,()->queue.enqueue(email,UUID.randomUUID(),"app",ModelRate.ECONOMY,1));
        var job=queue.enqueue(email,UUID.randomUUID(),"app",ModelRate.ECONOMY,3);
        try {
            finance.update(new Finance.Settings("ECONOMY",1500,150,9000,0,0));
            assertEquals(6,ModelRate.options(db).getFirst().credits());
            assertEquals(job.id(),queue.claim().orElseThrow().id());
            queue.finish(job.id(),new GenerationProvider.Result(provider.generate("app").response(),1000,1000,5250,0,ModelRate.ECONOMY));
            assertEquals(5250,queue.list(email).getFirst().costMicros());
            assertEquals(1,workspace.dashboard(email).balance());
        } finally {
            finance.update(new Finance.Settings("ECONOMY",750,75,4500,0,0));
        }
    }

    @Test void proLimitsFollowPaymentAndReversal() {
        var id=store.create(email,"PRO",UUID.randomUUID()).id();
        store.confirm(email,id);
        assertEquals(54990,db.queryForObject("select price_kurus from payment_order where id=?",Integer.class,id));
        String query="select monthly from package_limits join account using(id) where email=?";
        assertEquals(150L,db.queryForObject(query,Long.class,email));
        store.refund(other,id);
        assertEquals(100L,db.queryForObject(query,Long.class,email));
    }

    @Test void staleCheckoutIsRejectedBeforeProviderAndFullStackStaysData() {
        assertThrows(ResponseStatusException.class,
            () -> store.create(email,"START",UUID.randomUUID(),20,1990));
        assertTrue(store.orders(email).isEmpty());
        var demo=provider.generate("[FULLSTACK] tasks",ModelRate.ECONOMY);
        assertEquals(List.of("index.html","style.css","app.js","server.mjs"),
            demo.response().files().stream().map(file->file.path()).toList());
        assertTrue(demo.credits()<=3);
    }

    @Test void markupDoesNotChangeMeteredProviderUsage() {
        store.confirm(email,store.create(email,"START",UUID.randomUUID()).id());
        try {
            finance.update(new Finance.Settings("ECONOMY",1500,150,9000,0,0));
            var job=queue.enqueue(email,UUID.randomUUID(),"app",ModelRate.ECONOMY,6);
            assertEquals(job.id(),queue.claim().orElseThrow().id());
            queue.finish(job.id(),new GenerationProvider.Result(provider.generate("app").response(),
                1000,1000,5250,0,ModelRate.ECONOMY));
            var done=queue.list(email).getFirst();
            assertEquals(10500,done.costMicros());
            assertEquals(5250L,done.providerMicros());
            assertEquals(3,done.charged());
            assertEquals(3,ModelRate.options(db).getFirst().estimated());
        } finally {
            finance.update(new Finance.Settings("ECONOMY",750,75,4500,0,0));
        }
    }

    @Autowired SpendGuard guard;

    @Test
    void recordedInvoiceCannotChargeWalletOrBeAppliedTwice() {
        var job = queue.enqueue(email,UUID.randomUUID(),"app",ModelRate.ECONOMY);
        queue.claim().orElseThrow();
        queue.finish(job.id(),null);
        var receipt = new Finance.Invoice(job.id(), "fixture-"+job.id(), 3500L);
        assertThrows(ResponseStatusException.class,()->finance.reconcile(receipt));
        db.update("update generation set engine='OPENAI' where id=?",job.id());
        long balance = workspace.dashboard(email).balance();
        finance.reconcile(receipt);
        assertEquals(3500L,db.queryForObject("select billed_micros from provider_invoice where job=?",Long.class,job.id()));
        assertEquals(balance,workspace.dashboard(email).balance());
        tx.executeWithoutResult(status -> assertFalse(guard.betaAllows(4000000)));
        assertThrows(ResponseStatusException.class,()->finance.reconcile(receipt));
    }
}
