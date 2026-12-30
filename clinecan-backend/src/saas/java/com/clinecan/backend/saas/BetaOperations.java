package com.clinecan.backend.saas;

import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@Profile("saas")
@RestController
@RequestMapping("/api/saas")
class BetaOperations {
    private final JdbcTemplate db;
    private final PasswordEncoder encoder;
    BetaOperations(JdbcTemplate db,PasswordEncoder encoder){this.db=db;this.encoder=encoder;}

    record Pause(@NotNull Boolean paused) {}
    @PutMapping("/admin/operations")
    void pause(@Valid @RequestBody Pause input){
        db.update("update system_budget set paused=? where id=1",input.paused);
    }

    @GetMapping("/admin/operations")
    Map<String,Object> monitor(){
        return db.queryForMap("""
            select (select paused from system_budget where id=1) paused,
              count(*) filter(where state='QUEUED') queued,
              count(*) filter(where state='RUNNING') running,
              count(*) filter(where state='RUNNING' and started_at < now()-interval '5 minutes') stale,
              count(*) filter(where state='FAILED' and finished_at>now()-interval '1 hour') failures,
              count(*) filter(where state='FAILED' and provider_micros is null and started_at is not null) unknown_cost
            from generation
            """);
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    @GetMapping("/me/export")
    ResponseEntity<Map<String,Object>> export(Principal user){
        UUID owner=db.queryForObject("select id from account where email=?",UUID.class,user.getName());
        var data=new LinkedHashMap<String,Object>();
        data.put("profile",db.queryForMap("select email,display_name,verified,mail_language,billing_mail from account where id=?",owner));
        data.put("feedback",db.queryForList("select id,kind,body,state,created_at from beta_feedback where owner=?",owner));
        data.put("wallet",db.queryForMap("select balance,debt from credit_wallet where owner=?",owner));
        data.put("credits",db.queryForList("select kind,amount,balance_after,created_at from credit_transaction where owner=?",owner));
        data.put("orders",db.queryForList("select id,sku,credits,price_kurus,currency,state,created_at from payment_order where owner=?",owner));
        data.put("projects",db.queryForList("select id,name,prompt,files,revision from project where owner=? and not erased",owner));
        data.put("versions",db.queryForList("select v.* from project_version v join project p on v.project_id=p.id where p.owner=?",owner));
        data.put("jobs",db.queryForList("select id,prompt,state,charged,model,created_at from generation where owner=?",owner));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .header("Content-Disposition","attachment; filename=clinecan-data.json").body(data);
    }

    record Confirm(@NotBlank @Size(max=128) String password,@NotBlank String confirm) {}
    private UUID authenticate(Principal user,Confirm input,String target){
        UUID owner=WorkspaceQuota.lock(db,user.getName());
        if(!target.equals(input.confirm)||!encoder.matches(input.password,
                db.queryForObject("select password_hash from account where id=? for update",String.class,owner)))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(db.queryForObject("select exists(select 1 from generation where owner=? and state in ('QUEUED','RUNNING'))",Boolean.class,owner))
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        return owner;
    }

    // Keep opaque IDs referenced by the append-only financial ledger.
    private void erase(UUID owner,UUID id){
        if(db.update("update project set files='[]',name='',prompt='',erased=true,revision=revision+1 where owner=? and id=? and not erased",owner,id)!=1)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        db.update("delete from project_version where project_id=?",id);
        db.update("update generation set prompt='[deleted]' where owner=? and (project_id=? or id in (select job from edit_source where project_id=?))",owner,id,id);
    }

    @Transactional
    @PostMapping("/projects/{id}/erase")
    void remove(Principal user,@PathVariable UUID id,@Valid @RequestBody Confirm input){
        erase(authenticate(user,input,id.toString()),id);
    }

    @Transactional
    @PostMapping("/me/erase")
    void close(Principal user,@Valid @RequestBody Confirm input,HttpSession session){
        UUID owner=authenticate(user,input,"DELETE");
        if(db.queryForObject("""
            select exists(select 1 from payment_order where owner=? and state in ('PENDING','CREATING','REFUND_PENDING'))
                or exists(select 1 from account where id=? and role='ADMIN')
                or exists(select 1 from credit_wallet where owner=? and debt>0)
            """,Boolean.class,owner,owner,owner)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        for(UUID id:db.queryForList("select id from project where owner=? and not erased",UUID.class,owner)) erase(owner,id);
        db.update("update generation set prompt='[deleted]' where owner=?",owner);
        db.update("delete from beta_feedback where owner=?",owner);
        db.update("delete from mail_token where owner=?",owner);
        db.update("delete from beta_invite where email=?",user.getName());
        db.update("update account set display_name='Deleted',email=?,password_hash='!',verified=false,session_version=session_version+1 where id=?",
            UUID.randomUUID()+"@deleted.invalid",owner);
        session.invalidate();
    }
}
