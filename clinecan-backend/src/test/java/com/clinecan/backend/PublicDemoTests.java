package com.clinecan.backend;

import com.clinecan.backend.sandbox.*;
import com.clinecan.backend.llm.StructuredJson;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "clinecan.llm.api-key=ignored-fixture", "clinecan.sandbox.enabled=true"
})
class PublicDemoTests {
    @LocalServerPort int port;
    @Autowired SandboxService sandbox;

    @Test void publicModeIgnoresKeyAndDockerAndLimitsBothGenerationRoutes() throws Exception {
        assertInstanceOf(StaticDemoSandbox.class, sandbox);
        String base = "http://localhost:" + port + "/api/agent/";
        try (var client = HttpClient.newHttpClient()) {
            var readiness = client.send(HttpRequest.newBuilder(URI.create(base + "readiness")).build(),
                HttpResponse.BodyHandlers.ofString());
            var status = StructuredJson.MAPPER.readTree(readiness.body());
            assertEquals("DISABLED", status.path("sandbox").asText());
            assertEquals("DEMO", status.path("generationMode").asText());
            assertFalse(status.path("llmConfigured").asBoolean());
            for (int i = 0; i <= 20; i++) {
                var req = HttpRequest.newBuilder(URI.create(base + (i == 0 ? "executions" : "run")))
                    .header("Content-Type", "application/json")
                    .header("Origin", "https://clinecan.vercel.app")
                    .header("X-Forwarded-For", "192.0.2." + i)
                    .POST(HttpRequest.BodyPublishers.ofString(i < 2 ? "{\"prompt\":\"task manager\"}" : "{}")).build();
                var r = client.send(req, HttpResponse.BodyHandlers.ofString());
                if (i == 0) {
                    assertEquals(202, r.statusCode());
                    String id = StructuredJson.MAPPER.readTree(r.body()).path("id").asText();
                    var events = client.send(HttpRequest.newBuilder(URI.create(base + "executions/" + id + "/events"))
                        .timeout(java.time.Duration.ofSeconds(10)).build(), HttpResponse.BodyHandlers.ofString());
                    assertTrue(events.body().contains("Hosted Demo:"));
                    assertTrue(events.body().contains("\"build\":null"));
                    assertTrue(events.body().contains("\"available\":false"));
                } else if (i == 1) {
                    assertEquals(200, r.statusCode());
                    assertTrue(r.body().contains("\"generationMode\":\"DEMO\""));
                } else if (i < 20) assertEquals(400, r.statusCode());
                else {
                    assertEquals(429, r.statusCode());
                    assertTrue(r.headers().firstValue("Retry-After").isPresent());
                    assertEquals("https://clinecan.vercel.app", r.headers().firstValue("Access-Control-Allow-Origin").orElseThrow());
                }
            }
        }
    }
}
