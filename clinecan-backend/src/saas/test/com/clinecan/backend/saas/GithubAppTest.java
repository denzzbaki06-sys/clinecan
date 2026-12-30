package com.clinecan.backend.saas;

import com.clinecan.backend.model.GeneratedFile;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.MockHttpSession;
import tools.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.ByteBuffer;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.Flow;
import java.io.ByteArrayOutputStream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GithubAppTest {
    final MockHttpSession session=new MockHttpSession();
    final ProjectEditor editor=mock(ProjectEditor.class);
    final UUID project=UUID.randomUUID();
    final Principal user=()->"buyer@example.org";
    final ObjectMapper json=new ObjectMapper();
    final String head="a".repeat(40);
    String current=head, visibility="PRIVATE";
    int writes,revoked;
    GithubApp app;

    private String body(HttpRequest req){
        var bytes=new ByteArrayOutputStream();
        req.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<ByteBuffer>(){
            public void onSubscribe(Flow.Subscription s){s.request(Long.MAX_VALUE);}
            public void onNext(ByteBuffer buffer){
                byte[] data=new byte[buffer.remaining()];
                buffer.get(data);
                bytes.writeBytes(data);
            }
            public void onComplete(){}
            public void onError(Throwable error){fail(error);}
        });
        return bytes.toString(java.nio.charset.StandardCharsets.UTF_8);
    }
    @BeforeEach void setup() throws Exception {
        var client=new GithubClient("test-client","dummy",json,req->{
            if(req.uri().getHost().equals("github.com")){
                assertEquals("/login/oauth/access_token",req.uri().getPath());
                assertTrue(json.readTree(body(req)).path("code_verifier").asString().length()>=43);
                return json.readTree("{\"access_token\":\"ghu_dummy\",\"expires_in\":28800}");
            }
            assertEquals("api.github.com",req.uri().getHost());
            if(req.method().equals("DELETE")){
                assertEquals("/applications/test-client/token",req.uri().getPath());
                revoked++;
                return json.createObjectNode();
            }
            assertEquals("Bearer ghu_dummy",req.headers().firstValue("Authorization").orElseThrow());
            if(req.uri().getPath().equals("/user")) return json.readTree("{\"login\":\"tester\",\"id\":8}");
            assertEquals("/graphql",req.uri().getPath());
            var payload=json.readTree(body(req));
            String query=payload.get("query").asString();
            if(query.startsWith("mutation")){
                writes++;
                var input=payload.get("variables").get("input");
                assertEquals(head,input.get("expectedHeadOid").asString());
                assertEquals("ref",input.get("branch").get("id").asString());
                var files=input.get("fileChanges").get("additions");
                assertEquals(2,files.size());
                assertEquals("app.js",files.get(0).get("path").asString());
                assertEquals("bmV3",files.get(0).get("contents").asString());
                return json.readTree("{\"data\":{\"createCommitOnBranch\":{\"commit\":{\"oid\":\""+"b".repeat(40)+"\"}}}}");
            }
            if(query.contains("defaultBranchRef")) return json.readTree("""
                {"data":{"repository":{"nameWithOwner":"user/app","id":"repo","visibility":"%s",
                "isArchived":false,"viewerPermission":"WRITE","defaultBranchRef":{"name":"main",
                "id":"ref","target":{"oid":"%s"}}}}}
                """.formatted(visibility,current));
            return json.readTree("""
                {"data":{"node":{"id":"repo","f0":{"text":"old","isBinary":false,"isTruncated":false},
                "f1":null,"f2":{"text":"same","isBinary":false,"isTruncated":false}}}}
                """);
        });
        app=new GithubApp(editor,new GithubAuthorization("test-client",
            URI.create("https://example.org/api/saas/github/callback")),client);
        when(editor.load(user,project)).thenReturn(new ProjectEditor.Document(1,List.of(
            new GeneratedFile("app.js","new"),new GeneratedFile("index.html","hi"),new GeneratedFile("same.txt","same"))));
        String url=app.connect(user,session,project).get("url");
        UUID state=UUID.fromString(url.split("state=")[1].split("&")[0]);
        app.callback(user,session,state,"dummy-code");
        assertThrows(SecurityException.class,()->app.callback(user,session,state,"dummy-code"));
        assertEquals("tester",app.status(user,session).login());
    }
    GithubApp.Review preview(){
        return app.preview(user,session,new GithubApp.Select(project,1,"user/app"));
    }
    @Test void explicitConsentOnceAndRevoke(){
        var review=preview();
        assertEquals(2,review.changes().size());
        assertEquals("old",review.changes().getFirst().before());
        assertNull(review.changes().getLast().before());
        assertThrows(SecurityException.class,()->app.commit(user,session,new GithubApp.Confirm(review.approval(),false)));
        assertEquals(0,writes);
        var yes=new GithubApp.Confirm(preview().approval(),true);
        app.commit(user,session,yes);
        assertThrows(SecurityException.class,()->app.commit(user,session,yes));
        assertEquals(1,writes);
        app.disconnect(user,session);
        assertEquals(1,revoked);
        assertNull(app.status(user,session).login());
        assertThrows(SecurityException.class,this::preview);
    }
    @Test void rejectDriftAndPublicTargets(){
        var yes=new GithubApp.Confirm(preview().approval(),true);
        current="c".repeat(40);
        assertThrows(SecurityException.class,()->app.commit(user,session,yes));
        visibility="PUBLIC";
        assertThrows(SecurityException.class,this::preview);
        visibility="PRIVATE";
        current=head;
        var next=new GithubApp.Confirm(preview().approval(),true);
        assertThrows(SecurityException.class,()->app.commit(()->"other",session,next));
        when(editor.load(user,project)).thenReturn(new ProjectEditor.Document(2,List.of()));
        assertThrows(SecurityException.class,()->app.commit(user,session,next));
        assertEquals(0,writes);
    }
}
