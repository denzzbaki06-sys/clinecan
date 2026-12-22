package com.clinecan.backend.saas;

import java.util.*;
import java.time.Instant;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Service
@Profile("saas")
@Transactional
class GenerationQueue {
    static final int HOLD = 3;
    private final JdbcTemplate db;
    private final ObjectMapper json;

    private final WalletLedger ledger;

    GenerationQueue(JdbcTemplate db, ObjectMapper json, WalletLedger ledger) {
        this.ledger = ledger;
        this.db = db;
        this.json = json;
    }

    record Job(UUID id, String prompt, String state, int reserved, int charged, int inputTokens,
               int outputTokens, long costMicros, UUID projectId, Instant createdAt) {}
    record Limits(UUID owner, boolean verified, long daily, long monthly, long balance) {}
    record Usage(long daily, long monthly) {}
    private static final RowMapper<Job> JOB = (rs, i) -> new Job(
        rs.getObject("id", UUID.class), rs.getString("prompt"), rs.getString("state"),
        rs.getInt("reserved"), rs.getInt("charged"), rs.getInt("input_tokens"),
        rs.getInt("output_tokens"), rs.getLong("cost_micros"), rs.getObject("project_id", UUID.class),
        rs.getTimestamp("created_at").toInstant());

    // All admissions for a user serialize here. Read quotas in a subsequent READ COMMITTED statement.
    private Limits lock(String email) {
        db.queryForObject("""
            select w.owner from account a join credit_wallet w on w.owner=a.id
            where a.email=? for update of w
            """, UUID.class, email);
        return db.queryForObject("""
            select a.id, a.verified, a.daily_limit, a.monthly_limit, w.balance
            from account a join credit_wallet w on w.owner=a.id where a.email=?
            """, (r,i) -> new Limits(r.getObject(1,UUID.class), r.getBoolean(2),
                r.getLong(3), r.getLong(4), r.getLong(5)), email);
    }

    private Usage usage(UUID owner) {
        return db.queryForObject("""
            select coalesce(sum(spend) filter(where created_at >= date_trunc('day', now(), 'UTC')),0),
                   coalesce(sum(spend),0)
            from (select created_at, case when state in ('QUEUED','RUNNING') then reserved else charged end spend
                  from generation where owner=? and created_at >= date_trunc('month', now(), 'UTC')) g
            """, (r,i) -> new Usage(r.getLong(1), r.getLong(2)), owner);
    }

    public Job enqueue(String email, UUID request, String prompt) {
        Limits user = lock(email);
        if (!user.verified) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var existing = db.query("select * from generation where owner=? and request_id=?", JOB, user.owner, request);
        if (!existing.isEmpty()) {
            if (!existing.getFirst().prompt.equals(prompt)) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY);
            return existing.getFirst();
        }
        if (db.queryForObject("select exists(select 1 from project where owner=? and request_id=?)",
                Boolean.class, user.owner, request)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if (exhausted(user.owner)) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        Usage spent = usage(user.owner);
        if (spent.daily + HOLD > user.daily || spent.monthly + HOLD > user.monthly)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        if (user.balance < HOLD) throw new ResponseStatusException(HttpStatus.CONFLICT);
        Job job = db.queryForObject("""
            insert into generation(id,owner,request_id,prompt,state,reserved)
            values (?,?,?,?,'QUEUED',?) returning *
            """, JOB, UUID.randomUUID(), user.owner, request, prompt, HOLD);
        entry(user.owner, job.id, "HOLD", -HOLD, null);
        return job;
    }

    private void entry(UUID owner, UUID job, String kind, int delta, UUID project) {
        ledger.post(owner, kind, delta, job, project, null);
    }

    // Count starts, even if cancellation wins or the provider never returns a bill.
    private boolean exhausted(UUID owner) {
        return db.queryForObject("""
            select count(*) >= 100 or count(*) filter(where started_at >= date_trunc('day',now(),'UTC')) >= 10
                or coalesce(sum(provider_micros),0) >= 1200000
                or coalesce(sum(provider_micros) filter(where started_at >= date_trunc('day',now(),'UTC')),0) >= 120000
            from generation where owner=? and started_at >= date_trunc('month',now(),'UTC')
            """, Boolean.class, owner);
    }

