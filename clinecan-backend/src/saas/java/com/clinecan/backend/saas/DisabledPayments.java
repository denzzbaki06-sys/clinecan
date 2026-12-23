package com.clinecan.backend.saas;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("saas")
@ConditionalOnProperty(name="saas.payments.mode",havingValue="disabled",matchIfMissing=true)
class DisabledPayments implements PaymentProvider {
    public String name() { return "DISABLED"; }
    public Checkout initialize(Order order) { throw new IllegalStateException("Payments disabled"); }
    public boolean authentic(Notice notice,String signature) { return false; }
    public String verify(Order order) { throw new IllegalStateException("Payments disabled"); }
    public boolean refund(Order order) { return false; }
}
