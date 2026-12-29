package com.clinecan.backend.saas;

import java.util.Arrays;
import java.util.List;

// Published floors. Admission snapshots the configured rates on each job.
// Rates in thousandths of a micro-USD per token, rounded once per response.
enum ModelRate {
    DEMO("demo", 2000, 2000, 4000, 2000, 2000),
    ECONOMY("gpt-5.4-mini-2026-03-17", 750, 75, 4500, 3072, 2048),
    ADVANCED("gpt-5.4-2026-03-05", 2500, 250, 15000, 4096, 2400);

    final String model;
    final int inputRate, cachedRate, outputRate, maxInput, maxOutput;

    ModelRate(String model, int inputRate, int cachedRate, int outputRate, int maxInput, int maxOutput) {
        this.model = model;
        this.inputRate = inputRate;
        this.cachedRate = cachedRate;
        this.outputRate = outputRate;
        this.maxInput = maxInput;
        this.maxOutput = maxOutput;
    }

    long cost(int input, int cached, int output) {
        if (input < 0 || cached < 0 || cached > input || output < 0) throw new IllegalArgumentException();
        return Math.ceilDiv((long)(input-cached)*inputRate + (long)cached*cachedRate + (long)output*outputRate, 1000);
    }

    long maximum() { return cost(maxInput, 0, maxOutput); }
    int hold() { return credits(maximum()); }
    static int credits(long micros) { return Math.toIntExact(Math.max(1, Math.ceilDiv(micros, 4000))); }

    record Option(String tier, String model, int credits, int estimated, long maxMicros, int maxOutput) {}
    record Price(int uncached,int cached,int emitted) {
        long cost(int in,int hits,int out) {
            return Math.ceilDiv((long)(in-hits)*uncached+(long)hits*cached+(long)out*emitted,1000);
        }
    }
    Price price(org.springframework.jdbc.core.JdbcTemplate db) {
        if (this==DEMO) return new Price(inputRate,cachedRate,outputRate);
        return db.queryForObject("select uncached,cached,emitted from tariff where tier=?",
            (r,i)->new Price(r.getInt(1),r.getInt(2),r.getInt(3)),name());
    }
    static List<Option> options(org.springframework.jdbc.core.JdbcTemplate db) {
        return Arrays.stream(values()).filter(m -> m != DEMO).map(m -> {
            var tariff=m.price(db);
            long max=tariff.cost(m.maxInput,0,m.maxOutput);
            int estimate=credits(tariff.cost(1000,0,1000));
            return new Option(m.name(),m.model,credits(max),estimate,max,m.maxOutput);
        }).toList();
    }
}
