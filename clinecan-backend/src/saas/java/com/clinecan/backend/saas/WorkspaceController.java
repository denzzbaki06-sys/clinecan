package com.clinecan.backend.saas;

import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("saas")
@RequestMapping("/api/saas")
class WorkspaceController {
    private final Workspace service;
    private final EntityManager db;

    WorkspaceController(Workspace service, EntityManager db) {
        this.service = service;
        this.db = db;
    }

    record Registration(@NotBlank @Email @Size(max=254) String email,
                        @NotBlank @Size(max=80) String name,
                        @NotBlank @Size(min=12,max=128) String password) {}
    record ProfileEdit(@NotBlank @Size(max=80) String name) {}
    record Generation(@NotNull UUID requestId, @NotBlank @Size(max=10000) String prompt) {}

    @GetMapping("/csrf")
    Map<String,String> csrf(CsrfToken token) {
        return Map.of("token", token.getToken());
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    void register(@Valid @RequestBody Registration input) {
        service.register(input.email(), input.name(), input.password());
    }

    @GetMapping("/me")
    Workspace.Dashboard me(Principal user) {
        return service.dashboard(user.getName());
    }

    @PutMapping("/me")
    void update(Principal user, @Valid @RequestBody ProfileEdit input) {
        service.rename(user.getName(), input.name());
    }

    @PostMapping("/projects")
    Project.Summary generate(Principal user, @Valid @RequestBody Generation input) {
        return service.create(user.getName(), input.requestId(), input.prompt());
    }

    @GetMapping(value="/projects/{id}", produces="application/json")
    String files(Principal user, @PathVariable UUID id) {
        return service.files(user.getName(), id);
    }

    @GetMapping("/admin/stats")
    Map<String,Long> stats() {
        return Map.of("users", db.createQuery("select count(a) from Account a", Long.class).getSingleResult());
    }
}
