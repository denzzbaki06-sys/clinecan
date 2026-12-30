package com.clinecan.backend.saas;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Serialized by the same wallet row as generation admission and settlement. */
final class WorkspaceQuota {
    static final int PROJECTS = 50;
    static final long BYTES = 64L * 1024 * 1024;

    static boolean fits(JdbcTemplate db, UUID owner, long extra, boolean admission) {
        return db.queryForObject("""
            select (select count(*) from project where owner=? and not erased) +
                   (case when ? then (select count(*) from generation where owner=? and state in ('QUEUED','RUNNING')) else 0 end) < ?
               and coalesce((select sum(octet_length(files)) from project where owner=? and not erased),0) +
                   coalesce((select sum(octet_length(v.files)) from project_version v
                             join project p on p.id=v.project_id where p.owner=?),0) + ? <= ?
            """, Boolean.class,owner,admission,owner,admission||extra>0?PROJECTS:PROJECTS+1,owner,owner,extra,BYTES);
    }

    static UUID lock(JdbcTemplate db,String email) {
        return db.queryForObject("select owner from credit_wallet join account on owner=account.id where email=? for update of credit_wallet",
            UUID.class,email);
    }

    static void enforce(boolean fits) {
        if (!fits) throw new ResponseStatusException(HttpStatus.INSUFFICIENT_STORAGE);
    }
}
