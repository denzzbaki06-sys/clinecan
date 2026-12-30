package com.clinecan.backend.saas;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("saas")
@RequestMapping("/api/saas")
class MailPreferences {
    private final JdbcTemplate db;
    MailPreferences(JdbcTemplate db){ this.db=db; }
    record Settings(@NotNull @Pattern(regexp="tr|en") String language,@NotNull Boolean billing){}
    @GetMapping("/me/notifications")
    Settings get(Principal actor){
        return db.queryForObject("select mail_language,billing_mail from account where email=?",
            (r,i)->new Settings(r.getString(1),r.getBoolean(2)),actor.getName());
    }
    @PutMapping("/me/notifications")
    void update(Principal actor,@Valid @RequestBody Settings settings){
        db.update("update account set mail_language=?,billing_mail=? where email=?",
            settings.language,settings.billing,actor.getName());
    }
    @GetMapping("/admin/notifications")
    List<Map<String,Object>> report(){
        return db.queryForList("""
            select kind,state,count(*) as total,max(created_at) as latest
            from mail_delivery group by kind,state order by kind,state
            """);
    }
}
