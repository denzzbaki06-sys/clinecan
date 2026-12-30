package com.clinecan.backend.saas;

import com.iyzipay.Options;
import com.iyzipay.model.*;
import com.iyzipay.request.*;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("saas")
@ConditionalOnProperty(name="saas.payments.mode", havingValue="iyzico-sandbox")
class IyzicoSandbox implements PaymentProvider {
    private final Options options = new Options();
    private final String callback;

    IyzicoSandbox(@Value("${saas.payments.api-key}") String key,
                  @Value("${saas.payments.secret}") String secret,
                  @Value("${saas.payments.callback}") String callback) {
        URI uri = URI.create(callback);
        if (key.isBlank() || secret.isBlank() || !"https".equals(uri.getScheme()) || uri.getHost() == null
                || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || (uri.getPort() != -1 && uri.getPort() != 443)
                || !"/api/saas/payments/callback".equals(uri.getRawPath())) throw new IllegalArgumentException();
        options.setBaseUrl("https://sandbox-api.iyzipay.com");
        options.setApiKey(key);
        options.setSecretKey(secret);
        this.callback = callback;
    }

    public String name() { return "IYZICO_SANDBOX"; }

    private BigDecimal amount(Order order) { return BigDecimal.valueOf(order.priceKurus(), 2); }

    public Checkout initialize(Order order) {
        var request = new CreateCheckoutFormInitializeRequest();
        request.setConversationId(order.id().toString());
        request.setBasketId(order.id().toString());
        request.setPrice(amount(order));
        request.setPaidPrice(amount(order));
        request.setCurrency("TRY");
        request.setLocale("tr");
        request.setPaymentGroup("PRODUCT");
        request.setEnabledInstallments(List.of(1));
        request.setCallbackUrl(callback);
        // Synthetic sandbox fixture only. No customer identity, address or card reaches our storage.
        var buyer = new Buyer();
        buyer.setId(order.owner().toString());
        buyer.setName("Sandbox");
        buyer.setSurname("Tester");
        buyer.setEmail("test@example.com");
        buyer.setGsmNumber("+905350000000");
        buyer.setIdentityNumber("74300864791");
        buyer.setIp("127.0.0.1");
        buyer.setCity("Istanbul");
        buyer.setCountry("Turkey");
        buyer.setRegistrationAddress("Test adresi");
        request.setBuyer(buyer);
        var address = new Address();
        address.setCity(buyer.getCity());
        address.setCountry(buyer.getCountry());
        address.setContactName("Sandbox Tester");
        address.setAddress(buyer.getRegistrationAddress());
        request.setBillingAddress(address);
        var item = new BasketItem();
        item.setItemType("VIRTUAL");
        item.setId(order.sku());
        item.setPrice(amount(order));
        item.setCategory1("Software");
        item.setName("ClineCan " + order.sku());
        request.setBasketItems(List.of(item));
        var result = CheckoutFormInitialize.create(request, options);
        if (!"success".equals(result.getStatus()) || !result.verifySignature(options.getSecretKey())
                || !order.id().toString().equals(result.getConversationId()) || result.getToken().isBlank())
            throw new IllegalStateException("Checkout rejected");
        URI page = URI.create(result.getPaymentPageUrl());
        if (!"https".equals(page.getScheme()) || page.getUserInfo() != null ||
                !Set.of("sandbox-cpp.iyzipay.com", "sandbox-cpp.iyzico.com").contains(page.getHost()))
            throw new IllegalStateException("Unexpected checkout host");
        return new Checkout(result.getToken(), page.toString());
    }

    // iyzico hosted payment page (HPP) signature v3. Unsigned metadata never drives an order transition.
    public boolean authentic(Notice notice, String signature) {
        if (signature == null || !signature.matches("[0-9a-fA-F]{64}") ||
                !"CHECKOUT_FORM_AUTH".equals(notice.iyziEventType()) ||
                !("SUCCESS".equals(notice.status()) || "FAILURE".equals(notice.status())) ||
                notice.iyziPaymentId() == null || !notice.iyziPaymentId().matches("[0-9]{1,32}") ||
                notice.paymentConversationId() == null || notice.token() == null) return false;
        String secret = options.getSecretKey();
        String data = secret + notice.iyziEventType() + notice.iyziPaymentId() + notice.token()
                + notice.paymentConversationId() + notice.status();
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return MessageDigest.isEqual(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)), HexFormat.of().parseHex(signature));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public String verify(Order order) {
        var request = new RetrieveCheckoutFormRequest();
        request.setConversationId(order.id().toString());
        request.setToken(order.token());
        return verifiedId(order, CheckoutForm.retrieve(request, options));
    }

    String verifiedId(Order order, CheckoutForm result) {
        if (!"success".equals(result.getStatus()) || !"SUCCESS".equals(result.getPaymentStatus())
                || !Integer.valueOf(1).equals(result.getFraudStatus())
                || !result.verifySignature(options.getSecretKey())
                || !order.token().equals(result.getToken()) || !"TRY".equals(result.getCurrency())
                || !order.id().toString().equals(result.getBasketId())
                || !order.id().toString().equals(result.getConversationId())
                || amount(order).compareTo(result.getPaidPrice()) != 0 || amount(order).compareTo(result.getPrice()) != 0
                || result.getPaymentId() == null || result.getPaymentId().isBlank())
            throw new IllegalStateException("Payment not verified");
        return result.getPaymentId();
    }

    public boolean refund(Order order) {
        var request = new CreateRefundV2Request();
        request.setPaymentId(order.paymentId());
        request.setPrice(amount(order));
        request.setConversationId(order.id().toString());
        request.setIp("127.0.0.1");
        var result = Refund.createV2(request, options);
        return "success".equals(result.getStatus()) && result.verifySignature(options.getSecretKey())
                && order.id().toString().equals(result.getConversationId())
                && order.paymentId().equals(result.getPaymentId()) && "TRY".equals(result.getCurrency())
                && amount(order).compareTo(result.getPrice()) == 0;
    }
}
