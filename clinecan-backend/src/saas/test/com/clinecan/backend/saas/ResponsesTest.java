package com.clinecan.backend.saas;

import com.clinecan.backend.llm.StructuredJson;
import com.clinecan.backend.model.GeneratedFile;
import org.junit.jupiter.api.Test;
import java.net.http.HttpTimeoutException;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static com.clinecan.backend.saas.ModelRate.*;

class ResponsesTest {
    @Test void responseMeteringAndDynamicCredits() {
        for (var model : List.of(ECONOMY,ADVANCED)) {
            var calls = new AtomicInteger();
            var api = new OpenAiResponses((path,body) -> {
                calls.incrementAndGet();
                assertEquals(model.model,body.get("model"));
                if (path.equals("/input_tokens")) return StructuredJson.MAPPER.readTree("{\"input_tokens\":3000}");
                assertEquals(model.maxOutput,body.get("max_output_tokens"));
                assertEquals(false,body.get("store"));
                return StructuredJson.MAPPER.readTree("""
                    {"status":"completed","model":"%s","usage":{"input_tokens":3000,
                    "input_tokens_details":{"cached_tokens":2000},"output_tokens":1000},
                    "output":[{"type":"message","content":[{"type":"output_text","text":"{\\"html\\":\\"<html>Hello</html>\\",\\"js\\":\\"alert(1)\\",\\"css\\":\\"body{}\\",\\"server\\":\\"export {}\\"}"}]}]}
                    """.formatted(model.model));
            });
            var result = api.generate("[FULLSTACK] demo",model);
            assertEquals(2,calls.get());
            assertEquals(2000,result.cached());
            assertEquals(model==ECONOMY ? 5400 : 18000,result.providerMicros());
            assertEquals(model==ECONOMY ? 2 : 5,result.credits());
            assertEquals(4,result.response().files().size());
            assertEquals("index.html",result.response().files().getFirst().path());
        }
    }

    @Test void failClosedBeforePaidRequestAndOnMissingUsage() {
        assertFalse(new OpenAiResponses("simulation","").enabled());
        assertThrows(IllegalStateException.class, () -> new OpenAiResponses("openai",""));
        var large = new OpenAiResponses((path,body) -> {
            assertEquals("/input_tokens",path);
            return StructuredJson.MAPPER.readTree("{\"input_tokens\":9000}");
        });
        assertThrows(OpenAiResponses.InputRejected.class, () -> large.generate("test",ADVANCED));
        var timeout = new OpenAiResponses((path,body) -> { throw new HttpTimeoutException("timeout"); });
        assertThrows(OpenAiResponses.Timeout.class, () -> timeout.generate("test",ECONOMY));
        var missing = new OpenAiResponses((path,body) -> StructuredJson.MAPPER.readTree(path.isEmpty()
                ? "{\"model\":\"gpt-5.4-mini-2026-03-17\"}" : "{\"input_tokens\":10}"));
        assertThrows(IllegalArgumentException.class, () -> missing.generate("test",ECONOMY));
        assertThrows(IllegalArgumentException.class, () -> ADVANCED.cost(1,2,0));
    }

    @Test void archiveRejectsTraversalAndDuplicateNames() {
        for (String path : List.of("../x","dir/../../x","/absolute","C:/file","dir\\file",".env")) {
            assertThrows(org.springframework.web.server.ResponseStatusException.class,
                    () -> ProjectEditor.zip(List.of(new GeneratedFile(path,"content"))));
        }
        assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> ProjectEditor.zip(
            List.of(new GeneratedFile("file.ts",""),new GeneratedFile("FILE.ts",""))));
    }

    @Test void mockIsAbsentOutsideIsolatedLocalProfile() {
        for (String profile : List.of("staging","commercial","prod","production")) {
            try (var ctx = new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
                ctx.getEnvironment().setActiveProfiles("saas","local",profile);
                org.springframework.test.context.support.TestPropertySourceUtils
                        .addInlinedPropertiesToEnvironment(ctx,"saas.payments.mode=mock","server.address=127.0.0.1");
                ctx.register(MockPayments.class);
                ctx.refresh();
                assertTrue(ctx.getBeansOfType(MockPayments.class).isEmpty());
            }
        }
    }
}
