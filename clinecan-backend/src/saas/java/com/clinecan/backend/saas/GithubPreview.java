package com.clinecan.backend.saas;

import jakarta.servlet.http.HttpSession;
import java.security.Principal;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Local consent rehearsal only. No provider credentials or live callback. */
@RestController
@Profile("saas")
@RequestMapping("/api/saas/projects/{id}/github")
class GithubPreview {
    static final String KEY=GithubPreview.class.getName();
    private final ProjectEditor editor;
    GithubPreview(ProjectEditor editor) { this.editor=editor; }

    record Pending(UUID state,String actor,UUID project,long revision,long expires) {}
    record Consent(UUID state) {}
    record Manifest(String mode,String access,long revision,List<String> files) {}

    @PostMapping("/start")
    Consent start(Principal user,@PathVariable UUID id,HttpSession session) {
        long revision=editor.load(user,id).revision();
        UUID state=UUID.randomUUID();
        session.setAttribute(KEY,new Pending(state,user.getName(),id,revision,System.currentTimeMillis()+120000));
        return new Consent(state);
    }

    @PostMapping("/simulate")
    Manifest simulate(Principal user,@PathVariable UUID id,HttpSession session,@RequestBody Consent input) {
        Pending pending;
        synchronized(org.springframework.web.util.WebUtils.getSessionMutex(session)) {
            pending=(Pending)session.getAttribute(KEY);
            session.removeAttribute(KEY);
        }
        if (pending==null || !pending.state.equals(input.state) || !pending.actor.equals(user.getName())
                || !pending.project.equals(id) || pending.expires<System.currentTimeMillis())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var doc=editor.load(user,id);
        if(doc.revision()!=pending.revision) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return new Manifest("SIMULATION","contents:write",doc.revision(),doc.files().stream().map(f->f.path()).toList());
    }
}
