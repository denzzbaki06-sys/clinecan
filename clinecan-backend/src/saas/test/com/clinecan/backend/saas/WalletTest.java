package com.clinecan.backend.saas;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.web.server.ResponseStatusException;

class WalletTest {
    @Test void loginLimitExpiresAndSeparatesClients() {
        LoginLimit limiter = new LoginLimit();
        long now = System.nanoTime();
        for (int i = 0; i < 15; i++) assertTrue(limiter.allow("a", now));
        assertFalse(limiter.allow("a", now));
        assertTrue(limiter.allow("b", now));
        assertTrue(limiter.allow("a", now + 60_000_000_000L));
    }

    @Test void rejectsInvalidAmountsAndOverdraft() {
        var wallet = new CreditWallet(UUID.randomUUID(), 1);
        assertThrows(IllegalArgumentException.class, () -> wallet.debit(-1));
        assertThrows(IllegalArgumentException.class, () -> wallet.debit(0));
        wallet.debit(1);
        assertThrows(ResponseStatusException.class, () -> wallet.debit(1));
        assertEquals(0, wallet.balance);
    }
}
