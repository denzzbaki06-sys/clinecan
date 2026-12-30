import { useEffect, useState } from "react";
import { api, ApiError, type Account, type Project } from "./api";
import { themes } from "./builder";
import Editor, { type Document } from "./Editor";
import Finance from "./Finance";
import "./dashboard.css";
import Store, { SalesReport } from "./Store";
import UsageReport from "./Usage";
import Recovery from "./Recovery";

const states = {
  QUEUED: "Sırada", RUNNING: "Üretiliyor", COMPLETED: "Tamamlandı",
  FAILED: "Başarısız · Kredi iade edildi", CANCELLED: "İptal edildi · Kredi iade edildi",
};
const failureText: Record<string, string> = {
  INPUT_LIMIT: "İstek çok uzun. Metni kısaltarak yeniden dene.",
  TIMEOUT: "Yanıt süresi doldu. Kredi iade edildi.",
  DISPATCH_BLOCKED: "Üretim sınırına ulaşıldı veya sağlayıcı kapalı.",
  PROVIDER_FAILED: "Üretilen dosyalar doğrulanamadı.",
  COST_UNKNOWN: "Sağlayıcı kullanımı doğrulanamadı. Bakiyen korunuyor.",
};
const labels: Record<string, string> = {
  PURCHASE: "Kredi paketi", REFUND: "İade", CHARGEBACK: "Ters ibraz",
  HOLD: "Rezervasyon", RELEASE: "Rezervasyon kaldırıldı", WELCOME: "Hoş geldin",
};

function date(value: string) {
  return new Date(value).toLocaleString("tr-TR", { dateStyle: "medium", timeStyle: "short" });
}

