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
        properties = {"server.servlet.session.cookie.secure=false", "saas.worker=false"})
class SaasTest {
    @LocalServerPort int port;
    @Autowired Workspace service;
    @Autowired GenerationQueue queue;
    @Autowired GenerationProvider provider;
    @Autowired AccountMail mail;
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    org.springframework.mail.javamail.JavaMailSender sender;

    String code() {
        var capture = org.mockito.ArgumentCaptor.forClass(jakarta.mail.internet.MimeMessage.class);
        org.mockito.Mockito.verify(sender, org.mockito.Mockito.atLeastOnce()).send(capture.capture());
        try {
            var parts=(jakarta.mail.Multipart)capture.getValue().getContent();
            return parts.getBodyPart(0).getContent().toString().lines().toList().getLast();
        } catch(Exception e){throw new AssertionError(e);}
    }

    @Test void mailThrottleAndFailure() {
        UUID owner=verified();
        org.mockito.Mockito.doThrow(new org.springframework.mail.MailSendException("offline")).when(sender)
            .send(org.mockito.ArgumentMatchers.any(jakarta.mail.internet.MimeMessage.class));
        mail.send(email,AccountMail.Purpose.RESET);
        mail.send(email,AccountMail.Purpose.RESET);
        assertEquals("FAILED",db.queryForObject("select state from mail_delivery where owner=?",String.class,owner));
        assertEquals(0,db.queryForObject("select count(*) from mail_token where owner=?",Integer.class,owner));
        for(String kind:List.of("VERIFY","RESET","SECURITY","WELCOME","PAID","REFUNDED","CHARGEBACK")){
            assertNotEquals(MailTemplate.render(kind,true,20),MailTemplate.render(kind,false,20));
        }
    }

