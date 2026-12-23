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
        Return a JSON object with string fields html, css, js, server. No Markdown.
        html is index.html linking style.css and app.js. Use vanilla JavaScript, no external dependencies.
        For [FULLSTACK] include a working Node.js server.mjs using only node:http and node:fs,
        serving the three static files by explicit allowlist and a JSON API used by app.js.
        Provide local fallback data for offline preview. Otherwise server must be empty.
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
            body.put("reasoning",Map.of("effort","none"));
            body.put("text",Map.of("format",Map.of("type","json_object")));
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
            try {
                var source=StructuredJson.MAPPER.readTree(html.toString());
                var files=new ArrayList<GeneratedFile>();
                boolean full=prompt.startsWith("[FULLSTACK]");
                for (String key : full ? List.of("html","css","js","server") : List.of("html","css","js")) {
                    String content=source.path(key).asString("");
                    if (!source.path(key).isString() || content.isBlank() || content.length()>100000 || content.indexOf(0)>=0)
                        throw new IllegalArgumentException();
                    files.add(new GeneratedFile(switch(key) {
                        case "html" -> "index.html";
                        case "js" -> "app.js";
                        case "css" -> "style.css";
                        default -> "server.mjs";
                    },content));
                }
                app=new AgentResponse("clinecan-app",prompt,"COMPLETED",List.of(),files,"LLM","",null,null,null,null,null);
            } catch (RuntimeException invalid) {
                // Preserve verified token costs even when no usable project was produced.
            }
        }
        return new GenerationProvider.Result(app,in,out,cost,cached,rate);
    }
}
