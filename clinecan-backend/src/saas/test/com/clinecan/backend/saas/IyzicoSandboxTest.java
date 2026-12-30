package com.clinecan.backend.saas;

import com.iyzipay.model.CheckoutForm;
import com.iyzipay.model.CheckoutFormInitialize;
import com.iyzipay.model.Refund;
import com.iyzipay.Options;
import com.iyzipay.request.CreateCheckoutFormInitializeRequest;
import com.iyzipay.request.CreateRefundV2Request;
import static org.mockito.Mockito.*;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IyzicoSandboxTest {
    private final String secret = UUID.randomUUID().toString();
    private final IyzicoSandbox gateway = new IyzicoSandbox("test", secret, "https://example.org/api/saas/payments/callback");
    private final UUID id = UUID.randomUUID();
    private final PaymentProvider.Order order = new PaymentProvider.Order(id, UUID.randomUUID(), UUID.randomUUID(),
            "START",20,1990,gateway.name(),"PENDING","test-token",null,null);

    @Test void requiresCleanHttpsCallbackAndCredentials() {
        String path = "/api/saas/payments/callback";
        String url = "https://example.org" + path;
        for (String bad : List.of("http://example.org" + path, "https://user@example.org" + path,
                "https://example.org:8080" + path, url + "?token=x", url + "#fragment",
                url.replace("callback","%63allback"), url + "/"))
            assertThrows(IllegalArgumentException.class, () -> new IyzicoSandbox("test", secret, bad));
        assertThrows(IllegalArgumentException.class, () -> new IyzicoSandbox("", secret, url));
        assertThrows(IllegalArgumentException.class, () -> new IyzicoSandbox("test", " ", url));
    }

    @Test void hppV3RejectsInvalidSignatureAndTampering() {
        var n = new PaymentProvider.Notice("CHECKOUT_FORM_AUTH","123","test-token",id.toString(),"SUCCESS");
        String signature = new CheckoutForm().generateSignature(secret,
            List.of(secret + "CHECKOUT_FORM_AUTH123test-token" + id + "SUCCESS"));
        assertTrue(gateway.authentic(n,signature));
        assertFalse(gateway.authentic(n,null));
        assertFalse(gateway.authentic(n,"00".repeat(32)));
        var tampered = new PaymentProvider.Notice(n.iyziEventType(), "124", n.token(), n.paymentConversationId(), n.status());
        assertFalse(gateway.authentic(tampered,signature));
    }

    private void sign(CheckoutForm form) {
        form.setSignature(form.generateSignature(secret, List.of(form.getPaymentStatus(), form.getPaymentId(),
                form.getCurrency(), form.getBasketId(), form.getConversationId(), form.getPaidPrice(),
                form.getPrice(), form.getToken())));
    }

    @Test void rejectsEvenSignedResultsForAnotherAmountOrderOrCurrency() {
        var f = new CheckoutForm();
        f.setConversationId(id.toString());
        f.setBasketId(id.toString());
        f.setPaymentId("456");
        f.setPaymentStatus("SUCCESS");
        f.setStatus("success");
        f.setToken(order.token());
        f.setFraudStatus(1);
        f.setCurrency("TRY");
        f.setPrice(new BigDecimal("19.90"));
        f.setPaidPrice(f.getPrice());
        sign(f);
        assertEquals("456",gateway.verifiedId(order,f));
        f.setSignature("bad");
        assertThrows(IllegalStateException.class, () -> gateway.verifiedId(order,f));
        f.setPaidPrice(BigDecimal.ONE);
        sign(f);
        assertThrows(IllegalStateException.class, () -> gateway.verifiedId(order,f));
        f.setPaidPrice(f.getPrice());
        f.setCurrency("USD");
        sign(f);
        assertThrows(IllegalStateException.class, () -> gateway.verifiedId(order,f));
        f.setCurrency("TRY");
        f.setBasketId(UUID.randomUUID().toString());
        sign(f);
        assertThrows(IllegalStateException.class, () -> gateway.verifiedId(order,f));
    }

    @Test void hostedCheckoutAndRefundOnlyUseSandbox() {
        try (var init = mockStatic(CheckoutFormInitialize.class); var refund = mockStatic(Refund.class)) {
            init.when(() -> CheckoutFormInitialize.create(any(),any())).thenAnswer(call -> {
                CreateCheckoutFormInitializeRequest request = call.getArgument(0);
                Options options = call.getArgument(1);
                assertEquals("https://sandbox-api.iyzipay.com",options.getBaseUrl());
                assertEquals(id.toString(),request.getConversationId());
                assertEquals(new BigDecimal("19.90"),request.getPaidPrice());
                assertEquals("https://example.org/api/saas/payments/callback", request.getCallbackUrl());
                assertEquals("VIRTUAL",request.getBasketItems().getFirst().getItemType());
                var result = new CheckoutFormInitialize();
                result.setStatus("success");
                result.setConversationId(id.toString());
                result.setToken("sandbox-token");
                result.setPaymentPageUrl("https://sandbox-cpp.iyzipay.com/test");
                result.setSignature(result.generateSignature(secret,List.of(id.toString(),result.getToken())));
                return result;
            });
            assertEquals("sandbox-token",gateway.initialize(order).token());
            var paid = new PaymentProvider.Order(id,order.owner(),order.requestId(),"START",20,1990,
                    gateway.name(),"PAID",order.token(),null,"123");
            refund.when(() -> Refund.createV2(any(),any())).thenAnswer(call -> {
                CreateRefundV2Request request = call.getArgument(0);
                Options options = call.getArgument(1);
                assertEquals("https://sandbox-api.iyzipay.com",options.getBaseUrl());
                assertEquals("123",request.getPaymentId());
                var result = new Refund();
                result.setStatus("success");
                result.setConversationId(id.toString());
                result.setPaymentId(request.getPaymentId());
                result.setCurrency("TRY");
                result.setPrice(request.getPrice());
                result.setSignature(result.generateSignature(secret,List.of("123",request.getPrice(),"TRY",id.toString())));
                return result;
            });
            assertTrue(gateway.refund(paid));
        }
    }
}
