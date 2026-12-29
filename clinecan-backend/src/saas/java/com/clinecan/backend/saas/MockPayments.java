package com.clinecan.backend.saas;

import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("saas & local & !staging & !commercial & !prod & !production")
@ConditionalOnProperty(name="saas.payments.mode", havingValue="mock")
class MockPayments implements PaymentProvider {
    @org.springframework.beans.factory.annotation.Autowired
    void localOnly(@org.springframework.beans.factory.annotation.Value("${server.address:}") String address) {
        if (!"127.0.0.1".equals(address)) throw new IllegalStateException("Mock checkout requires loopback");
    }
    public String name() { return "MOCK"; }
    public Checkout initialize(Order order) { return new Checkout(UUID.randomUUID().toString(), null); }
    public boolean authentic(Notice notice, String signature) { return false; }
    public String verify(Order order) { return "mock-" + order.id(); }
    public boolean refund(Order order) { return true; }
}
