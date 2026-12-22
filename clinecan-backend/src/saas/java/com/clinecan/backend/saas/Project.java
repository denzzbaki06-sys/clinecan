package com.clinecan.backend.saas;

import com.clinecan.backend.model.AgentResponse;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
class Project {
    @Id UUID id;
    UUID owner;
    UUID requestId;
    String name;
    String prompt;
    String files;
    Instant createdAt;

    protected Project() {}

    Project(UUID owner, UUID requestId, AgentResponse result, String files) {
        this.owner = owner;
        this.requestId = requestId;
        id = UUID.randomUUID();
        name = result.projectName();
        prompt = result.originalPrompt();
        this.files = files;
        createdAt = Instant.now();
    }

    record Summary(UUID id, String name, String prompt, Instant createdAt) {}

    Summary summary() {
        return new Summary(id, name, prompt, createdAt);
    }
}
