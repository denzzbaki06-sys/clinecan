import {BetaHelp,BetaInbox} from "./BetaHelp";
import {Operations,Privacy,Notifications} from "./Operations";
import { tr, toggleLanguage, english } from "../locale";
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
  QUEUED: tr("Sırada","Queued"), RUNNING: tr("Üretiliyor","Generating"), COMPLETED: tr("Tamamlandı","Completed"),
  FAILED: tr("Başarısız · Kredi iade edildi","Failed · Credits refunded"), CANCELLED: tr("İptal edildi · Kredi iade edildi","Cancelled · Credits refunded"),
};
const failureText: Record<string, string> = {
  LEASE_TIMEOUT:tr("İşlem süresi doldu. Rezervasyon kaldırıldı.","Job expired. Hold released."),
  OUTSIDE_QUOTE:tr("Kullanım teklif sınırını aştı. Kredi alınmadı.","Usage exceeded quote. No credits charged."),
  STORAGE_LIMIT:tr("Depolama sınırı doldu.","Storage quota reached."),
  INPUT_LIMIT: tr("İstek çok uzun. Metni kısaltarak yeniden dene.","Input too long. Shorten your request and retry."),
  TIMEOUT: tr("Yanıt süresi doldu. Kredi iade edildi.","Timed out. Credits refunded."),
  DISPATCH_BLOCKED: tr("Üretim sınırına ulaşıldı veya sağlayıcı kapalı.","Generation limit reached or provider disabled."),
  PROVIDER_FAILED: tr("Üretilen dosyalar doğrulanamadı.","Generated files could not be verified."),
  COST_UNKNOWN: tr("Sağlayıcı kullanımı doğrulanamadı. Bakiyen korunuyor.","Provider usage could not be confirmed. Your balance is safe."),
};
const labels: Record<string, string> = {
  PURCHASE: tr("Kredi paketi","Credit pack"), REFUND: tr("İade","Refund"), CHARGEBACK: tr("Ters ibraz","Chargeback"),
  HOLD: tr("Rezervasyon","Hold"), RELEASE: tr("Rezervasyon kaldırıldı","Hold released"), WELCOME: tr("Hoş geldin","Welcome"),
};

