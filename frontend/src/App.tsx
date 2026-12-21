import { useEffect, useState, useRef } from "react";
import { Sidebar } from "./components/Sidebar";
import type { Page } from "./components/Sidebar";
import { Hero } from "./components/Hero";
import { suggestions } from "./types/suggestions";
import { PromptComposer } from "./components/PromptComposer";
import { AgentPanel } from "./components/AgentPanel";
import { DeveloperPanel } from "./components/DeveloperPanel";
import { useReadiness } from "./useReadiness";
import { sandboxLabels, errorMessage } from "./services/readiness";
import type {
  AgentResponse,
  TerminalEvent,
} from "./types/agent";
import { executionEvents, modeLabel } from "./services/execution";
import { runExecution, liveSteps, terminalEvent, executionResult } from "./services/executionApi";
import type { Progress, ExecutionSnapshot } from "./services/executionApi";
import "./App.css";
function event(message: string, error = false): TerminalEvent {
  return { time: new Date().toLocaleTimeString("tr-TR"), message, error };
}
function App() {
  const [live, setLive] = useState<Progress[]>([]);
  const [execution, setExecution] = useState<ExecutionSnapshot | null>(null);
  const active = useRef<AbortController | null>(null);
  useEffect(() => () => active.current?.abort(), []);
  const { ready, failure, warming, check } = useReadiness();
  const connection = ready ? "Bağlı" : failure ? "Çevrimdışı" : warming ? "Sunucu bekleniyor…" : "Kontrol ediliyor…";
  const mode = ready ? modeLabel(ready.generationMode, null) : "Mod bilinmiyor";
  const sandbox = ready ? sandboxLabels[ready.sandbox] : "Durum bilinmiyor";
  const [page, setPage] = useState<Page>("Ana Sayfa");
  const [prompt, setPrompt] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [result, setResult] = useState<AgentResponse | null>(null);
  const [runs, setRuns] = useState<Record<string, ExecutionSnapshot>>({});
  const [history, setHistory] = useState<AgentResponse[]>([]);
  const [events, setEvents] = useState<TerminalEvent[]>(() => [
    event("Clinecan çalışma alanı açıldı."),
  ]);
  function suggest(text: string) {
    setPrompt(text);
    setError("");
    setPage("Ana Sayfa");
    setTimeout(() => document.getElementById("prompt")?.focus(), 0);
  }
  function reset() {
    if (busy) return;
    setPrompt("");
    setResult(null);
    setExecution(null); setLive([]);
    setError("");
    setPage("Ana Sayfa");
    setEvents([event("Yeni proje başlatıldı.")]);
  }
  function selectProject(r: AgentResponse) {
    if (busy) return;
    setResult(r);
    setExecution(runs[r.execution.id] ?? null); setLive(runs[r.execution.id]?.events ?? []);
    setPrompt(r.originalPrompt);
    setError(
      r.status === "FAILED"
        ? "Bu proje doğrulanamadı. Agent adımlarını incele."
        : "",
    );
    setPage("Ana Sayfa");
    setEvents([
      event(
        "Bu oturumdaki proje açıldı. Aşağıdaki adımlar kayıtlı sonuçtan alındı.",
      ),
      ...executionEvents(r),
    ]);
  }
  async function submit() {
    if (busy || !ready) return;
    if (!prompt.trim()) {
      setError("Bir fikre ihtiyacımız var. Projeni birkaç kelimeyle anlat.");
      return;
    }
    setBusy(true);
    setError("");
    setResult(null);
    setExecution(null); setLive([]);
    setEvents([event("İstek backend’e gönderildi. Sonuç bekleniyor.")]);
    try {
      active.current = new AbortController();
      const snapshot = await runExecution(prompt.trim(), progress => {
        setLive(prev => [...prev, progress]);
        setEvents(prev => [...prev, terminalEvent(progress)]);
      }, { signal: active.current.signal });
      setExecution(snapshot);
      setRuns(prev => Object.fromEntries([...Object.entries(prev), [snapshot.id, snapshot]].slice(-10)));
      const data = executionResult(snapshot);
      if (snapshot.error) setError(snapshot.error.message);
      if (!data) return;
      setResult(data);
      setHistory((prev) => [data, ...prev].slice(0, 10));


      if (data.status === "FAILED")
        setError(data.error?.message ?? "Proje oluşturulamadı.");
    } catch (e) {
      const message = errorMessage(e);
      if (!active.current?.signal.aborted) check();
      setError(message);
      setEvents((prev) => [...prev, event(message, true)]);
    } finally {
      active.current = null;
      setBusy(false);
    }
  }
  return (
    <div className="app-shell" data-connected={!!ready}>
      <Sidebar
        page={page}
        onPage={setPage}
        onNew={reset}
        history={history}
        busy={busy}
        onSelect={selectProject}
      />
      <div className="main-shell">
        <header className="topbar">
          <div>
            Çalışma alanı <span>/</span> <strong>{page}</strong>
          </div>
          <div>
            <span
              className="version"
              data-testid="generation-mode"
              role="status"
            >
              {ready ? mode : connection}
            </span>
            <span className="top-avatar">C</span>
          </div>
        </header>
        <div className="workspace">
          <main className="center-workspace">
            <div className="connection" role="status">
              <span><i className="online-dot" /> Backend · {connection}</span>
              <span>Docker · {sandbox}</span>
              {warming && <span>Ücretsiz sunucu uyanıyor olabilir. İlk bağlantı yaklaşık bir dakika sürebilir.</span>}
              {failure && <span className="connection-error">{failure}</span>}
              <button type="button" disabled={!ready && !failure} onClick={() => check()}>
                {failure ? "Yeniden bağlan" : "Kontrol et"}
              </button>
            </div>
            {page === "Ana Sayfa" ? (
              <>
                <Hero onSuggest={suggest} busy={busy} />
                <PromptComposer
                  prompt={prompt}
                  onChange={setPrompt}
                  connected={!!ready}
                  onSubmit={submit}
                  busy={busy}
                  error={error}
                />
                {busy && <button className="cancel-execution" onClick={() => active.current?.abort()}>İşlemi iptal et</button>}
                <AgentPanel result={result} busy={busy} failed={!!error} steps={live.length ? liveSteps(live) : undefined} build={execution?.build} />
              </>
            ) : (
              <section className="utility-page">
                <span className="eyebrow">CLINECAN WORKSPACE</span>
                <h1>{page}</h1>
                {page === "Şablonlar" ? (
                  <>
                    <p>Bir başlangıç fikri seç, kendi detaylarını ekle.</p>
                    {suggestions.map((s) => (
                      <button
                        disabled={busy}
                        key={s}
                        onClick={() => suggest(s)}
                      >
                        {s} →
                      </button>
                    ))}
                  </>
                ) : page === "Projelerim" ? (
                  <>
                    <p>
                      Bu oturumda oluşturulan projeler. Sayfa yenilendiğinde
                      geçmiş temizlenir.
                    </p>
                    {history.length ? (
                      history.map((r, i) => (
                        <button
                          key={i}
                          disabled={busy}
                          onClick={() => selectProject(r)}
                        >
                          {r.originalPrompt}{" "}
                          <small>{r.files.length} dosya</small>
                        </button>
                      ))
                    ) : (
                      <button disabled={busy || !ready} onClick={reset}>
                        İlk projeni oluştur →
                      </button>
                    )}
                  </>
                ) : (
                  <>
                    <p><strong>Bağlantı Durumu</strong></p>
                    <p>Clinecan Backend · {connection}</p>

                    <p><strong>Çalışma Modu</strong></p>
                    <p>{mode}</p>

                    <p><strong>Altyapı</strong></p>
                    <p>Docker sandbox · {sandbox}</p>
                  </>
                )}
              </section>
            )}
            <footer className="main-footer">
              FİKİRDEN KODA, BİR KAHVE MOLASINDA.<span>Clinecan © 2026</span>
            </footer>
          </main>
          <DeveloperPanel
            key={history.indexOf(result!)}
            result={result}
            events={events}
            execution={execution}
          />
        </div>
      </div>
    </div>
  );
}
export default App;
