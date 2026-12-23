package com.clinecan.backend.saas;

import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;

@Component
@Profile("saas")
@Transactional(propagation=Propagation.MANDATORY)
class SpendGuard {
    private final JdbcTemplate db;
    SpendGuard(JdbcTemplate db) { this.db = db; }

    // Hold until admission/claim commits. Unknown exposure carries across both UTC boundaries.
    boolean permits(UUID owner, long extra) {
        db.queryForObject("select id from system_budget where id=1 for update", Integer.class);
        return db.queryForObject("""
            with exposure as (
              select owner, started_at,
                case when state='QUEUED' then max_micros
                     when started_at is not null then coalesce(provider_micros,max_micros)
                     else 0 end as amount,
                provider_micros is null as outstanding
              from generation
              where state='QUEUED' or started_at>=date_trunc('month',statement_timestamp(),'UTC')
                 or (started_at is not null and provider_micros is null)
            ), totals as (
              select coalesce(sum(amount),0) as monthly,
                coalesce(sum(amount) filter(where outstanding or started_at>=date_trunc('day',statement_timestamp(),'UTC')),0) as daily,
                coalesce(sum(amount) filter(where owner=?),0) as user_monthly,
                coalesce(sum(amount) filter(where owner=? and
                  (outstanding or started_at>=date_trunc('day',statement_timestamp(),'UTC'))),0) as user_daily
              from exposure
            )
            select daily+? <= b.daily_micros and monthly+? <= b.monthly_micros
               and user_daily+? <= a.daily_micros and user_monthly+? <= a.monthly_micros
            from totals cross join system_budget b cross join account a where b.id=1 and a.id=?
            """, Boolean.class,owner,owner,extra,extra,extra,extra,owner);
    }
}
