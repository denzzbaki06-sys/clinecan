import test from "node:test";
import assert from "node:assert/strict";
import { agentUrl } from "../src/services/agentApi.ts";
import { checkReadiness, errorMessage, sandboxLabels, waitForBackend } from "../src/services/readiness.ts";
import { runExecution } from "../src/services/executionApi.ts";

const demo = { backend: "READY", generationMode: "DEMO", llmConfigured: false, sandbox: "READY" };
const check = () => checkReadiness(new AbortController().signal);

test("readiness uses the run API origin and distinguishes Docker from generation mode", async t => {
  for (const sandbox of Object.keys(sandboxLabels)) {
    for (const llmConfigured of [true, false]) {
      const generationMode = llmConfigured ? "LLM" : "DEMO";
      t.mock.method(globalThis, "fetch", async (url, options) => {
        assert.equal(url, "http://localhost:8080/api/agent/readiness");
        assert.equal(options.cache, "no-store");
        return Response.json({ ...demo, sandbox, generationMode, llmConfigured });
      });
      assert.deepEqual(await check(), { sandbox, generationMode });
      t.mock.restoreAll();
    }
  }
});

test("incomplete or contradictory readiness never reports connected", async t => {
  for (const data of [null, {}, {backend:"DOWN"}, {sandbox:"unknown"}, {llmConfigured:true}, {generationMode:"fake"}]) {
    t.mock.method(globalThis, "fetch", async () => Response.json(data && Object.keys(data).length ? {...demo,...data} : data));
    await assert.rejects(check(), /hazır değil/);
    t.mock.restoreAll();
  }
});

for (const status of [404, 503]) {
  test(`HTTP ${status} on readiness and execution does not expose the response body`, async t => {
    t.mock.method(globalThis, "fetch", async () => new Response("private", {status}));
    for (const request of [check, () => runExecution("test", () => {})]) {
      await assert.rejects(request(), e => e.message.includes(String(status)) && !e.message.includes("private"));
    }
  });
}

test("timeout, cancellation and network errors are distinct", () => {
  assert.match(errorMessage(new DOMException("", "TimeoutError")), /zaman aşımına/);
  assert.match(errorMessage(new DOMException("", "AbortError")), /iptal/);
  assert.match(errorMessage(new TypeError("fetch failed")), /ulaşılamadı/);
});

test("Render accepts a service origin or run endpoint and rejects unsafe or retired URLs", () => {
  const base = "https://example.onrender.com";
  for (const suffix of ["", "/", "/api/agent/run", "/api/agent/run/"]) {
    assert.equal(agentUrl(base + suffix), base + "/api/agent/run");
  }
  for (const url of ["http://example.onrender.com", base + "/other", base + "?key=test",
      "https://user@example.onrender.com", "https://clinecan-production.up.railway.app/api/agent/run"]) {
    assert.equal(agentUrl(url), "");
  }
});

test("cold start retries transient responses without creating projects", async t => {
  let calls = 0;
  let waiting = false;
  t.mock.method(globalThis, "fetch", async (url, opts) => {
    assert.match(url, /readiness$/);
    assert.equal(opts.method, undefined);
    calls++;
    if (calls === 1) return new Response("", {status: 503});
    if (calls === 2) throw new DOMException("", "TimeoutError");
    return Response.json(demo);
  });
  const ready = await waitForBackend(new AbortController().signal, () => { waiting = true; }, [1, 1]);
  assert.equal(ready.generationMode, "DEMO");
  assert.equal(waiting, true);
  assert.equal(calls, 3);
});

test("404 and rate limits stop retries immediately", async t => {
  for (const status of [404, 429]) {
    const request = t.mock.method(globalThis, "fetch", async () => new Response("", {status}));
    await assert.rejects(waitForBackend(new AbortController().signal, () => {}, [1]));
    assert.equal(request.mock.callCount(), 1);
    t.mock.restoreAll();
  }
});

test("offline cancels the next probe", async t => {
  const request = t.mock.method(globalThis, "fetch", async () => new Response("", {status: 502}));
  const controller = new AbortController();
  await assert.rejects(waitForBackend(controller.signal, () => controller.abort()), {name:"AbortError"});
  assert.equal(request.mock.callCount(), 1);
});
