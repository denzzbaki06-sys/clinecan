package com.clinecan.backend.saas;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
class Account {
    @Id UUID id;
    String email;
    String displayName;
    String mailLanguage = "tr";
    boolean billingMail = true;
    String passwordHash;
    String role;
    boolean verified;
    long sessionVersion;

    protected Account() {}

    Account(String email, String name, String hash) {
        id = UUID.randomUUID();
        this.email = email;
        displayName = name;
        passwordHash = hash;
        role = "USER";
    }
}
