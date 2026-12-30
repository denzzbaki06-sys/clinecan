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

    private final GenerationQueue queue;
    private final AccountMail mail;

    WorkspaceController(Workspace service, EntityManager db, GenerationQueue queue, AccountMail mail) {
        this.queue = queue;
        this.mail = mail;
        this.service = service;
        this.db = db;
    }

    record Registration(@NotBlank @Email @Size(max=254) String email,
                        @NotBlank @Size(max=80) String name,
                        @NotBlank @Size(min=12,max=128) String password, @Size(max=64) String invitation,@Pattern(regexp="en|tr") String language) {}
    record ProfileEdit(@NotBlank @Size(max=80) String name) {}
    record Generation(@NotNull UUID requestId, @NotBlank @Size(max=10000) String prompt, ModelRate model, Integer quote) {}

    @GetMapping("/csrf")
    Map<String,String> csrf(CsrfToken token) {
        return Map.of("token", token.getToken());
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    void register(@Valid @RequestBody Registration input) {
        service.register(input.email(), input.name(), input.password(), input.invitation(),input.language());
        mail.send(input.email(), AccountMail.Purpose.VERIFY);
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
    @ResponseStatus(HttpStatus.ACCEPTED)
    GenerationQueue.Job generate(Principal user, @Valid @RequestBody Generation input) {
        return queue.enqueue(user.getName(), input.requestId(), input.prompt(),
                input.model() == null ? ModelRate.DEMO : input.model(),input.quote());
    }

    @GetMapping(value="/projects/{id}", produces="application/json")
    String files(Principal user, @PathVariable UUID id) {
        return service.files(user.getName(), id);
    }

    @GetMapping("/admin/stats")
    Map<String,Long> stats() {
        return Map.of("users", db.createQuery("select count(a) from Account a", Long.class).getSingleResult());
    }

    @GetMapping("/jobs")
    List<GenerationQueue.Job> jobs(Principal user) {
        return queue.list(user.getName());
    }

    @PostMapping("/jobs/{id}/cancel")
    void cancel(Principal user, @PathVariable UUID id) {
        queue.cancel(user.getName(), id);
    }

    record Limits(@NotNull @PositiveOrZero Long daily, @NotNull @PositiveOrZero Long monthly) {}

    @GetMapping("/admin/usage")
    List<Map<String,Object>> report() {
        return queue.report();
    }

    @PutMapping("/admin/limits/{owner}")
    void limits(@PathVariable UUID owner, @Valid @RequestBody Limits limits) {
        queue.limits(owner, limits.daily(), limits.monthly());
    }

    record Address(@Email @NotBlank @Size(max=254) String email) {}
    record Code(@NotBlank @Size(max=100) String token) {}
    record Reset(@NotBlank @Size(max=100) String token, @NotBlank @Size(min=12,max=128) String password) {}

    @PostMapping("/resend")
    void resend(Principal user) {
        mail.send(user.getName(), AccountMail.Purpose.VERIFY);
    }

    @PostMapping("/verify")
    void verify(@Valid @RequestBody Code code) {
        mail.consume(code.token(), null);
    }

    @PostMapping("/forgot")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void forgot(@Valid @RequestBody Address address) {
        mail.requestReset(address.email());
    }

    @PostMapping("/reset")
    void reset(@Valid @RequestBody Reset input) {
        mail.consume(input.token(), input.password());
    }
}
