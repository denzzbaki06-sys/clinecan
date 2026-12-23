package com.clinecan.backend.saas;

import java.net.URI;
import java.security.Principal;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("saas")
@RequestMapping("/api/saas")
class PaymentController {
    private final PaymentStore store;

    PaymentController(PaymentStore store) { this.store = store; }

    record Purchase(@NotBlank @Size(max=32) String sku, @NotNull UUID requestId,Integer credits,Integer price) {}
    record Evidence(@NotBlank @Pattern(regexp="[a-zA-Z0-9._/-]{4,80}") String reference) {}

    @GetMapping("/payments/catalog")
    Map<String,Object> catalog() { return store.catalog(); }

    @PostMapping("/payments/orders")
    PaymentStore.Session create(Principal user, @Valid @RequestBody Purchase purchase) {
        return store.create(user.getName(), purchase.sku(), purchase.requestId(),purchase.credits(),purchase.price());
    }

    @GetMapping("/payments/orders")
    List<Map<String,Object>> history(Principal user) { return store.orders(user.getName()); }

    @PostMapping("/payments/orders/{id}/confirm")
    void confirm(Principal user, @PathVariable UUID id) { store.confirm(user.getName(), id); }

    @PostMapping(value="/payments/callback", consumes=MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    ResponseEntity<Void> callback(@RequestParam String token) {
        store.callback(token);
        return ResponseEntity.status(303).location(URI.create("/")).build();
    }

    @PostMapping(value="/payments/webhook", consumes=MediaType.APPLICATION_JSON_VALUE)
    void webhook(@RequestBody PaymentProvider.Notice notice,
                 @RequestHeader(value="X-IYZ-SIGNATURE-V3", required=false) String signature) {
        store.webhook(notice, signature);
    }

    @GetMapping("/admin/sales")
    Map<String,Object> sales() { return store.sales(); }

    @PostMapping("/admin/sales/{id}/check")
    void check(@PathVariable UUID id) { store.adminCheck(id); }

    @PostMapping("/admin/sales/{id}/refund")
    void refund(Principal user, @PathVariable UUID id) { store.refund(user.getName(), id); }

    @PostMapping("/admin/sales/{id}/chargeback")
    void chargeback(Principal user, @PathVariable UUID id, @Valid @RequestBody Evidence evidence) {
        store.reverse(user.getName(), id, true, evidence.reference());
    }

    @PostMapping("/admin/sales/{id}/reconcile")
    void reconcile(Principal user, @PathVariable UUID id, @Valid @RequestBody Evidence evidence) {
        store.reverse(user.getName(), id, false, evidence.reference());
    }
}
