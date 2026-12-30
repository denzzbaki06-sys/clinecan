package com.clinecan.backend.saas;

import jakarta.servlet.http.HttpSession;
import java.net.URI;
import java.security.Principal;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.WebUtils;
import tools.jackson.databind.ObjectMapper;
import static com.clinecan.backend.saas.GithubClient.*;

@RestController
@Profile("saas")
@RequestMapping("/api/saas/github")
class GithubApp {
    private final ProjectEditor editor;
    private final GithubAuthorization oauth;
    private final GithubClient github;
    private static final String KEY=GithubApp.class.getName();
    private static final String FLOW=KEY+".flow";
    private static final String PLAN=KEY+".plan";
    record Link(String actor,Grant grant){}
    record Flow(UUID project,long revision){}
    record Status(boolean enabled,String login){}
    record Select(UUID project,long revision,String repository){}
    record Plan(UUID approval,UUID project,long revision,Target target,List<String> paths,Instant expiry){}
    record Review(UUID approval,Target target,List<Change> changes){}
    record Confirm(UUID approval,boolean approved){}

    @Autowired
    GithubApp(ProjectEditor editor,ObjectMapper json,@Value("${saas.github.enabled:false}") boolean enabled,
              @Value("${saas.github.client-id:}") String client,@Value("${saas.github.client-secret:}") String secret,
              @Value("${saas.github.callback:}") String callback){
        this(editor,enabled?new GithubAuthorization(client,URI.create(callback)):null,
            enabled?new GithubClient(client,secret,json,GithubClient.http(json)):null);
    }
    GithubApp(ProjectEditor editor,GithubAuthorization oauth,GithubClient github){
        this.editor=editor;
        this.oauth=oauth;
        this.github=github;
    }
    @ExceptionHandler({SecurityException.class,IllegalStateException.class,IllegalArgumentException.class,
        tools.jackson.core.JacksonException.class})
    @ResponseStatus(org.springframework.http.HttpStatus.CONFLICT)
    void refused(){}

    private Grant grant(Principal actor,HttpSession session){
        Link link=(Link)session.getAttribute(KEY);
        if(github==null || link==null || !actor.getName().equals(link.actor) ||
            !Instant.now().isBefore(link.grant.expiry())) throw new SecurityException();
        return link.grant;
    }
    @GetMapping
    Status status(Principal actor,HttpSession session){
        try { return new Status(true,grant(actor,session).login()); }
        catch(SecurityException unavailable){return new Status(github!=null,null);}
    }
    @PostMapping("/connect/{project}")
    Map<String,String> connect(Principal actor,HttpSession session,@PathVariable UUID project) throws Exception {
        synchronized(WebUtils.getSessionMutex(session)){
            if(oauth==null || status(actor,session).login!=null) throw new SecurityException();
            long revision=editor.load(actor,project).revision();
            session.setAttribute(FLOW,new Flow(project,revision));
            return Map.of("url",oauth.begin(session,actor.getName(),project,revision).toString());
        }
    }
    @GetMapping(value="/callback",produces="text/plain;charset=UTF-8")
    String callback(Principal actor,HttpSession session,@RequestParam UUID state,@RequestParam String code){
        synchronized(WebUtils.getSessionMutex(session)){
            Flow flow=(Flow)session.getAttribute(FLOW);
            session.removeAttribute(FLOW);
            if(oauth==null || flow==null) throw new SecurityException();
            oauth.finish(session,actor.getName(),flow.project,editor.load(actor,flow.project).revision(),state,code,
                (value,verifier,redirect)->{
                    Grant grant=github.exchange(value,verifier,redirect);
                    session.removeAttribute(PLAN);
                    session.setAttribute(KEY,new Link(actor.getName(),grant));
                    return grant.id();
                });
            return "GitHub bağlandı. Bu sekmeyi kapatabilirsiniz. / GitHub connected. You can close this tab.";
        }
    }
    @PostMapping("/disconnect")
    void disconnect(Principal actor,HttpSession session){
        synchronized(WebUtils.getSessionMutex(session)){
            session.removeAttribute(FLOW);
            session.removeAttribute(PLAN);
            Grant grant=grant(actor,session);
            session.removeAttribute(KEY);
            github.revoke(grant);
        }
    }
    @PostMapping("/preview")
    Review preview(Principal actor,HttpSession session,@RequestBody Select input){
        synchronized(WebUtils.getSessionMutex(session)){
            session.removeAttribute(PLAN);
            Grant grant=grant(actor,session);
            if(input.project==null) throw new SecurityException();
            var doc=editor.load(actor,input.project);
            if(doc.revision()!=input.revision) throw new SecurityException();
            Target target=github.target(grant,input.repository);
            var changes=github.changes(grant,target,doc.files());
            UUID approval=UUID.randomUUID();
            if(!changes.isEmpty()) session.setAttribute(PLAN,new Plan(approval,input.project,input.revision,target,
                changes.stream().map(Change::path).toList(),Instant.now().plusSeconds(180)));
            return new Review(approval,target,changes);
        }
    }
    @PostMapping("/commit")
    Map<String,String> commit(Principal actor,HttpSession session,@RequestBody Confirm input){
        synchronized(WebUtils.getSessionMutex(session)){
            Grant grant=grant(actor,session);
            Plan plan=(Plan)session.getAttribute(PLAN);
            session.removeAttribute(PLAN);
            if(plan==null || !input.approved || !plan.approval.equals(input.approval) ||
                !Instant.now().isBefore(plan.expiry)) throw new SecurityException();
            if(!plan.target.equals(github.target(grant,plan.target.name()))) throw new SecurityException();
            var doc=editor.load(actor,plan.project);
            if(doc.revision()!=plan.revision) throw new SecurityException();
            ModelFiles.validate(doc.files());
            var files=doc.files().stream().filter(f->plan.paths.contains(f.path())).toList();
            if(files.size()!=plan.paths.size()) throw new SecurityException();
            return Map.of("oid",github.commit(grant,plan.target,files));
        }
    }
}
