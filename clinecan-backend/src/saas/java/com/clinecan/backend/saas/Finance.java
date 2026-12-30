package com.clinecan.backend.saas;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("saas")
@RequestMapping("/api/saas")
class Finance {
    private final JdbcTemplate db;
    private final BigDecimal fx;
    private final OpenAiResponses ai;

    Finance(JdbcTemplate db, @Value("${saas.finance.try-per-usd:40}") BigDecimal fx, OpenAiResponses ai) {
        if (fx.signum()<=0) throw new IllegalArgumentException("Invalid currency rate");
        this.db=db;
        this.fx=fx;
        this.ai=ai;
    }

    @Value("${saas.edits.allow-provider:false}")
    private boolean edits;

    @GetMapping("/models")
    Map<String,Object> models() {
        return Map.of("edits",!ai.enabled()||edits,"engine",ai.enabled() ? "OPENAI" : "SIMULATION","options",ModelRate.options(db));
    }

    @GetMapping("/admin/pricing")
    Map<String,Object> pricing() {
        return Map.of("packs",db.queryForList("select sku,credits,price_kurus from credit_pack order by price_kurus"),
            "rates",db.queryForList("select * from tariff order by tier"),
            "budget",db.queryForMap("select * from system_budget where id=1"));
    }

    record Settings(String key,int first,int second,int third,int commission,int spread) {}

    @PutMapping("/admin/pricing")
    @org.springframework.transaction.annotation.Transactional
    void update(@RequestBody Settings s) {
        int changed=0;
        if ("budget".equals(s.key) && s.first>=0 && s.second>=s.first && s.third>=0 &&
                s.commission>=0 && s.commission<=10000 && s.spread>=0 && s.spread<=10000) {
            changed=db.update("update system_budget set daily_micros=?,monthly_micros=?,server_kurus=?,commission_bp=?,fx_bp=? where id=1",
                s.first,s.second,s.third,s.commission,s.spread);
        } else if ("ECONOMY".equals(s.key)||"ADVANCED".equals(s.key)) {
            var model=ModelRate.valueOf(s.key);
            if (s.first>=model.inputRate && s.first<=100000 && s.second>=model.cachedRate &&
                    s.second<=s.first && s.third>=model.outputRate && s.third<=200000)
                changed=db.update("update tariff set uncached=?,cached=?,emitted=? where tier=?",s.first,s.second,s.third,s.key);
        } else if (s.first>0 && s.first<=100000 && s.second>0 && s.second<=100000000) {
            changed=db.update("update credit_pack set credits=?,price_kurus=? where sku=?",s.first,s.second,s.key);
        }
        if(changed!=1) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);
    }

    record Invoice(java.util.UUID job, String reference, Long billedMicros) {}

    @PostMapping("/admin/invoices")
    @org.springframework.transaction.annotation.Transactional
    void reconcile(@RequestBody Invoice invoice) {
        if (invoice.billedMicros == null || invoice.reference == null || !invoice.reference.matches("[A-Za-z0-9_./-]{1,120}") ||
                invoice.billedMicros < 0 || invoice.billedMicros > 1000000000)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);
        db.queryForObject("select id from system_budget where id=1 for update", Integer.class);
        int changed = db.update("""
            insert into provider_invoice(job,reference,billed_micros)
            select id,?,? from generation where id=? and engine='OPENAI' and started_at is not null
                and state in ('COMPLETED','FAILED','CANCELLED') on conflict do nothing
            """, invoice.reference,invoice.billedMicros,invoice.job);
        if (changed != 1)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT);
    }

    @GetMapping("/admin/finance")
    Map<String,Object> summary() {
        var row = db.queryForMap("""
            select (select coalesce(sum(price_kurus),0) from payment_order where provider in ('MOCK','IYZICO_SANDBOX') and state in ('PAID','REFUND_PENDING')) revenue,
              coalesce(sum(i.billed_micros) filter(where engine='OPENAI'),0) invoiced,
              coalesce(sum(coalesce(i.billed_micros,provider_micros)) filter(where engine='OPENAI'),0) api,
              coalesce(sum(provider_micros) filter(where engine='SIMULATION'),0) simulated,
              coalesce(sum(coalesce(provider_max,max_micros)) filter(where i.job is null and provider_micros is null and started_at is not null),0) exposure,
              count(*) filter(where state in ('CANCELLED','FAILED') and started_at is not null and provider_micros is null and i.job is null) unknown,
              count(*) filter(where failure_reason in ('TIMEOUT','LEASE_TIMEOUT')) timeouts
            from generation g left join provider_invoice i on i.job=g.id
            """);
        BigDecimal revenue = new BigDecimal(row.get("revenue").toString()).movePointLeft(2);
        var budget=db.queryForMap("select * from system_budget where id=1");
        BigDecimal api=new BigDecimal(row.get("api").toString()).movePointLeft(6).multiply(fx);
        BigDecimal simulated=new BigDecimal(row.get("simulated").toString()).movePointLeft(6).multiply(fx);
        BigDecimal server=new BigDecimal(budget.get("server_kurus").toString()).movePointLeft(2);
        BigDecimal commission=revenue.multiply(new BigDecimal(budget.get("commission_bp").toString()).movePointLeft(4));
        BigDecimal spread=new BigDecimal(budget.get("fx_bp").toString()).movePointLeft(4);
        row.put("fx",fx);
        row.put("realRevenue",BigDecimal.ZERO); // There is no live checkout provider.
        row.put("server",server);
        row.put("commission",commission);
        row.put("exchange",api.multiply(spread));
        row.put("realNet",api.multiply(BigDecimal.ONE.add(spread)).add(server).negate());
        row.put("estimatedTry",revenue.subtract(commission).subtract(server)
            .subtract(simulated.multiply(BigDecimal.ONE.add(spread))).setScale(4,RoundingMode.HALF_UP));
        return row;
    }
}
