package com.clinecan.backend.saas;

import com.clinecan.backend.model.AgentResponse;
import com.clinecan.backend.service.AgentService;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.regex.Pattern;

interface GenerationProvider {
    record Result(AgentResponse response, int input, int output, long providerMicros) {
        Result(AgentResponse response, int input, int output) {
            this(response, input, output, input * 2L + output * 4L);
        }

        public Result {
            if (input < 0 || output < 0 || providerMicros < 0) throw new IllegalArgumentException();
        }
        long micros() { return input * 2L + output * 4L; }
        int credits() { return Math.toIntExact(Math.max(1, Math.ceilDiv(micros(), 4000L))); }
    }
    // Some providers return metered usage even on an unsuccessful request.
    final class BilledFailure extends RuntimeException {
        final Result usage;
        BilledFailure(int input, int output, long providerMicros) {
            usage = new Result(null, input, output, providerMicros);
        }
    }

    Result generate(String prompt);
}

@Component
@Profile("saas")
class FakeProvider implements GenerationProvider {
    // The fake model's vocabulary is whitespace-delimited. Use the actual emitted files.
    private static final Pattern TOKEN = Pattern.compile("(?U)\\S+");
    private final AgentService agent;

    FakeProvider(AgentService agent) {
        if (!"DEMO".equals(agent.generationMode())) throw new IllegalStateException("Demo only");
        this.agent = agent;
    }

    static int tokens(String text) {
        return Math.toIntExact(TOKEN.matcher(text).results().count());
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public Result generate(String prompt) {
        AgentResponse response = agent.run(prompt);
        int output = response.files().stream().mapToInt(f -> tokens(f.path()) + tokens(f.content())).sum();
        return new Result(response, tokens(prompt), output);
    }
}
