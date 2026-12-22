package com.clinecan.backend.saas;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
class CreditWallet {
    @Id UUID owner;
    long balance;
    long debt;

    protected CreditWallet() {}

    CreditWallet(UUID owner, long initial) {
        if (initial < 0) throw new IllegalArgumentException();
        this.owner = owner;
        balance = initial;
    }

}