export default function Dashboard() {
  const [tab, setTab] = useState("home");
  const [account, setAccount] = useState<Account | null>(null);
  const [register, setRegister] = useState(false);
  const [busy, setBusy] = useState(true);
  const [error, setError] = useState("");
  const [prompt, setPrompt] = useState("");
  const [kind,setKind] = useState("web");
  const [requestId, setRequestId] = useState("");
  const [doc, setDoc] = useState<Document>();
  const [models,setModels] = useState<{engine:string; options:{tier:string; model:string; credits:number; estimated:number; maxOutput:number}[]}>();
  const [tier,setTier] = useState("ECONOMY");
  const option = models?.options.find(model => model.tier === tier);
  useEffect(() => {
    if (account?.email) api<NonNullable<typeof models>>("models").then(setModels).catch(() => setError("Modeller yüklenemedi."));
  },[account?.email]);
  const [selected, setSelected] = useState("");

  useEffect(() => {
    let active = true;
    api<Account>("me").then(user => {
      if (active) setAccount(user);
    }).catch(e => {
      if (active && e.status !== 401) setError("Hesap bilgileri alınamadı.");
    }).finally(() => { if (active) setBusy(false); });
    return () => { active = false; };
  }, []);

  const [sent, setSent] = useState(false);
  useEffect(() => {
    if (busy || !account?.jobs.some(j => j.state === "RUNNING" || j.state === "QUEUED")) return;
    let active = true;
    const timer = window.setInterval(async () => {
      try {
        const next = await api<Account>("me");
        if (active) setAccount(next);
      } catch (e) {
        if (active && e instanceof ApiError && e.status === 401) clear();
      }
    }, 2000);
    return () => { active = false; window.clearInterval(timer); };
  }, [account, busy]);

  function clear() {
    setTab("home");
    setSent(false);
    setAccount(null);
    setDoc(undefined);
    setPrompt("");
    setRequestId("");
    setSelected("");
    setRegister(false);
  }

  async function run(action: () => Promise<void>) {
    setBusy(true);
    setError("");
    try {
      await action();
    } catch (e) {
      if (e instanceof ApiError && e.status === 401) clear();
      setError(e instanceof ApiError ? e.message : "Bağlantı kurulamadı. Tekrar dene.");
    } finally {
      setBusy(false);
    }
  }

  async function authenticate(data: FormData) {
    const email = String(data.get("email")).trim();
    const password = String(data.get("password"));
    if (register) {
      await api("register", { email, password, name: data.get("name"), invitation: data.get("invitation") || null });
      setRegister(false);
    }
    await api("login", new URLSearchParams({ email, password }));
    setAccount(await api<Account>("me"));
  }

  async function open(project: Project) {
    setDoc(await api<Document>("projects/" + project.id + "/editor"));
    setSelected(project.id);
  }

  async function generate() {
    const key = requestId || crypto.randomUUID();
    setRequestId(key);
    await api("projects", { requestId: key, prompt: (kind==="full" ? "[FULLSTACK] " : kind==="web" ? "" : "["+kind+"] ") + prompt, model: tier, quote: option?.credits });
    setAccount(await api<Account>("me"));
    setPrompt("");
    setRequestId("");

  }

  return <main className="workspace">
    <header>
      <strong>Cline<span>Can</span></strong>
      {account && <button disabled={busy} onClick={() => run(async () => {
        await api("logout", {});
        clear();
      })}>Çıkış yap</button>}
    </header>
    {error && <p role="alert">{error}</p>}
    {!account ? <section className="auth">
      <small>DEMO HESABI</small>
      <h1>{register ? "Hesap oluştur" : "Giriş yap"}</h1>
      <p>3 deneme kredisiyle başla. Ödeme alınmaz.</p>
      <form onSubmit={e => {
        e.preventDefault();
        const data = new FormData(e.currentTarget);
        void run(() => authenticate(data));
      }}>
        {register && <label>Adın<input name="name" required maxLength={80} autoComplete="name" /></label>}
        {register && <label>Beta davet kodu<input name="invitation" type="password" maxLength={64}
          autoComplete="off" placeholder="Özel beta için gerekli" /></label>}
        <label>E-posta<input type="email" name="email" required maxLength={254} autoComplete="username" /></label>
        <label>Şifre<input name="password" type="password" required minLength={12} maxLength={128}
          placeholder="En az 12 karakter" autoComplete={register ? "new-password" : "current-password"} /></label>
        <button className="accent" disabled={busy}>{register ? "Kaydol" : "Giriş yap"}</button>
      </form>
      <button disabled={busy} onClick={() => { setRegister(!register); setError(""); }}>
        {register ? "Zaten hesabım var" : "Yeni hesap oluştur"}
      </button>
      {!register && <Recovery />}
    </section> : <>
      <small>ÇALIŞMA ALANI · {account.role}</small>
      <h1>Merhaba, {account.name}</h1>
      <nav className="store-tabs">
        <button aria-pressed={tab === "home"} onClick={() => setTab("home")}>Çalışma alanı</button>
        <button aria-pressed={tab === "store"} onClick={() => setTab("store")}>Kredi mağazası</button>
        {account.role === "ADMIN" && <button aria-pressed={tab === "sales"} onClick={() => setTab("sales")}>Satışlar</button>}
      </nav>
      {account.debt > 0 && <p role="alert">{account.debt} kredi borcu yeni yüklemelerden düşülür.</p>}
      {tab === "store" ? <>
        <h2>{account.balance} kredi</h2>
        <Store verified={account.verified} refresh={async () => setAccount(await api<Account>("me"))} />
      </> : tab === "sales" && account.role === "ADMIN" ? <><Finance /><SalesReport /></> : <>
      {account.role === "ADMIN" && <UsageReport />}
      {!account.verified && <section>
        <h2>E-posta doğrulama</h2>
        <p>{account.email} adresine gelen kodu gir. Kod 15 dakika geçerli.</p>
        <form onSubmit={e => {
          e.preventDefault();
          const token = String(new FormData(e.currentTarget).get("token")).trim();
          void run(async () => {
            await api("verify", { token });
            setAccount(await api<Account>("me"));
          });
        }}>
          <label>Doğrulama kodu<input name="token" required autoComplete="one-time-code" /></label>
          <button disabled={busy}>Doğrula</button>
        </form>
        <button disabled={busy} onClick={() => run(async () => {
          await api("resend", {}); setSent(true);
        })}>Kodu tekrar gönder</button>
        {sent && <p>Posta kutunu kontrol et. Dakikada bir kod isteyebilirsin.</p>}
      </section>}
      <div className="columns">
        <div>
          <section>
            <h2>Yeni proje</h2>
            <label>Uygulama türü<select disabled={busy} value={kind} onChange={e => { setKind(e.target.value); setRequestId(""); }}>
              <option value="web">Frontend</option><option value="full">Full-stack · Node.js</option>
              {models?.engine==="SIMULATION" && <>
                <option value="API:tasks">Backend · Node.js + SQLite</option>
                {["WEB","SQL"].map(mode=><optgroup key={mode} label={mode==="WEB"?"Frontend":"Full-stack · SQLite"}>
                  {Object.entries(themes).map(([key,label])=><option key={key} value={mode+":"+key}>{label}</option>)}
                </optgroup>)}
              </>}</select></label>
            <label>Model
              <select value={tier} disabled={busy} onChange={e => { setTier(e.target.value); setRequestId(""); }}>
                {models?.options.map(m => <option key={m.tier} value={m.tier}>
                  {m.tier === "ECONOMY" ? "Ekonomik" : "Gelişmiş"} · {m.model}
                </option>)}
              </select>
            </label>
            {option && <div className="credit-quote" aria-live="polite">
              <small>{models?.engine === "OPENAI" ? "OpenAI" : "Simülasyon"}</small>
              <p>Tahmini {option.estimated} kredi · En fazla {option.credits} kredi</p>
              <p>Tahmin 1.000 giriş ve 1.000 çıkış tokenı içindir. En fazla {option.maxOutput} çıkış tokenı üretilebilir.</p>
              <p>{option.credits} kredi ayrılır. Kullanılmayan kısım iade edilir.</p>
            </div>}
            <textarea aria-label="Proje fikri" placeholder="Örneğin bir görev takip uygulaması"
              disabled={busy} maxLength={9970} value={prompt} onChange={e => {
                setPrompt(e.target.value);
                setRequestId("");
              }} />
            <button className="accent" disabled={busy || !account.verified || !prompt.trim() || (!option || account.balance < option.credits)}
              onClick={() => run(generate)}>Proje oluştur</button>
            {option && account.balance < option.credits && <p>Rezervasyon için yeterli kredi yok.</p>}
            {account.jobs.slice(0, 10).map(job => <article key={job.id}>
              <b>{states[job.state]}</b> · {job.model}
              {(job.state==="QUEUED"||job.state==="RUNNING") && <p aria-live="polite">
                <progress aria-label="Üretim aşaması" max={3} value={job.state==="QUEUED"?1:2}/> {job.state==="QUEUED"?"1/3 · Kredi ayrıldı":"2/3 · Dosyalar hazırlanıyor"} → 3/3 · Kayıt
              </p>}
              {job.failureReason && <p>{failureText[job.failureReason] ?? "Üretim tamamlanamadı. Kredi hareketlerini kontrol et."}</p>}
              <p>{job.prompt}</p>
              {["FAILED","CANCELLED"].includes(job.state) && <button disabled={busy} onClick={()=>{
                const tag=job.prompt.match(/^\[(FULLSTACK|(?:SQL|WEB|API):[a-z]+)\] /);
                setKind(tag?.[1]==="FULLSTACK"?"full":tag?.[1]??"web");
                setPrompt(job.prompt.slice(tag?.[0].length??0)); setRequestId("");
              }}>Yeniden dene</button>}
              {job.state === "QUEUED" || job.state === "RUNNING" ?
                <button disabled={busy} onClick={() => run(async () => {
                  await api("jobs/" + job.id + "/cancel", {});
                  setAccount(await api<Account>("me"));
                })}>İptal et · {job.reserved} kredi</button>
                : <p>{job.inputTokens} giriş ({job.cachedTokens} önbellek) · {job.outputTokens} çıkış tokenı · {job.charged} kredi</p>}
            </article>)}
          </section>
          <section>
            <h2>Projelerim ({account.projects.length})</h2>
            {!account.projects.length && <p>İlk projen burada görünecek.</p>}
            {account.projects.map(project => <article key={project.id}>
              <button disabled={busy} aria-expanded={selected === project.id}
                onClick={() => selected === project.id ? setSelected("") : run(() => open(project))}>
                {project.name} · {date(project.createdAt)}
              </button>
              <p>{project.prompt}</p>
              {selected === project.id && doc && <Editor key={project.id} id={project.id} initial={doc} />}
            </article>)}
          </section>
        </div>
        <div>
          <section>
            <small>BAKİYE</small>
            <h2>{account.balance} kredi</h2>
            <h3>Kredi hareketleri</h3>
            {account.history.map(entry => <article key={entry.kind + (entry.orderId ?? entry.generationId ?? entry.projectId ?? "")}>
              <b>{entry.amount > 0 ? "+" : ""}{entry.amount}</b> · {labels[entry.kind] ??
                account.projects.find(p => p.id === entry.projectId)?.name ?? "Proje"}
              <p>{date(entry.createdAt)} · Kalan {entry.balanceAfter}{entry.debtAfter > 0 && " · Borç " + entry.debtAfter}</p>
            </article>)}
          </section>
          <section>
            <h2>Profil</h2><p>{account.email}</p>
            <form onSubmit={e => {
              e.preventDefault();
              const name = new FormData(e.currentTarget).get("name");
              void run(async () => {
                await api("me", { name }, "PUT");
                setAccount(await api<Account>("me"));
              });
            }}>
              <label>Adın<input name="name" defaultValue={account.name} required maxLength={80} /></label>
              <button disabled={busy}>Kaydet</button>
            </form>
          </section>
        </div>
      </div>
      </>}
    </>}
  </main>;
}
