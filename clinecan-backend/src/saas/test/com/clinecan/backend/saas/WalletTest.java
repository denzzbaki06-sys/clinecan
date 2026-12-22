package com.clinecan.backend.saas;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WalletTest {
    @Test void loginLimitExpiresAndSeparatesClients() {
        LoginLimit limiter = new LoginLimit();
        long now = System.nanoTime();
        for (int i = 0; i < 15; i++) assertTrue(limiter.allow("a", now));
        assertFalse(limiter.allow("a", now));
        assertTrue(limiter.allow("b", now));
        assertTrue(limiter.allow("a", now + 60_000_000_000L));
    }

    @Test void measuresFakeTokensAndRoundsOnce() {
        assertThrows(IllegalArgumentException.class, () -> new CreditWallet(UUID.randomUUID(), -1));
        assertEquals(3, FakeProvider.tokens("  demo\n Türkçe\t  test "));
        assertEquals(1, new GenerationProvider.Result(null, 2, 999).credits());
        assertEquals(2, new GenerationProvider.Result(null, 3, 999).credits());
    }
}
