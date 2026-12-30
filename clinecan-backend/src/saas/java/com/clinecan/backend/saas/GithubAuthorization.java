package com.clinecan.backend.saas;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.util.*;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.util.WebUtils;

/** Preflight adapter. Exchange is injected, never started by the simulation endpoint. */
final class GithubAuthorization {
    interface Exchange {
        long verifiedUser(String code,String verifier,URI redirect);
    }
    private record Pending(UUID state,String verifier,String actor,UUID project,long revision,Instant expires){}
    private final String clientId;
    private final URI redirect;
    private static final String KEY=GithubAuthorization.class.getName();

    GithubAuthorization(String clientId,URI redirect){
        if(!clientId.matches("[A-Za-z0-9._-]{6,100}") || !"https".equals(redirect.getScheme()) ||
           redirect.getHost()==null || redirect.getUserInfo()!=null || redirect.getQuery()!=null ||
           redirect.getFragment()!=null || !"/api/saas/github/callback".equals(redirect.getPath()))
            throw new IllegalArgumentException("Invalid GitHub App configuration");
        this.clientId=clientId;
        this.redirect=redirect;
    }

    URI begin(HttpSession session,String actor,UUID project,long revision) throws NoSuchAlgorithmException {
        byte[] random=new byte[48];
        new SecureRandom().nextBytes(random);
        var encoder=Base64.getUrlEncoder().withoutPadding();
        String verifier=encoder.encodeToString(random);
        String challenge=encoder.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        var pending=new Pending(UUID.randomUUID(),verifier,actor,project,revision,Instant.now().plusSeconds(120));
        session.setAttribute(KEY,pending);
        return URI.create("https://github.com/login/oauth/authorize?client_id="+clientId+
            "&redirect_uri="+URLEncoder.encode(redirect.toASCIIString(),StandardCharsets.UTF_8)+
            "&state="+pending.state+"&code_challenge_method=S256&code_challenge="+challenge);
    }

    long finish(HttpSession session,String actor,UUID project,long revision,UUID state,String code,Exchange exchange){
        Pending p;
        synchronized(WebUtils.getSessionMutex(session)){
            p=(Pending)session.getAttribute(KEY);
            session.removeAttribute(KEY);
        }
        if(p==null || !p.state.equals(state) || !p.actor.equals(actor) || !p.project.equals(project)
            || p.revision!=revision || !Instant.now().isBefore(p.expires) || code==null || !code.matches("[a-zA-Z0-9_-]{8,256}"))
            throw new SecurityException("Invalid GitHub authorization");
        long account=exchange.verifiedUser(code,p.verifier,redirect);
        if(account<=0) throw new SecurityException("Invalid GitHub account");
        return account;
    }
}
