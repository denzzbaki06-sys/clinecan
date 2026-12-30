package com.clinecan.backend.saas;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
class Project {
    @Id UUID id;
    UUID owner;
    boolean erased;
    UUID requestId;
    String name;
    String prompt;
    String files;
    Instant createdAt;

    protected Project() {}

    record Summary(UUID id, String name, String prompt, Instant createdAt) {}

    Summary summary() {
        return new Summary(id, name, prompt, createdAt);
    }
}
