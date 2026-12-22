package com.clinecan.backend.saas;

import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("saas")
@ConditionalOnProperty(name="saas.payments.mode", havingValue="mock", matchIfMissing=true)
class MockPayments implements PaymentProvider {
    public String name() { return "MOCK"; }
    public Checkout initialize(Order order) { return new Checkout(UUID.randomUUID().toString(), null); }
    public boolean authentic(Notice notice, String signature) { return false; }
    public String verify(Order order) { return "mock-" + order.id(); }
    public boolean refund(Order order) { return true; }
}