    public Optional<Job> claim() {
        var candidates = db.query("""
            select * from generation where state='QUEUED' order by created_at
            for update skip locked limit 1
            """, JOB);
        if (candidates.isEmpty()) return Optional.empty();
        Job job = candidates.getFirst();
        UUID owner = db.queryForObject("""
            select w.owner from credit_wallet w join generation g on g.owner=w.owner
            where g.id=? for update of w
            """, UUID.class, job.id);
        // Serialize the global dispatch check only until the claim commits, never during inference.
        db.queryForList("select pg_advisory_xact_lock(347182, 3)");
        boolean globalCap = db.queryForObject("""
            select count(*) >= 10000 or count(*) filter(where started_at >= date_trunc('day',now(),'UTC')) >= 1000
            from generation where started_at >= date_trunc('month',now(),'UTC')
            """, Boolean.class);
        if (globalCap || exhausted(owner)) {
            settle(job, null, "FAILED");
            return Optional.empty();
        }
        return Optional.of(db.queryForObject("""
            update generation set state='RUNNING',started_at=clock_timestamp() where id=? returning *
            """, JOB, job.id));
    }

    public List<Job> list(String email) {
        return db.query("""
            select g.* from generation g join account a on g.owner=a.id
            where a.email=? order by g.created_at desc limit 100
            """, JOB, email);
    }

    public void cancel(String email, UUID id) {
        var jobs = db.query("""
            select g.* from generation g join account a on a.id=g.owner
            where g.id=? and a.email=? for update of g
            """, JOB, id, email);
        if (jobs.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Job job = jobs.getFirst();
        if ("CANCELLED".equals(job.state)) return;
        if (!Set.of("QUEUED","RUNNING").contains(job.state)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        settle(job, null, "CANCELLED");
    }

    public void finish(UUID id, GenerationProvider.Result result) {
        Job job = db.queryForObject("select * from generation where id=? for update", JOB, id);
        if ("RUNNING".equals(job.state)) {
            settle(job, result, "FAILED");
        } else if (result != null && Set.of("CANCELLED","FAILED").contains(job.state)) {
            // A late reply can incur provider cost, but never resurrect the job or debit the user.
            db.update("""
                update generation set input_tokens=?,output_tokens=?,cost_micros=?,provider_micros=?
                where id=? and started_at is not null and provider_micros is null
                """, result.input(), result.output(), result.micros(), result.providerMicros(), id);
        }
    }

    public void expire() {
        db.query("""
            select * from generation where state='RUNNING' and started_at < now()-interval '5 minutes'
            order by started_at for update skip locked limit 1
            """, JOB).forEach(job -> settle(job, null, "FAILED"));
    }

    // The caller holds the job row. Only the winner of completion/cancellation releases the hold.
    private void settle(Job job, GenerationProvider.Result result, String state) {
        UUID owner = db.queryForObject("select owner from generation where id=?", UUID.class, job.id);
        entry(owner, job.id, "RELEASE", job.reserved, null);
        UUID project = null;
        int charge = 0;
        if (result != null && result.response() != null && "COMPLETED".equals(result.response().status()) && result.credits() <= job.reserved) {
            state = "COMPLETED";
            charge = result.credits();
            project = UUID.randomUUID();
            db.update("""
                insert into project(id,owner,request_id,name,prompt,files,created_at)
                select ?,owner,request_id,?,prompt,?,clock_timestamp() from generation where id=?
                """, project, result.response().projectName(), json.writeValueAsString(result.response().files()), job.id);
            entry(owner, job.id, "PROJECT", -charge, project);
        }
        db.update("""
            update generation set state=?,charged=?,project_id=?,input_tokens=?,output_tokens=?,
              cost_micros=?,provider_micros=?,finished_at=clock_timestamp() where id=?
            """, state, charge, project, result == null ? 0 : result.input(), result == null ? 0 : result.output(),
            result == null ? 0 : result.micros(), result == null ? null : result.providerMicros(), job.id);
    }

    public List<Map<String,Object>> report() {
        return db.queryForList("""
            select a.id, a.email, a.daily_limit, a.monthly_limit, count(g.id) jobs,
                   coalesce(sum(g.input_tokens),0) inputs, coalesce(sum(g.output_tokens),0) outputs,
                   coalesce(sum(g.cost_micros),0) micros, coalesce(sum(g.charged),0) credits,
                   coalesce(sum(g.provider_micros),0) provider_total,
                   coalesce(sum(g.provider_micros) filter(where g.state='CANCELLED'),0) cancelled_cost,
                   coalesce(sum(g.provider_micros) filter(where g.state='FAILED'),0) failed_cost,
                   count(*) filter(where g.started_at is not null and g.state in ('FAILED','CANCELLED')
                       and g.provider_micros is null) unreported,
                   coalesce(sum(g.reserved) filter(where g.state in ('QUEUED','RUNNING')),0) held
            from account a left join generation g on a.id=g.owner group by a.id order by a.email
            """);
    }

    public void limits(UUID owner, long daily, long monthly) {
        if (db.queryForList("select owner from credit_wallet where owner=? for update", UUID.class, owner).isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        db.update("update account set daily_limit=?,monthly_limit=? where id=?", daily, monthly, owner);
    }
}
