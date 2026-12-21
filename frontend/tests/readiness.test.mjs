import test from "node:test";
import assert from "node:assert/strict";
import { checkReadiness, errorMessage, sandboxLabels } from "../src/services/readiness.ts";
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
