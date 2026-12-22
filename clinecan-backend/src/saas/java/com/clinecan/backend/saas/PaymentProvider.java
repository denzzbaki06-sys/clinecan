package com.clinecan.backend.saas;

import java.util.UUID;

interface PaymentProvider {
    record Order(UUID id, UUID owner, UUID requestId, String sku, int credits, int priceKurus,
                 String provider, String state, String token, String url, String paymentId) {}
    record Checkout(String token, String url) {}
    record Notice(String iyziEventType, String iyziPaymentId, String token,
                  String paymentConversationId, String status) {}

    String name();
    Checkout initialize(Order order);
    boolean authentic(Notice notice, String signature);
    String verify(Order order);
    boolean refund(Order order);
}
