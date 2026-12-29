package com.clinecan.backend.saas;

import com.clinecan.backend.llm.StructuredJson;
import com.clinecan.backend.model.AgentResponse;
import com.clinecan.backend.model.GeneratedFile;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;

@Component
@Profile("saas")
class OpenAiResponses {
    interface Transport { JsonNode post(String path, Map<String,Object> body) throws IOException, InterruptedException; }

    private final Transport transport;
    private static final String RULES = """
        Build the requested app as one self-contained index.html file. Return only the HTML document,
        including inline CSS and vanilla JavaScript. No external resources, network calls, or Markdown.
        """;

    @Autowired
    OpenAiResponses(@Value("${saas.ai.mode:simulation}") String mode,
                    @Value("${saas.ai.key:}") String key) {
        if ("simulation".equals(mode)) {
            transport = null;
            return;
        }
        if (!"openai".equals(mode) || key.isBlank()) throw new IllegalStateException("Invalid AI configuration");
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        transport = (path,body) -> {
            var request = HttpRequest.newBuilder(URI.create("https://api.openai.com/v1/responses" + path))
                    .timeout(Duration.ofSeconds(45)).header("Authorization","Bearer " + key)
                    .header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(StructuredJson.MAPPER.writeValueAsString(body))).build();
            var reply = client.send(request,HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (reply.statusCode()!=200 || reply.body().length()>1_500_000 || reply.body().contains(key))
                throw new IOException("Unverified provider result");
            return StructuredJson.parse(reply.body(),JsonNode.class);
        };
    }

    OpenAiResponses(Transport transport) { this.transport = transport; }

    boolean enabled() { return transport != null; }

    static final class InputRejected extends RuntimeException {}
    static final class Timeout extends RuntimeException {}

    private static int count(JsonNode node) {
        if (!node.isIntegralNumber() || !node.canConvertToInt() || node.asInt()<0)
            throw new IllegalArgumentException("Missing usage");
        return node.asInt();
    }

    GenerationProvider.Result generate(String prompt, ModelRate rate) {
        if (!enabled() || rate==ModelRate.DEMO || TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Invalid dispatch");
        Map<String,Object> body = new HashMap<>(Map.of("model",rate.model,"instructions",RULES,"input",prompt));
        try {
            // Count with the same model and input before allowing any billable request.
            int input = count(transport.post("/input_tokens", Map.copyOf(body)).path("input_tokens"));
            if (input>rate.maxInput) throw new InputRejected();
            body.put("max_output_tokens",rate.maxOutput);
            body.put("store",false);
            body.put("service_tier","default");
            return parse(transport.post("",body),rate,prompt);
        } catch (HttpTimeoutException timeout) {
            throw new Timeout();
        } catch (IOException failure) {
            throw new IllegalStateException("No verified cost");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted");
        }
    }

    private GenerationProvider.Result parse(JsonNode result, ModelRate rate, String prompt) {
        if (!rate.model.equals(result.path("model").asString(""))) throw new IllegalArgumentException("Unexpected model");
        var usage = result.path("usage");
        int in = count(usage.path("input_tokens"));
        int cached = count(usage.path("input_tokens_details").path("cached_tokens"));
        int out = count(usage.path("output_tokens"));
        long cost = rate.cost(in,cached,out);
        AgentResponse app = null;
        if ("completed".equals(result.path("status").asString("")) && in<=rate.maxInput && out<=rate.maxOutput) {
            StringBuilder html = new StringBuilder();
            for (var item : result.path("output")) {
                if (!"message".equals(item.path("type").asString(""))) continue;
                for (var part : item.path("content")) {
                    if ("output_text".equals(part.path("type").asString(""))) html.append(part.path("text").asString(""));
                }
            }
            String document = html.toString().strip();
            if (document.length()<=250_000 && document.indexOf(0)<0 &&
                    document.toLowerCase(Locale.ROOT).matches("(?s)(<!doctype html>|<html).*?</html>")) {
                app = new AgentResponse("clinecan-app",prompt,"COMPLETED",List.of(),
                    List.of(new GeneratedFile("index.html",document)),"LLM","",null,null,null,null,null);
            }
        }
        return new GenerationProvider.Result(app,in,out,cost,cached,rate);
    }
}
