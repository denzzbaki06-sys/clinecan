package com.clinecan.backend.saas;

import java.util.Arrays;
import java.util.List;

// Immutable pricing snapshots. Add a new model identifier when a tariff changes.
// Rates in tenths of a micro-USD per token, rounded once per response.
enum ModelRate {
    DEMO("demo", 20, 20, 40, 2000, 2000),
    ECONOMY("gpt-4.1-mini-2025-04-14", 4, 1, 16, 8192, 4096),
    ADVANCED("gpt-4.1-2025-04-14", 20, 5, 80, 8192, 2816);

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
        return Math.ceilDiv((long)(input-cached)*inputRate + (long)cached*cachedRate + (long)output*outputRate, 10);
    }

    long maximum() { return cost(maxInput, 0, maxOutput); }
    int hold() { return credits(maximum()); }
    static int credits(long micros) { return Math.toIntExact(Math.max(1, Math.ceilDiv(micros, 4000))); }

    record Option(String tier, String model, int credits, long maxMicros, int maxOutput) {}
    static List<Option> options() {
        return Arrays.stream(values()).filter(m -> m != DEMO)
            .map(m -> new Option(m.name(), m.model, m.hold(), m.maximum(), m.maxOutput)).toList();
    }
}