    UUID verified() {
        service.register(email, "Ada", password);
        db.update("update account set verified=true where email=?", email);
        return db.queryForObject("select id from account where email=?", UUID.class, email);
    }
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
            a.call("GET", "payments/orders", "", 401);
            a.call("POST", "register", "{}", 403);
            a.login(email);
            String report=json.writeValueAsString(Map.of("kind","BUG","body","missing preview","requestId",UUID.randomUUID()));
            a.call("POST","feedback",report,403);
            a.call("GET","admin/feedback?state=OPEN","",403);
            assertEquals("USER", a.get("me").get("role").asString());
            a.call("GET", "admin/stats", "", 403);
            a.call("PUT", "me", "{\"name\":\"Deniz\"}", 200);
            assertEquals("Deniz", a.get("me").get("name").asString());
            var body = json.writeValueAsString(Map.of("requestId", UUID.randomUUID(), "prompt", "task manager"));
            a.call("GET", "admin/usage", "", 403);
            a.call("GET", "admin/sales", "", 403);
            a.call("POST", "admin/sales/" + UUID.randomUUID() + "/refund", "{}", 403);
            a.call("POST", "projects", body, 403);
            String verify = json.writeValueAsString(Map.of("token", code()));
            a.call("POST", "verify", verify, 200);
            a.call("POST", "verify", verify, 400);
            var csrf=a.token;
            a.token=null;
            a.call("POST","feedback",report,403);
            a.token=csrf;
            a.call("POST","feedback",report.replace("missing preview","sk-"+"a".repeat(32)),422);
            String ticket=json.readTree(a.call("POST","feedback",report,200)).asString();
            a.call("POST","feedback",report.replace("missing","other"),409);
            a.call("PUT","admin/feedback/"+ticket,"{}",403);
            assertEquals(ticket,a.get("feedback").get(0).get("id").asString());
            String result = a.call("POST", "projects", body, 202);
            String id = json.readTree(result).get("id").asString();
            assertEquals(id, json.readTree(a.call("POST", "projects", body, 202)).get("id").asString());
            assertEquals(0, a.get("me").get("balance").asInt());
            new GenerationWorker(queue, provider).tick();
            var done = a.get("jobs").get(0);
            assertEquals("COMPLETED", done.get("state").asString());
            assertEquals(2, done.get("inputTokens").asInt());
            assertTrue(done.get("outputTokens").asInt() > 0);
            id = done.get("projectId").asString();
            assertEquals(2, a.get("me").get("balance").asInt());
            assertTrue(a.get("projects/" + id).isArray());
            b.login("other" + email);
            assertEquals(0,b.get("feedback").size());
            b.call("GET", "projects/" + id, "", 404);
            b.call("GET","projects/" + id + "/archive","",404);
            String editor = "projects/" + id + "/editor";
            String update = json.writeValueAsString(Map.of("revision",0,"path","src/App.tsx","content","edited"));
            b.call("PUT",editor,update,404);
            a.call("PUT",editor,update,200);
            a.call("PUT",editor,update,409);
            String versions = "projects/" + id + "/versions";
            b.call("GET",versions,"",404);
            b.call("GET",versions+"/0","",404);
            String restore = json.writeValueAsString(Map.of("revision",1,"instruction","restore",
                "files",a.get(versions+"/0").get("files")));
            b.call("POST",versions,restore,404);
            a.call("POST",versions,restore,200);
            a.call("POST",versions,restore,409);
            assertEquals(a.get(versions+"/0").get("files"),a.get(editor).get("files"));
            assertEquals(2,a.get(versions).size());
            assertEquals(2,a.get("me").get("balance").asInt());
            a.call("GET","admin/finance","",403);
            a.call("PUT","admin/pricing","{}",403);
            a.call("POST","payments/orders",json.writeValueAsString(Map.of("sku","START","requestId",UUID.randomUUID())),403);
            assertEquals(0, b.get("me").get("projects").size());
            assertEquals(1, b.get("me").get("history").size());
            a.call("POST", "logout", "", 204);
            a.call("GET", "me", "", 401);
            db.update("update account set role='ADMIN' where email=?", email);
            a.token = a.get("csrf").get("token").asString();
            a.call("POST", "login", "email=" + email + "&password=" + password, 204);
            a.token=a.get("csrf").get("token").asString();
            assertTrue(a.get("admin/feedback?state=OPEN").isArray());
            var review=json.writeValueAsString(Map.of("previous","OPEN","state","REVIEW"));
            a.call("PUT","admin/feedback/"+ticket,review,200);
            a.call("PUT","admin/feedback/"+ticket,review,409);
            assertEquals("REVIEW",a.get("feedback").get(0).get("state").asString());
            assertTrue(a.get("admin/usage").isArray());
            assertTrue(a.get("admin/finance").has("estimatedTry"));
            assertEquals(0,a.get("admin/finance").get("realRevenue").asInt());
            assertEquals(3,a.get("admin/pricing").get("packs").size());
            assertTrue(a.get("admin/sales").get("orders").isArray());
            assertTrue(a.get("admin/stats").get("users").asLong() >= 2);
        }
    }

    @Test void failedGenerationRollsBackDebit() {
        verified();
        var job = queue.enqueue(email, UUID.randomUUID(), "test");
        new GenerationWorker(queue, prompt -> { throw new IllegalStateException(); }).tick();
        queue.finish(job.id(), null);
        assertEquals("FAILED", queue.list(email).getFirst().state());
        var view = service.dashboard(email);
        assertEquals(Workspace.GIFT, view.balance());
        assertTrue(view.projects().isEmpty());
        assertEquals(3, view.history().size());
        String hash = db.queryForObject("select password_hash from account where email=?", String.class, email);
        assertNotEquals(password, hash);
    }

    @Test void csrfAndSessionIsolation() throws Exception {
        try (var user = new Browser()) {
            user.login(email);
            user.token = null;
            user.call("POST", "projects", "{}", 403);
            user.call("POST", "payments/orders", "{}", 403);
            user.call("POST", "payments/webhook", "{}", 403);
            user.call("PUT", "me", "{\"name\":\"Changed\"}", 403);
            assertEquals("Ada", user.get("me").get("name").asString());
            user.token = user.get("csrf").get("token").asString();
            user.call("POST", "projects", "{}", 400);
            user.call("GET", "projects/" + UUID.randomUUID(), "", 404);
        }
    }

    @Test void concurrentDebitsCannotOverdrawOrRewriteHistory() throws Exception {
        queue.limits(verified(), 100, 100);
        var successes = new AtomicInteger();
        try (var pool = Executors.newFixedThreadPool(8)) {
            List<Callable<Void>> jobs = new ArrayList<>();
            for (int i = 0; i < 18; i++) jobs.add(() -> {
                try {
                    queue.enqueue(email, UUID.randomUUID(), "task manager");
                    successes.incrementAndGet();
                } catch (ResponseStatusException ex) {
                    assertEquals(409, ex.getStatusCode().value());
                }
                return null;
            });
            for (var future : pool.invokeAll(jobs)) future.get();
        }
        assertEquals(1, successes.get());
        assertEquals(0, service.dashboard(email).balance());
        for (var job : queue.list(email)) queue.cancel(email, job.id());
        var view = service.dashboard(email);
        assertEquals(3, view.balance());
        assertEquals(0, view.projects().size());
        assertEquals(3, view.history().size());
        assertEquals(3, view.history().stream().mapToLong(CreditTransaction.Entry::amount).sum());
        for (String statement : List.of("delete from credit_transaction where false",
                "update credit_transaction set amount=1 where false")) {
            var error = assertThrows(org.springframework.dao.DataAccessException.class, () -> db.execute(statement));
            assertTrue(error.getMostSpecificCause().getMessage().contains("append only"));
        }
    }

    @Test void cancelDuringProviderReleasesOnceWithoutWaitingForWallet() throws Exception {
        verified();
        var job = queue.enqueue(email, UUID.randomUUID(), "task manager");
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var worker = new GenerationWorker(queue, prompt -> {
            assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
            started.countDown();
            try { assertTrue(release.await(5, TimeUnit.SECONDS)); }
            catch (InterruptedException e) { throw new AssertionError(e); }
            return provider.generate(prompt);
        });
        try (var pool = Executors.newSingleThreadExecutor()) {
            var running = pool.submit(worker::tick);
            assertTrue(started.await(5, TimeUnit.SECONDS));
            queue.cancel(email, job.id());
            queue.cancel(email, job.id());
            release.countDown();
            running.get();
        }
        var cancelled = queue.list(email).getFirst();
        assertEquals("CANCELLED", cancelled.state());
        assertEquals(0, cancelled.charged());
        assertTrue(cancelled.costMicros() > 0);
        assertEquals(3, service.dashboard(email).balance());
        assertEquals(3, service.dashboard(email).history().size());
    }

    @Test void simultaneousRetriesReserveOnce() throws Exception {
        verified();
        UUID key = UUID.randomUUID();
        try (var pool = Executors.newFixedThreadPool(6)) {
            var results = pool.invokeAll(Collections.nCopies(12,
                    (Callable<UUID>) () -> queue.enqueue(email, key, "same").id()));
            UUID id = results.getFirst().get();
            for (var result : results) assertEquals(id, result.get());
            assertEquals(0, service.dashboard(email).balance());
            assertEquals(2, service.dashboard(email).history().size());
            queue.cancel(email, id);
        }
    }

    @Test void expiredVerificationAndForeignCancelAreRejected() {
        verified();
        UUID job = queue.enqueue(email, UUID.randomUUID(), "prompt").id();
        String other = "other" + email;
        service.register(other, "Other", password);
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> queue.cancel(other, job)).getStatusCode().value());
        queue.cancel(email, job);
        mail.send(other, AccountMail.Purpose.VERIFY);
        String token = code();
        db.update("update mail_token set expires_at=now() where owner=(select id from account where email=?)", other);
        assertThrows(ResponseStatusException.class, () -> mail.consume(token, null));
        assertFalse(service.dashboard(other).verified());
    }

    @Test void cappedUsageAndIdempotency() {
        UUID owner = verified();
        UUID request = UUID.randomUUID();
        queue.limits(owner, 3, 100);
        var job = queue.enqueue(email, request, "task manager");
        assertEquals(job.id(), queue.enqueue(email, request, job.prompt()).id());
        assertEquals(422, assertThrows(ResponseStatusException.class,
            () -> queue.enqueue(email, request, "different")).getStatusCode().value());
        assertEquals(429, assertThrows(ResponseStatusException.class,
            () -> queue.enqueue(email, UUID.randomUUID(), "daily")).getStatusCode().value());
        queue.limits(owner, 100, 3);
        assertEquals(429, assertThrows(ResponseStatusException.class,
            () -> queue.enqueue(email, UUID.randomUUID(), "monthly")).getStatusCode().value());
        assertEquals(job.id(), queue.claim().orElseThrow().id());
        var usage = new GenerationProvider.Result(provider.generate(job.prompt()).response(), 100, 1000);
        queue.finish(job.id(), usage);
        queue.finish(job.id(), usage);
        var done = queue.enqueue(email, request, job.prompt());
        assertEquals(4200, done.costMicros());
        assertEquals(2, done.charged());
        assertEquals(1, service.dashboard(email).balance());
        assertEquals(1, service.dashboard(email).projects().size());
    }

    @Test void expiredWorkerAndOverBudgetResultsCannotCharge() {
        verified();
        var job = queue.enqueue(email, UUID.randomUUID(), "task manager");
        queue.claim();
        db.update("update generation set started_at=now()-interval '6 minutes' where id=?", job.id());
        queue.expire();
        queue.finish(job.id(), provider.generate(job.prompt()));
        var next = queue.enqueue(email, UUID.randomUUID(), "task manager");
        queue.claim();
        queue.finish(next.id(), new GenerationProvider.Result(provider.generate(next.prompt()).response(), 1, 3000));
        assertEquals(3, service.dashboard(email).balance());
        assertTrue(queue.list(email).stream().allMatch(j -> j.state().equals("FAILED")));
    }

    @Test void resetInvalidatesSessionsAndOneTimeCode() throws Exception {
        try (var user = new Browser()) {
            user.login(email);
            mail.send(email, AccountMail.Purpose.RESET);
            var token = code();
            assertThrows(ResponseStatusException.class, () -> mail.consume(token, null));
            String fresh = UUID.randomUUID().toString();
            mail.consume(token, fresh);
            assertThrows(ResponseStatusException.class, () -> mail.consume(token, fresh));
            user.call("GET", "me", "", 401);
            user.token = user.get("csrf").get("token").asString();
            user.call("POST", "login", "email=" + email + "&password=" + password, 401);
            user.call("POST", "login", "email=" + email + "&password=" + fresh, 204);
        }
    }

    @Autowired ProjectEditor editor;
    @Autowired GithubPreview github;

    @Autowired BetaFeedback feedback;
    @Test void concurrentReportsAreBoundedAndIdempotent() throws Exception {
        verified();
        var shared=new BetaFeedback.Report(UUID.randomUUID(),"IDEA","Tablet mode");
        try(var pool=Executors.newFixedThreadPool(8)){
            var ids=new HashSet<UUID>();
            for(var f:pool.invokeAll(Collections.nCopies(16,(Callable<UUID>)()->feedback.submit(()->email,shared))))
                ids.add(f.get(15,TimeUnit.SECONDS));
            assertEquals(1,ids.size());
            Callable<Integer> submit=()->{
                try {
                    feedback.submit(()->email,new BetaFeedback.Report(UUID.randomUUID(),"BUG","Missing preview"));
                    return 1;
                } catch(ResponseStatusException e){
                    assertEquals(429,e.getStatusCode().value());
                    return 0;
                }
            };
            int added=0;
            for(var f:pool.invokeAll(Collections.nCopies(12,submit))) added+=f.get(15,TimeUnit.SECONDS);
            assertEquals(4,added);
            assertEquals(5,feedback.mine(()->email).size());
            assertEquals(3,service.dashboard(email).balance());
        }
    }

    @Test void simultaneousOwnersAndRetries() throws Exception {
        var users=new ArrayList<String>();
        for(int i=0;i<12;i++){
            String address=i+email;
            service.register(address,"Ada",password);
            db.update("update account set verified=true where email=?",address);
            users.add(address);
        }
        var requests=new ArrayList<Callable<UUID>>();
        for(String address: users) {
            UUID key=UUID.randomUUID();
            for(int i=0;i<8;i++) requests.add(()->queue.enqueue(address,key,"demo").id());
        }
        Collections.shuffle(requests);
        long start=System.nanoTime();
        try(var pool=Executors.newFixedThreadPool(12)){
            var jobs=new HashSet<UUID>();
            for(var f:pool.invokeAll(requests)) jobs.add(f.get());
            assertEquals(users.size(),jobs.size());
            for(String address:users){
                var job=queue.list(address).getFirst();
                assertEquals(0,service.dashboard(address).balance());
                queue.cancel(address,job.id());
                assertEquals(3,service.dashboard(address).balance());
            }
        }
        System.out.println("beta64 12 users 96 admissions plus refunds ms="+(System.nanoTime()-start)/1000000);
    }

    @Test void meteredForkAndHistoryQuota() throws Exception {
        UUID owner=verified(), id=UUID.randomUUID();
        var initial=Starter.build("[WEB:tasks] Demo").files();
        db.update("insert into project(id,owner,request_id,name,prompt,files,created_at) values(?,?,?,'demo','demo',?,now())",
            id,owner,UUID.randomUUID(),json.writeValueAsString(initial));
        var session=new org.springframework.mock.web.MockHttpSession();
        var state=github.start(()->email,id,session);
        assertEquals("SIMULATION",github.simulate(()->email,id,session,state).mode());
        assertThrows(ResponseStatusException.class,()->github.simulate(()->email,id,session,state));
        var input=new ProjectEditor.Fork(UUID.randomUUID(),0L,"Add help",ModelRate.ECONOMY,ModelRate.ECONOMY.hold());
        var job=editor.fork(()->email,id,input);
        assertEquals(job.id(),editor.fork(()->email,id,input).id());
        new GenerationWorker(queue,provider).tick();
        var done=queue.list(email).getFirst();
        assertEquals("COMPLETED",done.state());
        assertTrue(done.charged()>0 && done.charged()<=job.reserved());
        assertNotEquals(id,done.projectId());
        assertEquals(done.projectId(),editor.candidates(()->email,id).getFirst().id());
        assertTrue(editor.load(()->email,done.projectId()).files().getFirst().content().contains("Add help"));
        assertEquals(initial,editor.load(()->email,id).files());
        long start=System.nanoTime();
        for(long revision=0; revision<30; revision++)
            editor.save(()->email,id,new ProjectEditor.Edit(revision,"style.css","body{opacity:1} /*"+revision+"*/"));
        assertEquals(25,editor.history(()->email,id).size());
        System.out.println("storage52 30 writes ms="+(System.nanoTime()-start)/1000000+" snapshots="+db.queryForMap(
            "select sum(octet_length(files)) as logical_bytes,sum(pg_column_size(files)) as file_bytes from project_version where project_id=?",id));
        assertFalse(WorkspaceQuota.fits(db,owner,WorkspaceQuota.BYTES,true));
        for(int i=2;i<50;i++) db.update("insert into project(id,owner,request_id,name,prompt,files,created_at) values(?,?,?,'x','x','[]',now())",UUID.randomUUID(),owner,UUID.randomUUID());
        assertEquals(507,assertThrows(ResponseStatusException.class,()->queue.enqueue(email,UUID.randomUUID(),"blocked")).getStatusCode().value());
    }

    @Autowired BetaOperations ops;

    @Test void pausedQueueAndPrivacyLifecycle(){
        UUID owner=verified();
        queue.enqueue(email,UUID.randomUUID(),"private");
        ops.pause(new BetaOperations.Pause(true));
        try{
            assertThrows(ResponseStatusException.class,()->queue.enqueue(email,UUID.randomUUID(),"stop"));
            assertTrue(queue.claim().isEmpty());
            assertEquals(3,service.dashboard(email).balance());
            assertEquals(0,queue.list(email).getFirst().charged());
            assertEquals(true,ops.monitor().get("paused"));
        } finally {ops.pause(new BetaOperations.Pause(false));}
        queue.enqueue(email,UUID.randomUUID(),"task manager");
        new GenerationWorker(queue,provider).tick();
        UUID id=service.dashboard(email).projects().getFirst().id();
        var data=json.writeValueAsString(ops.export(()->email).getBody());
        assertTrue(data.contains(id.toString()));
        assertFalse(data.contains("password_hash"));
        assertThrows(ResponseStatusException.class,()->ops.remove(()->email,id,new BetaOperations.Confirm("invalid",id.toString())));
        ops.remove(()->email,id,new BetaOperations.Confirm(password,id.toString()));
        assertTrue(service.dashboard(email).projects().isEmpty());
        assertThrows(ResponseStatusException.class,()->editor.load(()->email,id));
        var session=new org.springframework.mock.web.MockHttpSession();
        ops.close(()->email,new BetaOperations.Confirm(password,"DELETE"),session);
        assertTrue(session.isInvalid());
        assertEquals(0,db.queryForObject("select count(*) from account where email=?",Integer.class,email));
        assertTrue(db.queryForObject("select count(*) from credit_transaction where owner=?",Integer.class,owner)>0);
    }
}
