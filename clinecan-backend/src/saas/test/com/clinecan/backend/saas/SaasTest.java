package com.clinecan.backend.saas;

import java.net.*;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;

@ActiveProfiles("saas")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.servlet.session.cookie.secure=false")
class SaasTest {
    @LocalServerPort int port;
    @Autowired Workspace service;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    private final String email = UUID.randomUUID() + "@example.org";
    private final String password = UUID.randomUUID().toString();

    class Browser implements AutoCloseable {
        CookieManager cookies = new CookieManager();
        HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();
        String token;

        String call(String method, String route, String body, int expected) throws Exception {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/saas/" + route))
                .header("Content-Type", route.equals("login") ? "application/x-www-form-urlencoded" : "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body));
            if (token != null) request.header("X-CSRF-TOKEN", token);
            var result = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(expected, result.statusCode(), route);
            return result.body();
        }

        JsonNode get(String route) throws Exception {
            return json.readTree(call("GET", route, "", 200));
        }

        void login(String address) throws Exception {
            token = get("csrf").get("token").asString();
            var data = Map.of("email", address, "password", password, "name", "Ada", "role", "ADMIN");
            call("POST", "register", json.writeValueAsString(data), 201);
            var old = cookies.getCookieStore().getCookies().getFirst().getValue();
            call("POST", "login", "email=" + address + "&password=wrong", 401);
            call("POST", "login", "email=" + address + "&password=" + password, 204);
            assertNotEquals(old, cookies.getCookieStore().getCookies().getFirst().getValue());
            token = get("csrf").get("token").asString();
        }

        public void close() { client.close(); }
    }

    @Test void sessionsOwnershipAndRoles() throws Exception {
        try (var a = new Browser(); var b = new Browser()) {
            a.call("GET", "me", "", 401);
            a.call("POST", "register", "{}", 403);
            a.login(email);
            assertEquals("USER", a.get("me").get("role").asString());
            a.call("GET", "admin/stats", "", 403);
            a.call("PUT", "me", "{\"name\":\"Deniz\"}", 200);
            assertEquals("Deniz", a.get("me").get("name").asString());
            var body = json.writeValueAsString(Map.of("requestId", UUID.randomUUID(), "prompt", "task manager"));
            String result = a.call("POST", "projects", body, 200);
            String id = json.readTree(result).get("id").asString();
            assertEquals(id, json.readTree(a.call("POST", "projects", body, 200)).get("id").asString());
            assertEquals(9, a.get("me").get("balance").asInt());
            assertTrue(a.get("projects/" + id).isArray());
            b.login("other" + email);
            b.call("GET", "projects/" + id, "", 404);
            assertEquals(0, b.get("me").get("projects").size());
            assertEquals(1, b.get("me").get("history").size());
            a.call("POST", "logout", "", 204);
            a.call("GET", "me", "", 401);
            db.update("update account set role='ADMIN' where email=?", email);
            a.token = a.get("csrf").get("token").asString();
            a.call("POST", "login", "email=" + email + "&password=" + password, 204);
            assertTrue(a.get("admin/stats").get("users").asLong() >= 2);
        }
    }

    @Test void failedGenerationRollsBackDebit() {
        service.register(email, "Ada", password);
        assertThrows(IllegalArgumentException.class, () -> service.create(email, UUID.randomUUID(), ""));
        var view = service.dashboard(email);
        assertEquals(Workspace.GIFT, view.balance());
        assertTrue(view.projects().isEmpty());
        assertEquals(1, view.history().size());
        String hash = db.queryForObject("select password_hash from account where email=?", String.class, email);
        assertNotEquals(password, hash);
    }

    @Test void csrfAndSessionIsolation() throws Exception {
        try (var user = new Browser()) {
            user.login(email);
            user.token = null;
            user.call("POST", "projects", "{}", 403);
            user.call("PUT", "me", "{\"name\":\"Changed\"}", 403);
            assertEquals("Ada", user.get("me").get("name").asString());
            user.token = user.get("csrf").get("token").asString();
            user.call("POST", "projects", "{}", 400);
            user.call("GET", "projects/" + UUID.randomUUID(), "", 404);
        }
    }

    @Test void concurrentDebitsCannotOverdrawOrRewriteHistory() throws Exception {
        service.register(email, "Ada", password);
        var successes = new AtomicInteger();
        try (var pool = Executors.newFixedThreadPool(8)) {
            List<Callable<Void>> jobs = new ArrayList<>();
            for (int i = 0; i < 18; i++) jobs.add(() -> {
                try {
                    service.create(email, UUID.randomUUID(), "task manager");
                    successes.incrementAndGet();
                } catch (ResponseStatusException ex) {
                    assertEquals(409, ex.getStatusCode().value());
                }
                return null;
            });
            for (var future : pool.invokeAll(jobs)) future.get();
        }
        assertEquals(10, successes.get());
        var view = service.dashboard(email);
        assertEquals(0, view.balance());
        assertEquals(10, view.projects().size());
        assertEquals(11, view.history().size());
        assertEquals(0, view.history().stream().mapToLong(CreditTransaction.Entry::amount).sum());
        for (String statement : List.of("delete from credit_transaction where false",
                "update credit_transaction set amount=1 where false")) {
            var error = assertThrows(org.springframework.dao.DataAccessException.class, () -> db.execute(statement));
            assertTrue(error.getMostSpecificCause().getMessage().contains("append only"));
        }
    }
}
