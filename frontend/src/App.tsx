import { tr, pageTitle, toggleLanguage } from "./locale";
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
  const { ready, failure, check } = useReadiness();
  const connection = ready ? tr("Bağlı","Connected") : failure ? tr("Çevrimdışı","Offline") : tr("Kontrol ediliyor…","Checking…");
  const mode = ready ? modeLabel(ready.generationMode, null) : tr("Mod bilinmiyor","Unknown mode");
  const sandbox = ready ? sandboxLabels[ready.sandbox] : tr("Durum bilinmiyor","Unknown status");
  const [page, setPage] = useState<Page>("Ana Sayfa");
  const [prompt, setPrompt] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [result, setResult] = useState<AgentResponse | null>(null);
  const [runs, setRuns] = useState<Record<string, ExecutionSnapshot>>({});
  const [history, setHistory] = useState<AgentResponse[]>([]);
  const [events, setEvents] = useState<TerminalEvent[]>(() => [
    event(tr("Clinecan çalışma alanı açıldı.","Clinecan workspace opened.")),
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
    setEvents([event(tr("Yeni proje başlatıldı.","New project started."))]);
  }
  function selectProject(r: AgentResponse) {
    if (busy) return;
    setResult(r);
    setExecution(runs[r.execution.id] ?? null); setLive(runs[r.execution.id]?.events ?? []);
    setPrompt(r.originalPrompt);
    setError(
      r.status === "FAILED"
        ? tr("Bu proje doğrulanamadı. Agent adımlarını incele.","Verification failed. Check agent steps.")
        : "",
    );
    setPage("Ana Sayfa");
    setEvents([
      event(
        tr("Bu oturumdaki proje açıldı. Aşağıdaki adımlar kayıtlı sonuçtan alındı.","Opened this session’s project. Steps shown are from the saved result."),
      ),
      ...executionEvents(r),
    ]);
  }
  async function submit() {
    if (busy || !ready) return;
    if (!prompt.trim()) {
      setError(tr("Bir fikre ihtiyacımız var. Projeni birkaç kelimeyle anlat.","Describe your project in a few words."));
      return;
    }
    setBusy(true);
    setError("");
    setResult(null);
    setExecution(null); setLive([]);
    setEvents([event(tr("İstek backend’e gönderildi. Sonuç bekleniyor.","Sent to the backend. Waiting for results."))]);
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
        setError(data.error?.message ?? tr("Proje oluşturulamadı.","Could not create project."));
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
            {tr("Çalışma alanı","Workspace")} <span>/</span> <strong>{pageTitle(page)}</strong>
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
              {failure && <span className="connection-error">{failure}</span>}
              <button type="button" disabled={!ready && !failure} onClick={() => check()}>
                {failure ? tr("Yeniden bağlan","Reconnect") : tr("Kontrol et","Check")}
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
                {busy && <button className="cancel-execution" onClick={() => active.current?.abort()}>{tr("İşlemi iptal et","Cancel")}</button>}
                <AgentPanel result={result} busy={busy} failed={!!error} steps={live.length ? liveSteps(live) : undefined} build={execution?.build} />
              </>
            ) : (
              <section className="utility-page">
                <span className="eyebrow">CLINECAN WORKSPACE</span>
                <h1>{pageTitle(page)}</h1>
                {page === "Şablonlar" ? (
                  <>
                    <p>{tr("Bir başlangıç fikri seç, kendi detaylarını ekle.","Pick a starter and add your details.")}</p>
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
                      {tr("Bu oturumda oluşturulan projeler. Sayfa yenilendiğinde geçmiş temizlenir.","Projects from this session. Refreshing clears this history.")}
                    </p>
                    {history.length ? (
                      history.map((r, i) => (
                        <button
                          key={i}
                          disabled={busy}
                          onClick={() => selectProject(r)}
                        >
                          {r.originalPrompt}{" "}
                          <small>{r.files.length} {tr("dosya","files")}</small>
                        </button>
                      ))
                    ) : (
                      <button disabled={busy || !ready} onClick={reset}>
                        {tr("İlk projeni oluştur →","Create your first project →")}
                      </button>
                    )}
                  </>
                ) : (
                  <>
                    <p><strong>{tr("Bağlantı Durumu","Connection")}</strong></p>
                    <p>Clinecan Backend · {connection}</p>

                    <p><strong>{tr("Çalışma Modu","Operating mode")}</strong></p>
                    <p>{mode}</p>

                    <button disabled={busy} onClick={toggleLanguage}>Türkçe / English</button>
                    <p><strong>{tr("Altyapı","Infrastructure")}</strong></p>
                    <p>Docker sandbox · {sandbox}</p>
                  </>
                )}
              </section>
            )}
            <footer className="main-footer">
              {tr("FİKİRDEN KODA, BİR KAHVE MOLASINDA.","FROM IDEA TO CODE OVER COFFEE.")}<span>Clinecan © 2026</span>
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
