import { useEffect, useState } from "react";
import { api, ApiError, type Account, type Project } from "./api";
import type { GeneratedFile } from "../types/agent";
import "./dashboard.css";

function date(value: string) {
  return new Date(value).toLocaleString("tr-TR", { dateStyle: "medium", timeStyle: "short" });
}

export default function Dashboard() {
  const [account, setAccount] = useState<Account | null>(null);
  const [register, setRegister] = useState(false);
  const [busy, setBusy] = useState(true);
  const [error, setError] = useState("");
  const [prompt, setPrompt] = useState("");
  const [requestId, setRequestId] = useState("");
  const [files, setFiles] = useState<GeneratedFile[]>([]);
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

  function clear() {
    setAccount(null);
    setFiles([]);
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
      await api("register", { email, password, name: data.get("name") });
      setRegister(false);
    }
    await api("login", new URLSearchParams({ email, password }));
    setAccount(await api<Account>("me"));
  }

  async function open(project: Project) {
    setFiles(await api<GeneratedFile[]>("projects/" + project.id));
    setSelected(project.id);
  }

  async function generate() {
    const key = requestId || crypto.randomUUID();
    setRequestId(key);
    const project = await api<Project>("projects", { requestId: key, prompt });
    setAccount(await api<Account>("me"));
    setPrompt("");
    setRequestId("");
    await open(project);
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
      <p>10 deneme kredisiyle başla. Ödeme alınmaz.</p>
      <form onSubmit={e => {
        e.preventDefault();
        const data = new FormData(e.currentTarget);
        void run(() => authenticate(data));
      }}>
        {register && <label>Adın<input name="name" required maxLength={80} autoComplete="name" /></label>}
        <label>E-posta<input type="email" name="email" required maxLength={254} autoComplete="username" /></label>
        <label>Şifre<input name="password" type="password" required minLength={12} maxLength={128}
          placeholder="En az 12 karakter" autoComplete={register ? "new-password" : "current-password"} /></label>
        <button className="accent" disabled={busy}>{register ? "Kaydol" : "Giriş yap"}</button>
      </form>
      <button disabled={busy} onClick={() => { setRegister(!register); setError(""); }}>
        {register ? "Zaten hesabım var" : "Yeni hesap oluştur"}
      </button>
    </section> : <>
      <small>ÇALIŞMA ALANI · {account.role}</small>
      <h1>Merhaba, {account.name}</h1>
      <div className="columns">
        <div>
          <section>
            <h2>Yeni proje</h2>
            <p>Demo şablonlarıyla oluşturulur. Başarılı proje başına {account.cost} kredi.</p>
            <textarea aria-label="Proje fikri" placeholder="Örneğin bir görev takip uygulaması"
              disabled={busy} maxLength={10000} value={prompt} onChange={e => {
                setPrompt(e.target.value);
                setRequestId("");
              }} />
            <button className="accent" disabled={busy || !prompt.trim() || account.balance < account.cost}
              onClick={() => run(generate)}>Proje oluştur</button>
            {!account.balance && <p>Deneme kredilerin tükendi.</p>}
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
              {selected === project.id && files.map(file => <details key={file.path}>
                <summary>{file.path}</summary><pre>{file.content}</pre>
              </details>)}
            </article>)}
          </section>
        </div>
        <div>
          <section>
            <small>BAKİYE</small>
            <h2>{account.balance} kredi</h2>
            <h3>Kredi hareketleri</h3>
            {account.history.map(entry => <article key={entry.projectId ?? "welcome"}>
              <b>{entry.amount > 0 ? "+" : ""}{entry.amount}</b> · {entry.kind === "WELCOME" ? "Hoş geldin" :
                account.projects.find(p => p.id === entry.projectId)?.name ?? "Proje"}
              <p>{date(entry.createdAt)} · Kalan {entry.balanceAfter}</p>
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
  </main>;
}
