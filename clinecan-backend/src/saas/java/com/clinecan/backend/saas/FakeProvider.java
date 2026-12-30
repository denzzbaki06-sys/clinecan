package com.clinecan.backend.saas;

import com.clinecan.backend.model.AgentResponse;
import com.clinecan.backend.model.GeneratedFile;
import com.clinecan.backend.service.AgentService;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.regex.Pattern;

interface GenerationProvider {
    record Result(AgentResponse response, int input, int output, long providerMicros, int cached, ModelRate rate) {
        Result(AgentResponse response, int input, int output, long providerMicros) {
            this(response, input, output, providerMicros, 0, ModelRate.DEMO);
        }
        Result(AgentResponse response, int input, int output) {
            this(response, input, output, input * 2L + output * 4L);
        }

        public Result {
            if (input < 0 || output < 0 || providerMicros < 0 || cached < 0 || cached > input) throw new IllegalArgumentException();
        }
        long micros() { return rate.cost(input, cached, output); }
        int credits() { return ModelRate.credits(micros()); }
    }
    // Some providers return metered usage even on an unsuccessful request.
    final class BilledFailure extends RuntimeException {
        final Result usage;
        BilledFailure(int input, int output, long providerMicros) {
            usage = new Result(null, input, output, providerMicros);
        }
    }

    Result generate(String prompt);
    default Result generate(String prompt, ModelRate rate) {
        Result result = generate(prompt);
        if (rate == ModelRate.DEMO) return result;
        return new Result(result.response(), result.input(), result.output(),
            rate.cost(result.input(),0,result.output()), 0, rate);
    }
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
        AgentResponse response = Starter.build(prompt);
        if (response == null) response = prompt.startsWith("[FULLSTACK]") ? fullStack(prompt) : agent.run(prompt);
        int output = response.files().stream().mapToInt(f -> tokens(f.path()) + tokens(f.content())).sum();
        return new Result(response, tokens(prompt), output);
    }

    private AgentResponse fullStack(String prompt) {
        return new AgentResponse("local-demo",prompt,"COMPLETED",java.util.List.of(),java.util.List.of(
            new GeneratedFile("index.html","""
                <!doctype html><meta charset="utf-8"><link rel="stylesheet" href="style.css">
                <h1>Görevler</h1><ul></ul><script src="app.js"></script>
                """),
            new GeneratedFile("style.css","body{font:18px system-ui;margin:3rem;color:#204043}"),
            new GeneratedFile("app.js","""
                fetch('/api/tasks').then(r=>r.json()).catch(()=>['Önizleme']).then(tasks=>{
                  for(const task of tasks) {
                    const item=document.createElement('li');
                    item.textContent=task;
                    document.querySelector('ul').append(item);
                  }
                });
                """),
            new GeneratedFile("server.mjs","""
                import {createServer} from 'node:http';
                import {readFileSync} from 'node:fs';
                createServer((req,res)=>{
                  if(req.url==='/api/tasks') return res.writeHead(200,{'Content-Type':'application/json'}).end('["Demo"]');
                  const file=new Map([['/','index.html'],['/style.css','style.css'],['/app.js','app.js']]).get(req.url);
                  if(!file) return res.writeHead(404).end();
                  res.end(readFileSync(new URL(file,import.meta.url)));
                }).listen(3000,'127.0.0.1');
                """)),"DEMO","",null,null,null,null,null);
    }
}
