package com.clinecan.backend.saas;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
@Profile("saas")
@RequestMapping("/api/saas")
class BetaFeedback {
    private final JdbcTemplate db;
    BetaFeedback(JdbcTemplate db){ this.db=db; }

    record Report(@NotNull UUID requestId,@NotNull @Pattern(regexp="BUG|IDEA") String kind,
                  @NotBlank @Size(min=5,max=1500) String body){}
    enum State { OPEN, REVIEW, RESOLVED }
    record Update(@NotNull State state,@NotNull State previous){}

    @PostMapping("/feedback")
    @Transactional
    UUID submit(Principal user,@Valid @RequestBody Report input){
        String body=input.body.strip();
        if(body.length()<5 || body.indexOf(0)>=0 || ModelFiles.sensitive(body))
            throw new ResponseStatusException(UNPROCESSABLE_ENTITY);
        UUID owner=db.queryForList("select id from account where email=? and verified for update",
            UUID.class,user.getName()).stream().findFirst().orElseThrow(()->new ResponseStatusException(FORBIDDEN));
        var existing=db.queryForList("select id,kind,body from beta_feedback where owner=? and request_id=?",
            owner,input.requestId);
        if(!existing.isEmpty()){
            var row=existing.getFirst();
            if(!input.kind.equals(row.get("kind")) || !body.equals(row.get("body")))
                throw new ResponseStatusException(CONFLICT);
            return (UUID)row.get("id");
        }
        if(db.queryForObject("""
            select count(*)>=5 from beta_feedback where owner=? and created_at>now()-interval '1 hour'
            """,Boolean.class,owner)) throw new ResponseStatusException(TOO_MANY_REQUESTS);
        return db.queryForObject("""
            insert into beta_feedback(owner,request_id,kind,body) values (?,?,?,?) returning id
            """,UUID.class,owner,input.requestId,input.kind,body);
    }

    @GetMapping("/feedback")
    List<Map<String,Object>> mine(Principal user){
        return db.queryForList("""
            select id,kind,body,state,created_at from beta_feedback
            where owner=(select id from account where email=?) order by created_at desc limit 20
            """,user.getName());
    }

    @GetMapping("/admin/feedback")
    List<Map<String,Object>> list(@RequestParam State state,@RequestParam(defaultValue="0") int page){
        if(page<0 || page>100000) throw new ResponseStatusException(BAD_REQUEST);
        return db.queryForList("""
            select id,kind,body,state,created_at from beta_feedback
            where state=? order by created_at desc,id limit 20 offset ?
            """,state.name(),page*20);
    }

    @PutMapping("/admin/feedback/{id}")
    void update(@PathVariable UUID id,@RequestBody @Valid Update input){
        if(db.update("update beta_feedback set state=?,updated_at=now() where id=? and state=?",
            input.state.name(),id,input.previous.name())!=1) throw new ResponseStatusException(CONFLICT);
    }
}
