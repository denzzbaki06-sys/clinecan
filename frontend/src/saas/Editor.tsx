import { useState } from "react";
import type { GeneratedFile } from "../types/agent";
import { api, ApiError } from "./api";
import preact from "../../node_modules/preact/dist/preact.umd.js?raw";
import hooks from "../../node_modules/preact/hooks/dist/hooks.umd.js?raw";

export type Document = { revision: number; files: GeneratedFile[] };

const policy = `<meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; base-uri 'none'; form-action 'none'; frame-src 'none'; connect-src 'none'">`;

async function preview(files: GeneratedFile[]) {
  const get = (path: string) => files.find(f => f.path === path)?.content ?? "";
  if (!get("src/App.tsx")) {
    const html = get("index.html").replace(/<link[^>]*style\.css[^>]*>/gi, "")
      .replace(/<script[^>]*app\.js[^>]*>\s*<\/script>/gi, "");
    return policy + "<style>" + get("style.css") + "</style>" + html +
      "<script>" + get("app.js").replace(/<\/script/gi, "<\\/script") + "\n</script>";
  }
  // Compile the generated starter only. Never resolve arbitrary imports or evaluate in the dashboard.
  const { transform } = await import("sucrase");
  const { code } = transform(get("src/App.tsx"), {
    transforms: ["typescript", "jsx", "imports"], jsxPragma: "preact.h", production: true,
  });
  const script = `
    const exports = {};
    function require(name) {
      if (name === "react") return {...preact,...preactHooks};
      if (name === "./App.css") return {};
      throw new Error("Unsupported preview import");
    }
    ${code}
    preact.render(preact.h(exports.default,{}),document.getElementById("root"));
  `;
  return policy + "<style>" + get("src/App.css") + '</style><div id="root"></div>' +
    [preact,hooks,script].map(text => "<script>" + text.replace(/<\/script/gi, "<\\/script") + "\n</script>").join("");
}

export default function Editor({id, initial}: {id: string; initial: Document}) {
  const [doc, setDoc] = useState(initial);
  const [path, setPath] = useState(initial.files[0].path);
  const saved = doc.files.find(f => f.path === path)!;
  const [content, setContent] = useState(saved.content);
  const [frame, setFrame] = useState("");
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  const dirty = saved.content !== content;

  async function save() {
    setBusy(true);
    try {
      setDoc(await api<Document>("projects/" + id + "/editor", {revision: doc.revision, path, content}, "PUT"));
      setMessage("Kaydedildi.");
    } catch (e) {
      setMessage(e instanceof ApiError && e.status === 409
        ? "Başka bir düzenleme var. Değişikliklerini kopyala ve projeyi yeniden aç."
        : "Dosya kaydedilemedi.");
    } finally { setBusy(false); }
  }

  async function show() {
    setMessage("");
    try { setFrame(await preview(doc.files.map(f => f.path === path ? {path, content} : f))); }
    catch { setFrame(""); setMessage("Önizleme hazırlanamadı. Dosya sözdizimini kontrol et."); }
  }

  return <div className="editor">
    <label>Dosya
      <select disabled={busy || dirty} value={path} onChange={e => {
        const file = doc.files.find(f => f.path === e.target.value)!;
        setPath(file.path); setContent(file.content); setMessage("");
      }}>{doc.files.map(f => <option key={f.path}>{f.path}</option>)}</select>
    </label>
    <textarea aria-label="Dosya içeriği" spellCheck={false} maxLength={250000} disabled={busy}
      value={content} onChange={e => { setContent(e.target.value); setMessage(""); }} />
    <div className="store-tabs">
      <button disabled={!dirty || busy} onClick={save}>Dosyayı kaydet</button>
      {dirty && <button onClick={() => setContent(saved.content)}>Geri al</button>}
      <button onClick={show}>Önizle</button>
      {!dirty && <a href={"/api/saas/projects/" + id + "/archive"} download>ZIP indir</a>}
    </div>
    <p role="status">{message}</p>
    {frame && <>
      <button onClick={() => setFrame("")}>Önizlemeyi kapat</button>
      <iframe title="Uygulama önizlemesi" sandbox="allow-scripts" referrerPolicy="no-referrer" srcDoc={frame} />
    </>}
  </div>;
}
