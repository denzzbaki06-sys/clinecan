package com.clinecan.backend.saas;

import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;
import static com.clinecan.backend.saas.PaymentProvider.*;

@Service
@Profile("saas")
class PaymentStore {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final PaymentProvider provider;
    private final WalletLedger ledger;

    PaymentStore(JdbcTemplate db, TransactionTemplate tx, PaymentProvider provider, WalletLedger ledger) {
        this.db = db;
        this.tx = tx;
        this.provider = provider;
        this.ledger = ledger;
    }

    record Session(UUID id, String state, String provider, String url) {}
    private static final RowMapper<Order> ORDER = (r,i) -> new Order(
        r.getObject("id", UUID.class), r.getObject("owner", UUID.class), r.getObject("request_id", UUID.class),
        r.getString("sku"), r.getInt("credits"), r.getInt("price_kurus"), r.getString("provider"),
        r.getString("state"), r.getString("checkout_token"), r.getString("checkout_url"), r.getString("payment_id"));

    private Order find(String condition, Object... args) {
        return db.query("select * from payment_order where " + condition, ORDER, args).stream()
            .findFirst().orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    private Order lock(UUID id) { return find("id=? for update", id); }

    private UUID user(String email) {
        return db.queryForObject("select id from account where email=?", UUID.class, email);
    }

    private void event(UUID id, String kind, UUID actor, String reference) {
        db.update("insert into payment_event(order_id,kind,actor,reference) values (?,?,?,?)", id, kind, actor, reference);
        if (Set.of("PAID","REFUNDED","CHARGEBACK").contains(kind))
            db.update("""
                insert into mail_delivery(owner,kind,order_id,credits,state)
                select p.owner,?,p.id,p.credits,case when a.billing_mail then 'QUEUED' else 'SKIPPED' end
                from payment_order p join account a on a.id=p.owner where p.id=?
                """,kind,id);
    }

    Map<String,Object> catalog() {
        return Map.of("provider", provider.name(), "packs", db.queryForList("""
            select sku,title,credits,price_kurus from credit_pack where active order by price_kurus
            """));
    }

    Session create(String email, String sku, UUID request) {
        return create(email,sku,request,null,null);
    }

    Session create(String email,String sku,UUID request,Integer credits,Integer price) {
        if (db.queryForObject("select paused from system_budget where id=1",Boolean.class)) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        if ("DISABLED".equals(provider.name())) throw new ResponseStatusException(FORBIDDEN);
        UUID owner = user(email);
        UUID id = UUID.randomUUID();
        Order order = tx.execute(status -> {
            WorkspaceQuota.lock(db,email);
            if (!db.queryForObject("select verified from account where id=?", Boolean.class, owner))
                throw new ResponseStatusException(FORBIDDEN);
            int created = db.update("""
                insert into payment_order(id,owner,request_id,sku,credits,price_kurus,provider,state)
                select ?,?,?,sku,credits,price_kurus,?,'CREATING' from credit_pack where active and sku=?
                on conflict(owner,request_id) do nothing
                """, id, owner, request, provider.name(), sku);
            if (created == 1) event(id, "CREATING", owner, null);
            Order saved = find("owner=? and request_id=?", owner, request);
            if ((credits!=null && credits!=saved.credits()) || (price!=null && price!=saved.priceKurus()))
                throw new ResponseStatusException(CONFLICT);
            if (!saved.sku().equals(sku) || !saved.provider().equals(provider.name()))
                throw new ResponseStatusException(CONFLICT);
            return saved;
        });
        if (!order.id().equals(id)) return session(order);
        Checkout checkout;
        try {
            checkout = provider.initialize(order);
        } catch (RuntimeException e) {
            tx.executeWithoutResult(status -> {
                db.update("update payment_order set state='FAILED' where id=?", id);
                event(id, "FAILED", null, null);
            });
            throw new ResponseStatusException(BAD_GATEWAY);
        }
        return tx.execute(status -> {
            db.update("update payment_order set state='PENDING',checkout_token=?,checkout_url=? where id=?",
                    checkout.token(), checkout.url(), id);
            event(id, "PENDING", null, null);
            return session(lock(id));
        });
    }

    private Session session(Order order) {
        return new Session(order.id(), order.state(), order.provider(),
                "PENDING".equals(order.state()) ? order.url() : null);
    }

    void confirm(String email, UUID id) {
        settle(find("id=? and owner=? and provider=?", id, user(email), provider.name()), null);
    }

    // A short lease prevents replicas from repeatedly fetching the same pending checkout.
    void reconcileNext() {
        if (!"IYZICO_SANDBOX".equals(provider.name())) return;
        var due = db.query("""
            update payment_order set checks=checks+1,
                next_check=clock_timestamp()+least(checks+1,12)*interval '5 minutes'
            where id=(select id from payment_order where state='PENDING' and provider=?
                and checkout_token is not null and next_check<=now() and checks<24
                order by next_check for update skip locked limit 1) returning *
            """,ORDER,provider.name());
        if (!due.isEmpty()) settle(due.getFirst(),null);
    }

    void adminCheck(UUID id) {
        if (!"IYZICO_SANDBOX".equals(provider.name())) throw new ResponseStatusException(FORBIDDEN);
        settle(find("id=? and provider=?",id,provider.name()),null);
    }

    void callback(String token) {
        if (!"IYZICO_SANDBOX".equals(provider.name())) throw new ResponseStatusException(FORBIDDEN);
        settle(find("checkout_token=? and provider=?", token, provider.name()), null);
    }

    void webhook(Notice notice, String signature) {
        if (!provider.authentic(notice, signature)) throw new ResponseStatusException(FORBIDDEN);
        Order order = find("checkout_token=? and provider=?", notice.token(), provider.name());
        if (!order.id().toString().equals(notice.paymentConversationId())) throw new ResponseStatusException(CONFLICT);
        if ("SUCCESS".equals(notice.status())) {
            settle(order, notice.iyziPaymentId());
        } else {
            tx.executeWithoutResult(status -> {
                if ("PENDING".equals(lock(order.id()).state())) {
                    db.update("update payment_order set state='FAILED',checkout_url=null where id=?", order.id());
                    event(order.id(), "FAILED", null, notice.iyziPaymentId());
                }
            });
        }
    }

    private void settle(Order order, String expected) {
        if (!"PENDING".equals(order.state())) return;
        String payment;
        try {
            payment = provider.verify(order);
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(BAD_GATEWAY);
        }
        if (payment == null || payment.isBlank() || (expected != null && !expected.equals(payment)))
            throw new ResponseStatusException(CONFLICT);
        tx.executeWithoutResult(status -> {
            Order current = lock(order.id());
            if (!"PENDING".equals(current.state())) return;
            db.update("""
                update payment_order set state='PAID',payment_id=?,paid_at=clock_timestamp(),checkout_url=null
                where id=?
                """, payment, order.id());
            ledger.post(order.owner(), "PURCHASE", order.credits(), null, null, order.id());
            event(order.id(), "PAID", null, payment);
        });
    }

    // Claim before the outbound call. An ambiguous refund stays pending for operator reconciliation.
    void refund(String admin, UUID id) {
        UUID actor = user(admin);
        Order order = tx.execute(status -> {
            Order current = lock(id);
            if ("REFUNDED".equals(current.state()) || "REFUND_PENDING".equals(current.state())) return null;
            if (!"PAID".equals(current.state()) || !provider.name().equals(current.provider()))
                throw new ResponseStatusException(CONFLICT);
            db.update("update payment_order set state='REFUND_PENDING' where id=?", id);
            event(id, "REFUND_PENDING", actor, null);
            return current;
        });
        if (order == null) return;
        try {
            if (!provider.refund(order)) throw new IllegalStateException();
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(BAD_GATEWAY);
        }
        reverse(admin, id, false, order.paymentId());
    }

    void reverse(String admin, UUID id, boolean chargeback, String reference) {
        tx.executeWithoutResult(status -> {
            Order order = lock(id);
            String terminal = chargeback ? "CHARGEBACK" : "REFUNDED";
            if (terminal.equals(order.state())) return;
            if (!(chargeback ? "PAID" : "REFUND_PENDING").equals(order.state()))
                throw new ResponseStatusException(CONFLICT);
            db.update("update payment_order set state=? where id=?", terminal, id);
            ledger.post(order.owner(), chargeback ? "CHARGEBACK" : "REFUND", -order.credits(), null, null, id);
            event(id, terminal, user(admin), reference);
        });
    }

    List<Map<String,Object>> orders(String email) {
        return db.queryForList("""
            select id,sku,credits,price_kurus,provider,state,created_at from payment_order
            where owner=? order by created_at desc
            """, user(email));
    }

    Map<String,Object> sales() {
        return Map.of("totals", db.queryForList("""
            select provider,count(*) filter(where paid_at is not null) sales,
                coalesce(sum(price_kurus) filter(where paid_at is not null),0) gross,
                coalesce(sum(price_kurus) filter(where state='REFUNDED'),0) refunded,
                coalesce(sum(price_kurus) filter(where state='CHARGEBACK'),0) disputes,
                coalesce(sum(price_kurus) filter(where state in ('PAID','REFUND_PENDING')),0) net
            from payment_order group by provider order by provider
            """), "orders", db.queryForList("""
            select o.id,a.email,o.sku,o.credits,o.price_kurus,o.provider,o.state,o.created_at,o.payment_id,o.checks,o.next_check
            from payment_order o join account a on a.id=o.owner order by o.created_at desc
            """));
    }
}
