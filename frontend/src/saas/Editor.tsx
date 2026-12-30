import { useState, useEffect, useEffectEvent } from "react";
import { revise, raster, compare } from "./builder";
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
  const [path, setPath] = useState(()=>{
    try {
      const last=sessionStorage.getItem("editor:"+id);
      return initial.files.find(f=>f.path===last)?.path??initial.files[0].path;
    } catch {return initial.files[0].path;}
  });
  useEffect(()=>{
    try {sessionStorage.setItem("editor:"+id,path);} catch { /* Storage may be disabled. */ }
  },[id,path]);
  const saved = doc.files.find(f => f.path === path)!;
  const [content, setContent] = useState(saved.content);
  const [frame, setFrame] = useState("");
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  const dirty = saved.content !== content;

  const base="projects/"+id+"/versions";
  const [en,english]=useState(false);
  const t=(tr:string,eng:string)=>en?eng:tr;
  const [name,setName]=useState("");
  const [command,setCommand]=useState("");
  const [versions,setVersions]=useState<{revision:number;instruction:string;savedAt:string}[]>([]);
  const [prior,setPrior]=useState<Document>();
  const [width,setWidth]=useState(1024);
  const [image,setImage]=useState<Awaited<ReturnType<typeof raster>>>();
  const [failed,setFailed]=useState(false);
  const locked=busy||dirty;
  const files=doc.files.map(f=>f.path===path?{path,content}:f);

  useEffect(()=>{
    let active=true;
    api<typeof versions>(base).then(list=>{if(active)setVersions(list);})
      .catch(()=>{if(active)setMessage("Geçmiş yüklenemedi / History unavailable");});
    return ()=>{active=false;};
  },[base,doc.revision]);

  function choose(file:GeneratedFile) {
    setPath(file.path); setContent(file.content); setMessage(""); setFailed(false);
  }

  async function commit(next:GeneratedFile[],instruction:string,target=path) {
    setBusy(true);
    try {
      const updated=await api<Document>(base,{revision:doc.revision,files:next,instruction});
      setDoc(updated);
      choose(updated.files.find(f=>f.path===target)??updated.files[0]);
      setFrame(""); setPrior(undefined); setName(""); setCommand("");
      setMessage(t("Kaydedildi.","Saved."));
    } catch(e) {
      setFailed(true);
      setMessage(e instanceof ApiError && e.status===409 ?
        t("Sürüm değişti. Kodunu kopyalayıp yeniden aç.","Version conflict. Copy your edits and reopen.") :
        t("Kayıt başarısız. Dosya yolunu, boyutunu ve bağlantıyı kontrol et.","Save failed. Check path, size and connection."));
    } finally {setBusy(false);}
  }

  function save(){return commit(files,"✎ "+path);}
  const autosave=useEffectEvent(save);
  useEffect(()=>{
    if(!dirty || busy || failed) return;
    const timer=setTimeout(()=>autosave(),2200);
    return ()=>clearTimeout(timer);
  },[dirty,busy,failed,content,path]);

  async function show() {
    setMessage("");
    try {
      if(!files.some(f=>["src/App.tsx","index.html"].includes(f.path))) {
        setMessage(t("Sunucu kodu tarayıcıda çalıştırılmaz.","Server code cannot run in this preview.")); return;
      }
      setFrame(await preview(files));
    } catch { setFrame(""); setMessage(t("Önizleme hazırlanamadı. Sözdizimini kontrol et.","Preview failed. Check syntax.")); }
  }

  async function apply(text:string,data?:string) {
    try {
      const next=revise(doc.files,text,data);
      await preview(next);
      await commit(next,"💬 "+text);
    } catch {setMessage(t("Komut uygulanamadı. Hedef dosyayı veya sözdizimini kontrol et.","Check the target file or syntax."));}
  }

  const [diagnostic,diagnose]=useState<{source:string; fix?:string}>();
  useEffect(()=>{
    let active=true;
    const timer=setTimeout(async()=>{
      if(!/\.(tsx?|jsx?|mjs)$/.test(path)) return;
      const {transform}=await import("sucrase");
      const valid=(source:string)=>{
        try {transform(source,{transforms:["typescript","jsx"]});return true;}
        catch {return false;}
      };
      if(active&&!valid(content)) {
        const fix=["}",")","]",";}","</div>","</main>"].find(end=>valid(content+end));
        diagnose({source:content,fix});
      }
    },450);
    return ()=>{active=false;clearTimeout(timer);};
  },[path,content]);
  const error=diagnostic?.source===content && /\.(tsx?|jsx?|mjs)$/.test(path) ? diagnostic : undefined;
  return <div className="editor">
    <label>{t("Dosya","File")}
      <select disabled={locked} value={path} onChange={e=>choose(doc.files.find(f=>f.path===e.target.value)!)}>
        {doc.files.map(f=><option key={f.path}>{f.path}</option>)}
      </select>
    </label>
    <textarea aria-label={t("Dosya içeriği","File contents")} spellCheck={false} maxLength={250000} disabled={busy}
      value={content} onChange={e=>{setContent(e.target.value); setMessage("");setFailed(false);}} />
    {error && <p role="alert">{t("Sözdizimi hatası.","Syntax error.")}
      {error.fix && <button disabled={busy} onClick={()=>{setContent(content+error.fix);setFailed(false);}}>
        {t("Simülasyon · Onar","Simulation · Repair")} {error.fix}</button>}</p>}
    <div className="store-tabs">
      <button disabled={!dirty || busy} onClick={save}>{t("Dosyayı kaydet","Save file")}</button>
      {dirty && <button disabled={busy} onClick={()=>choose(saved)}>{t("Geri al","Undo")}</button>}
      <button onClick={show}>{t("Önizle","Preview")}</button>
      {!locked && <a href={"/api/saas/projects/"+id+"/archive"} download>{t("ZIP indir","Download ZIP")}</a>}
      <button onClick={()=>english(!en)}>{en?"TR":"EN"}</button>
    </div>
    <p role="status">{busy?t("Kaydediliyor…","Saving…"):message}</p>
    {frame && <>
      <div className="store-tabs">
        {[390,768,1024].map((size,i)=><button key={size} aria-pressed={size===width} onClick={()=>setWidth(size)}>
          {[t("Mobil","Mobile"),"Tablet",t("Masaüstü","Desktop")][i]}</button>)}
        <button onClick={()=>setFrame("")}>{t("Önizlemeyi kapat","Close preview")}</button>
      </div>
      <div style={{overflow:"auto"}}><iframe style={{width}} title={t("Uygulama önizlemesi","App preview")} sandbox="allow-scripts" referrerPolicy="no-referrer" srcDoc={frame} /></div>
    </>}
    <details>
      <summary>{t("Proje sohbeti · Simülasyon · 0 kredi","Project chat · Simulation · 0 credits")}</summary>
      {versions.filter(v=>v.instruction.startsWith("💬")).reverse().map(v=><p key={v.revision}>{v.instruction} ✓ v{v.revision+1}</p>)}
      <small>{t("Başlık: Atlas · mavi arka plan · iletişim ekle · FAQ","Title: Atlas · blue background · add contact · FAQ")}</small>
      <input aria-label={t("Komut","Command")} value={command} maxLength={480} onChange={e=>setCommand(e.target.value)}/>
      <button disabled={locked||!command.trim()} onClick={()=>apply(command.trim())}>{t("Uygula","Apply")}</button>
      <p>{t("Referans görsel","Reference image")} · PNG ≤ 1 MB · 2048 × 2048</p>
      <input type="file" accept="image/png" disabled={locked} onChange={async e=>{
        const file=e.target.files?.[0]; setImage(undefined);
        if(file) try {setImage(await raster(file));} catch {setMessage(t("PNG geçersiz veya çok büyük.","Invalid or oversized PNG."));}
      }}/>
      {image && <div className="store-tabs">
        <img width="72" src={image.data} alt="PNG"/>
        <button disabled={locked} onClick={()=>apply(t("Görsel ekle","Add image"),image.data)}>{t("Görsel ekle","Add image")}</button>
        <button disabled={locked} onClick={()=>apply(image.color+" layout")}>{t("Referanstan düzen oluştur","Generate layout from reference")}</button>
        <button disabled={locked} onClick={()=>apply(image.color)}>{t("Rengi uygula","Use color")} {image.color}</button>
      </div>}
    </details>
    <details>
      <summary>{t("Dosya ağacı ve kod","Files and code")}</summary>
      {[...doc.files].sort((a,b)=>a.path.localeCompare(b.path)).map(f=><div key={f.path}>
        <button disabled={locked} aria-pressed={path===f.path} onClick={()=>choose(f)}>{f.path.split("/").join(" › ")}</button>
      </div>)}
      <input aria-label={t("Yeni dosya","New file")} placeholder="src/utils.ts" maxLength={200} value={name} onChange={e=>setName(e.target.value)}/>
      <div className="store-tabs">
        <button disabled={locked||!name} onClick={()=>commit([...files,{path:name,content:""}],"+ "+name,name)}>{t("Dosya oluştur","Create file")}</button>
        <button disabled={locked||files.length===1} onClick={()=>confirm(path+" ?")&&commit(files.filter(f=>f.path!==path),"− "+path)}>{t("Dosyayı sil","Delete file")}</button>
      </div>
      <pre>{content.slice(0,30000).split(/(\b(?:const|let|function|return|export|default|import|class|async|await|if)\b|<\/?[\w-]+)/g)
        .map((part,i)=>i%2?<span key={i} style={{color:"var(--caramel)"}}>{part}</span>:part)}</pre>
    </details>
    <details>
      <summary>{t("Sürümler","Versions")} · v{doc.revision}</summary>
      {versions.map(v=><div key={v.revision}><button disabled={locked} onClick={async()=>{
        try {setPrior(await api<Document>(base+"/"+v.revision));}
        catch {setMessage(t("Sürüm bulunamadı.","Version unavailable."));}
      }}>v{v.revision} → v{v.revision+1} · {v.instruction}</button></div>)}
      {prior&&<><pre>{compare(prior.files,doc.files)}</pre>
        <button disabled={locked} onClick={()=>commit(prior.files,"↩ v"+prior.revision)}>{t("Geri yükle","Restore")} v{prior.revision}</button></>}
    </details>
  </div>;
}