function date(value: string) {
  return new Date(value).toLocaleString(tr("tr-TR","en-US"), { dateStyle: "medium", timeStyle: "short" });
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
  const [models,setModels] = useState<{engine:string; edits:boolean; options:{tier:string; model:string; credits:number; estimated:number; maxOutput:number}[]}>();
  const [tier,setTier] = useState("ECONOMY");
  const option = models?.options.find(model => model.tier === tier);
  useEffect(() => {
    if (account?.email) api<NonNullable<typeof models>>("models").then(setModels).catch(() => setError(tr("Modeller yüklenemedi.","Failed to load models.")));
  },[account?.email]);
  const [selected, setSelected] = useState("");

  useEffect(() => {
    let active = true;
    api<Account>("me").then(user => {
      if (active) setAccount(user);
    }).catch(e => {
      if (active && e.status !== 401) setError(tr("Hesap bilgileri alınamadı.","Could not retrieve account details."));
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
      setError(e instanceof ApiError ? e.message : tr("Bağlantı kurulamadı. Tekrar dene.","Connection failed. Try again."));
    } finally {
      setBusy(false);
    }
  }

  async function authenticate(data: FormData) {
    const email = String(data.get("email")).trim();
    const password = String(data.get("password"));
    if (register) {
      await api("register", { email, password, language:english?"en":"tr", name: data.get("name"), invitation: data.get("invitation") || null });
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
      {account && <BetaHelp key={account.email} verified={account.verified} simulation={models?.engine==="SIMULATION"}/> }
      {account && <button disabled={busy} onClick={() => run(async () => {
        await api("logout", {});
        clear();
      })}>{tr("Çıkış yap","Sign out")}</button>}
    </header>
    {error && <p role="alert">{error}</p>}
    {!account ? <section className="auth">
      <button className="locale-toggle" aria-label="Türkçe / English" disabled={busy} onClick={toggleLanguage}>{english?"TR":"EN"}</button>
      <small>{tr("DEMO HESABI","DEMO ACCOUNT")}</small>
      <h1>{register ? tr("Hesap oluştur","Create account") : tr("Giriş yap","Sign in")}</h1>
      <p>{tr("3 deneme kredisiyle başla. Ödeme alınmaz.","Start with 3 trial credits. No charge.")}</p>
      <form onSubmit={e => {
        e.preventDefault();
        const data = new FormData(e.currentTarget);
        void run(() => authenticate(data));
      }}>
        {register && <label>{tr("Adın","Name")}<input name="name" required maxLength={80} autoComplete="name" /></label>}
        {register && <label>{tr("Beta davet kodu","Beta invitation code")}<input name="invitation" type="password" maxLength={64}
          autoComplete="off" placeholder={tr("Özel beta için gerekli","Required for private beta")} /></label>}
        <label>{tr("E-posta","Email")}<input type="email" name="email" required maxLength={254} autoComplete="username" /></label>
        <label>{tr("Şifre","Password")}<input name="password" type="password" required minLength={12} maxLength={128}
          placeholder={tr("En az 12 karakter","At least 12 characters")} autoComplete={register ? "new-password" : "current-password"} /></label>
        <button className="accent" disabled={busy}>{register ? tr("Kaydol","Sign up") : tr("Giriş yap","Sign in")}</button>
      </form>
      <button disabled={busy} onClick={() => { setRegister(!register); setError(""); }}>
        {register ? tr("Zaten hesabım var","I already have an account") : tr("Yeni hesap oluştur","Create new account")}
      </button>
      {!register && <Recovery />}
    </section> : <>
      <small>{tr("ÇALIŞMA ALANI ·","WORKSPACE ·")} {account.role}</small>
      <h1>{tr("Merhaba,","Hello,")} {account.name}</h1>
      <nav className="store-tabs">
        <button aria-pressed={tab === "home"} onClick={() => setTab("home")}>{tr("Çalışma alanı","Workspace")}</button>
        <button aria-pressed={tab === "store"} onClick={() => setTab("store")}>{tr("Kredi mağazası","Credit store")}</button>
        {account.role === "ADMIN" && <button aria-pressed={tab === "sales"} onClick={() => setTab("sales")}>{tr("Satışlar","Sales")}</button>}
      </nav>
      {account.debt > 0 && <p role="alert">{account.debt} {tr("kredi borcu yeni yüklemelerden düşülür.","credits owed will be deducted from top-ups.")}</p>}
      {tab === "store" ? <>
        <h2>{account.balance} {tr("kredi","credits")}</h2>
        <Store verified={account.verified} refresh={async () => setAccount(await api<Account>("me"))} />
      </> : tab === "sales" && account.role === "ADMIN" ? <><Operations /><BetaInbox /><Finance /><SalesReport /></> : <>
      {account.role === "ADMIN" && <UsageReport />}
      {!account.verified && <section>
        <h2>{tr("E-posta doğrulama","Email verification")}</h2>
        <p>{account.email} {tr("adresine gelen kodu gir. Kod 15 dakika geçerli.","— enter the code sent to this address within 15 minutes.")}</p>
        <form onSubmit={e => {
          e.preventDefault();
          const token = String(new FormData(e.currentTarget).get("token")).trim();
          void run(async () => {
            await api("verify", { token });
            setAccount(await api<Account>("me"));
          });
        }}>
          <label>{tr("Doğrulama kodu","Verification code")}<input name="token" required autoComplete="one-time-code" /></label>
          <button disabled={busy}>{tr("Doğrula","Verify")}</button>
        </form>
        <button disabled={busy} onClick={() => run(async () => {
          await api("resend", {}); setSent(true);
        })}>{tr("Kodu tekrar gönder","Resend code")}</button>
        {sent && <p>{tr("Posta kutunu kontrol et. Dakikada bir kod isteyebilirsin.","Check your inbox. One request per minute.")}</p>}
      </section>}
      <div className="columns">
        <div>
          <section>
            <h2>{tr("Yeni proje","New project")}</h2>
            <label>{tr("Uygulama türü","Application type")}<select disabled={busy} value={kind} onChange={e => { setKind(e.target.value); setRequestId(""); }}>
              <option value="web">Frontend</option><option value="full">Full-stack · Node.js</option>
              {models?.engine==="SIMULATION" && <>
                <option value="API:tasks">Backend · Node.js + SQLite</option>
                {["WEB","SQL"].map(mode=><optgroup key={mode} label={mode==="WEB"?"Frontend":"Full-stack · SQLite"}>
                  {Object.entries(themes).map(([key,label])=><option key={key} value={mode+":"+key}>{tr(label,key)}</option>)}
                </optgroup>)}
              </>}</select></label>
            <label>Model
              <select value={tier} disabled={busy} onChange={e => { setTier(e.target.value); setRequestId(""); }}>
                {models?.options.map(m => <option key={m.tier} value={m.tier}>
                  {m.tier === "ECONOMY" ? tr("Ekonomik","Economy") : tr("Gelişmiş","Advanced")} · {m.model}
                </option>)}
              </select>
            </label>
            {option && <div className="credit-quote" aria-live="polite">
              <small>{models?.engine === "OPENAI" ? "OpenAI" : tr("Simülasyon","Simulation")}</small>
              <p>{tr("Tahmini","Estimated")} {option.estimated} {tr("kredi · En fazla","credits · Up to")} {option.credits} {tr("kredi","credits")}</p>
              <p>{tr("Tahmin 1.000 giriş ve 1.000 çıkış tokenı içindir. En fazla","Estimate based on 1,000 input and 1,000 output tokens. Up to")} {option.maxOutput} {tr("çıkış tokenı üretilebilir.","output tokens.")}</p>
              <p>{option.credits} {tr("kredi ayrılır. Kullanılmayan kısım iade edilir.","credits held. Unused credits are returned.")}</p>
            </div>}
            <textarea aria-label={tr("Proje fikri","Project idea")} placeholder={tr("Örneğin bir görev takip uygulaması","For example, a task tracker")}
              disabled={busy} maxLength={9970} value={prompt} onChange={e => {
                setPrompt(e.target.value);
                setRequestId("");
              }} />
            <button className="accent" disabled={busy || !account.verified || !prompt.trim() || (!option || account.balance < option.credits)}
              onClick={() => run(generate)}>{tr("Proje oluştur","Create project")}</button>
            {option && account.balance < option.credits && <p>{tr("Rezervasyon için yeterli kredi yok.","Not enough credits for this hold.")}</p>}
            {account.jobs.slice(0, 10).map(job => <article key={job.id}>
              <b>{states[job.state]}</b> · {job.model} · {job.engine==="OPENAI"?"OpenAI":tr("Simülasyon","Simulation")}
              {(job.state==="QUEUED"||job.state==="RUNNING") && <p aria-live="polite">
                <progress aria-label={tr("Üretim aşaması","Generation stage")} max={3} value={job.state==="QUEUED"?1:2}/> {job.state==="QUEUED"?tr("1/3 · Kredi ayrıldı","1/3 · Credits held"):tr("2/3 · Dosyalar hazırlanıyor","2/3 · Preparing files")} {tr("→ 3/3 · Kayıt","→ 3/3 · Save")}
              </p>}
              {job.failureReason && <p>{failureText[job.failureReason] ?? tr("Üretim tamamlanamadı. Kredi hareketlerini kontrol et.","Generation failed. Check credit activity.")}</p>}
              <p>{job.prompt}</p>
              {["FAILED","CANCELLED"].includes(job.state) && <button disabled={busy} onClick={()=>{
                const tag=job.prompt.match(/^\[(FULLSTACK|(?:SQL|WEB|API):[a-z]+)\] /);
                setKind(tag?.[1]==="FULLSTACK"?"full":tag?.[1]??"web");
                setPrompt(job.prompt.slice(tag?.[0].length??0)); setRequestId("");
              }}>{tr("Yeniden dene","Retry")}</button>}
              {job.state === "QUEUED" || job.state === "RUNNING" ?
                <button disabled={busy} onClick={() => run(async () => {
                  await api("jobs/" + job.id + "/cancel", {});
                  setAccount(await api<Account>("me"));
                })}>{tr("İptal et ·","Cancel ·")} {job.reserved} {tr("kredi","credits")}</button>
                : <p>{job.inputTokens} {tr("giriş (","input (")}{job.cachedTokens} {tr("önbellek) ·","cached) ·")} {job.outputTokens} {tr("çıkış tokenı ·","output tokens ·")} {job.charged} {tr("kredi","credits")}</p>}
            </article>)}
          </section>
          <section>
            <h2>{tr("Projelerim (","My projects (")}{account.projects.length})</h2>
            {!account.projects.length && <p>{tr("İlk projen burada görünecek.","Your first project will appear here.")}</p>}
            {account.projects.map(project => <article key={project.id}>
              <button disabled={busy} aria-expanded={selected === project.id}
                onClick={() => selected === project.id ? setSelected("") : run(() => open(project))}>
                {project.name} · {date(project.createdAt)}
              </button>
              <p>{project.prompt}</p>
              {selected === project.id && doc && <Editor key={project.id} id={project.id} initial={doc}
                quote={models?.edits?option:undefined} engine={models?.engine} projects={account.projects.length}
                balance={account.balance} refresh={async()=>setAccount(await api<Account>("me"))}/>}
            </article>)}
          </section>
        </div>
        <div>
          <section>
            <small>{tr("BAKİYE","BALANCE")}</small>
            <h2>{account.balance} {tr("kredi","credits")}</h2>
            <h3>{tr("Kredi hareketleri","Credit activity")}</h3>
            {account.history.map(entry => <article key={entry.kind + (entry.orderId ?? entry.generationId ?? entry.projectId ?? "")}>
              <b>{entry.amount > 0 ? "+" : ""}{entry.amount}</b> · {labels[entry.kind] ??
                account.projects.find(p => p.id === entry.projectId)?.name ?? tr("Proje","Project")}
              <p>{date(entry.createdAt)} {tr("· Kalan","· Remaining")} {entry.balanceAfter}{entry.debtAfter > 0 && tr(" · Borç "," · Debt ") + entry.debtAfter}</p>
            </article>)}
          </section>
          <section>
            <button className="locale-toggle" aria-label="Türkçe / English" disabled={busy} onClick={toggleLanguage}>{english?"TR":"EN"}</button>
            <h2>{tr("Profil","Profile")}</h2><p>{account.email}</p>
            <form onSubmit={e => {
              e.preventDefault();
              const name = new FormData(e.currentTarget).get("name");
              void run(async () => {
                await api("me", { name }, "PUT");
                setAccount(await api<Account>("me"));
              });
            }}>
              <label>{tr("Adın","Name")}<input name="name" defaultValue={account.name} required maxLength={80} /></label>
              <button disabled={busy}>{tr("Kaydet","Save")}</button>
            </form>
            <Notifications /><Privacy />
          </section>
        </div>
      </div>
      </>}
    </>}
  </main>;
}
