package com.clinecan.backend.saas;

import jakarta.persistence.*;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Entity
class CreditWallet {
    @Id UUID owner;
    long balance;

    protected CreditWallet() {}

    CreditWallet(UUID owner, long initial) {
        if (initial < 0) throw new IllegalArgumentException();
        this.owner = owner;
        balance = initial;
    }

    void debit(long cost) {
        if (cost <= 0) throw new IllegalArgumentException();
        if (balance < cost) throw new ResponseStatusException(HttpStatus.CONFLICT);
        balance -= cost;
    }
}
