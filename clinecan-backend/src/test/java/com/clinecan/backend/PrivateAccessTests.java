package com.clinecan.backend;

import com.clinecan.backend.config.ApiAccess;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "clinecan.access.mode=private", "clinecan.access.token=" + PrivateAccessTests.FIXTURE,
    "clinecan.llm.api-key=", "clinecan.sandbox.enabled=false"
})
class PrivateAccessTests {
    static final String FIXTURE = "test-only-access-for-integration-tests";
    @LocalServerPort int port;

    @Test void privateRequiresToken() {
        var env = new MockEnvironment().withProperty("clinecan.access.mode", "private");
        assertThrows(IllegalStateException.class, () -> new ApiAccess(env));
        assertThrows(IllegalStateException.class, () -> new ApiAccess(env.withProperty("clinecan.access.token", "weak")));
    }

    @Test void authenticationCoversLegacyExecutionAndReadEndpoints() throws Exception {
        String base = "http://localhost:" + port + "/api/agent/";
        try (var client = HttpClient.newHttpClient()) {
            for (String path : new String[]{"run", "executions", "readiness", "executions/missing/events"}) {
                for (String token : new String[]{"", "wrong", FIXTURE}) {
                    var request = HttpRequest.newBuilder(URI.create(base + path));
                    if (!token.isEmpty()) request.header("Authorization", "Bearer " + token);
                    if (path.equals("run") || path.equals("executions"))
                        request.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{\"prompt\":\"task manager\"}"));
                    int expected = path.equals("executions") ? 202 : path.contains("/") ? 404 : 200;
                    assertEquals(token.equals(FIXTURE) ? expected : 401,
                        client.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode());
                }
            }
        }
    }
}
