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

    @GetMapping("/models")
    Map<String,Object> models() {
        return Map.of("engine",ai.enabled() ? "OPENAI" : "SIMULATION","options",ModelRate.options());
    }

    @GetMapping("/admin/finance")
    Map<String,Object> summary() {
        var row = db.queryForMap("""
            select (select coalesce(sum(price_kurus),0) from payment_order where state in ('PAID','REFUND_PENDING')) revenue,
              coalesce(sum(provider_micros) filter(where engine='OPENAI'),0) api,
              coalesce(sum(provider_micros) filter(where engine='SIMULATION'),0) simulated,
              coalesce(sum(max_micros) filter(where provider_micros is null and started_at is not null),0) exposure,
              count(*) filter(where state in ('CANCELLED','FAILED') and started_at is not null and provider_micros is null) unknown,
              count(*) filter(where failure_reason in ('TIMEOUT','LEASE_TIMEOUT')) timeouts
            from generation
            """);
        BigDecimal revenue = new BigDecimal(row.get("revenue").toString()).movePointLeft(2);
        BigDecimal costs = new BigDecimal(row.get("api").toString()).add(new BigDecimal(row.get("simulated").toString()));
        row.put("fx",fx);
        row.put("estimatedTry",revenue.subtract(costs.movePointLeft(6).multiply(fx)).setScale(4,RoundingMode.HALF_UP));
        return row;
    }
}
