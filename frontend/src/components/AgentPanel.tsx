import { tr } from "../locale";
import type { AgentResponse, AgentStep } from "../types/agent";
const initial: AgentStep[] = [
  {
    name: "ANALYZE",
    status: "IDLE",
    message: tr("Fikrini ve gereksinimlerini anlıyor...","Understanding your idea and requirements..."),
  },
  {
    name: "PLAN",
    status: "IDLE",
    message: tr("Proje yapısını ve mimariyi planlıyor...","Planning the project structure and architecture..."),
  },
  {
    name: "GENERATE",
    status: "IDLE",
    message: tr("React ve TypeScript dosyalarını oluşturuyor...","Creating React and TypeScript files..."),
  },
  {
    name: "VALIDATE",
    status: "IDLE",
    message: tr("Dosya yollarını ve içeriği statik olarak doğruluyor...","Checking paths and file contents..."),
  },
  { name: "BUILD", status: "IDLE", message: tr("İzole ortamda TypeScript ve Vite derlemesi...","Building TypeScript and Vite in isolation...") },
];
export function AgentStepItem({
  step,
  index,
}: {
  step: AgentStep;
  index: number;
}) {
  return (
    <li className={`agent-step ${step.status.toLowerCase()}`}>
      <span className="step-indicator">
        {step.status === "COMPLETED"
          ? "✓"
          : step.status === "FAILED"
            ? "!"
            : step.status === "RUNNING"
              ? "◌"
              : index + 1}
      </span>
      <div>
        <strong>{step.name}</strong>
        <p>{step.message}</p>
        {step.durationMs !== undefined && step.status !== "PENDING" && (
          <span className="step-duration">{step.durationMs} ms</span>
        )}
      </div>
      <small>
        {
          {
            IDLE: "Bekliyor",
            PENDING: "Bekliyor",
            RUNNING: tr("Çalışıyor","Running"),
            COMPLETED: tr("Tamamlandı","Completed"),
            FAILED: tr("Başarısız","Failed"),
          }[step.status]
        }
      </small>
    </li>
  );
}
export function AgentPanel({
  result,
  busy,
  failed,
  steps,
  build,
}: {
  result: AgentResponse | null;
  busy: boolean;
  failed: boolean;
  steps?: AgentStep[];
  build?: {success: boolean} | null;
}) {
  const displayedSteps = steps ?? result?.steps ?? initial;
  const hostedDemo = displayedSteps.some(
    (step) =>
      step.name === "BUILD" &&
      step.status === "COMPLETED" &&
      step.message.startsWith("Hosted Demo:"),
  );

  return (
    <section className="agent-panel glass">
      <header>
        <span className="agent-icon">⌘</span>
        <div>
          <h2>Clinecan Agent</h2>
          <p>{tr("Projeni analiz ediyor, planlıyor, kodluyor ve doğruluyor...","Analyzing, planning, coding and verifying your project...")}</p>
        </div>
        <span className={`status-badge ${busy ? "pulsing" : ""}`}>
          {busy
            ? tr("Çalışıyor","Running")
            : failed || result?.status === "FAILED"
              ? "Hata"
              : result
                ? tr("Tamamlandı","Completed")
                : "Bekliyor"}
        </span>
      </header>
      {busy && (
        <p className="pending" role="status">
          <span className="spinner" /> {tr("Can çalışıyor. Aşamalar canlı olarak güncelleniyor.","Can is working. Steps update live.")}
        </p>
      )}
      {result?.summary && (
        <div className="project-summary">
          <strong>{result.projectName}</strong>
          <p>{result.summary}</p>
        </div>
      )}
      {result?.generationMode === "DEMO" && (
        <p className="demo-note">
          {tr("Demo Mode · Şablon tabanlı üretim. LLM çağrısı yapılmadı.","Demo Mode · Template generation. No LLM request.")}
        </p>
      )}
      <ol>
        {displayedSteps.map((step, i) => (
          <AgentStepItem key={`${step.name}-${i}`} step={step} index={i} />
        ))}
      </ol>
      <footer>
        <span>◇</span>{" "}
        {build?.success
          ? tr("Can halletti. ☕️ İzole derleme başarılı.","Can did it. ☕️ Isolated build passed.")
          : hostedDemo
            ? tr("Hosted Demo doğrulaması tamamlandı. ☕️","Hosted Demo verified. ☕️")
            : build
              ? tr("İzole derleme başarısız.","Isolated build failed.")
              : result
                ? tr("Yapısal doğrulama • derleme sonucu yok","Structural checks • no build result")
                : tr("Fikrin sende. İlk adım Can’da.","Your idea. Can’s first step.")}
        <span>POWERED BY CLINECAN</span>
      </footer>
    </section>
  );
}
