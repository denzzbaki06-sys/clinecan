package com.clinecan.backend.saas;

import com.clinecan.backend.model.AgentResponse;
import com.clinecan.backend.service.AgentService;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.regex.Pattern;

interface GenerationProvider {
    record Result(AgentResponse response, int input, int output) {
        long micros() { return input * 2L + output * 4L; }
        int credits() { return Math.toIntExact(Math.max(1, Math.ceilDiv(micros(), 4000L))); }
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
