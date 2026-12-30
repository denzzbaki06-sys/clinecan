import {checkCandidate} from "./review";
import {Privacy} from "./Operations";
import Github from "./Github";
import {english as en,toggleLanguage} from "../locale";
import { useState, useEffect, useEffectEvent, useRef } from "react";
import { lazy, Suspense } from "react";
const Code=lazy(()=>import("./Code"));
import { plan, move, raster, compare } from "./builder";
import type { GeneratedFile } from "../types/agent";
import { api, ApiError } from "./api";
import preact from "../../node_modules/preact/dist/preact.umd.js?raw";
import hooks from "../../node_modules/preact/hooks/dist/hooks.umd.js?raw";

export type Document = { revision: number; files: GeneratedFile[] };

const policy = `<meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; base-uri 'none'; form-action 'none'; frame-src 'none'; connect-src 'none'">`;

const monitor = '<script>for(const event of ["error","unhandledrejection"])addEventListener(event,()=>parent.postMessage("preview-fault","*"))</script>';
async function preview(files: GeneratedFile[]) {
  const get = (path: string) => files.find(f => f.path === path)?.content ?? "";
  if (!get("src/App.tsx")) {
    const html = get("index.html").replace(/<link[^>]*style\.css[^>]*>/gi, "")
      .replace(/<script[^>]*app\.js[^>]*>\s*<\/script>/gi, "");
    return policy + monitor + "<style>" + get("style.css") + "</style>" + html +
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
  return policy + monitor + "<style>" + get("src/App.css") + '</style><div id="root"></div>' +
    [preact,hooks,script].map(text => "<script>" + text.replace(/<\/script/gi, "<\\/script") + "\n</script>").join("");
}

export default function Editor({id, initial,quote,balance,refresh,engine,projects}: {id: string; initial: Document;
    engine?:string; projects:number; quote?:{tier:string;estimated:number;credits:number};balance:number;refresh:()=>Promise<void>}) {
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
  const t=(tr:string,eng:string)=>en?eng:tr;
  const [name,setName]=useState("");
  const [command,setCommand]=useState("");
  const [versions,setVersions]=useState<{revision:number;instruction:string;savedAt:string}[]>([]);
  const [prior,setPrior]=useState<Document>();
  const [width,setWidth]=useState(1024);
  const [image,setImage]=useState<Awaited<ReturnType<typeof raster>>>();
  const [failed,setFailed]=useState(false);
  const [proposal,propose]=useState<{next:GeneratedFile[];text:string}>();
  const [undo,setUndo]=useState<Document>();
  const [search,query]=useState("");
  const [folder,setFolder]=useState("");
  const iframe=useRef<HTMLIFrameElement>(null);
  useEffect(()=>{
    function report(event:MessageEvent) {
      if(iframe.current && event.source===iframe.current.contentWindow && event.origin==="null" && event.data==="preview-fault")
        setMessage(en?"Runtime error in preview. Check the last edit.":"Önizlemede çalışma zamanı hatası. Son düzenlemeyi kontrol et.");
    }
    window.addEventListener("message",report);
    return ()=>window.removeEventListener("message",report);
  },[]);
  const locked=busy||dirty||!!proposal;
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
      setUndo(instruction.startsWith("💬")?doc:undefined);
      propose(undefined); setDoc(updated);
      choose(updated.files.find(f=>f.path===target)??updated.files[0]);
      setFrame(""); setPrior(undefined); setName(""); setCommand("");
      setMessage(t("Kaydedildi.","Saved."));
    } catch(e) {
      setFailed(true);
      setMessage(e instanceof ApiError && e.status===507 ? t("Depolama sınırı doldu.","Storage limit reached.") :
        e instanceof ApiError && e.status===409 ?
        t("Sürüm değişti. Kodunu kopyalayıp yeniden aç.","Version conflict. Copy your edits and reopen.") :
        t("Kayıt başarısız. Dosya yolunu, boyutunu ve bağlantıyı kontrol et.","Save failed. Check path, size and connection."));
    } finally {setBusy(false);}
  }

  function save(){return commit(files,"✎ "+path);}
  const autosave=useEffectEvent(save);
  useEffect(()=>{
    if(!dirty || busy || failed || proposal) return;
    const timer=setTimeout(()=>autosave(),2200);
    return ()=>clearTimeout(timer);
  },[dirty,busy,failed,content,path,proposal]);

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
      setBusy(true);
      const next=plan(doc.files,text,versions.map(v=>v.instruction).filter(i=>i.startsWith("💬")),data);
      await preview(next);
      propose({next,text});
    } catch {setMessage(t("Komut uygulanamadı. Hedef dosyayı veya sözdizimini kontrol et.","Check the target file or syntax."));} finally {setBusy(false);}
  }

  type Candidate={id:string;revision:number;engine:string;instruction:string};
  const [candidates,setCandidates]=useState<Candidate[]>([]);
  useEffect(()=>{
    let active=true;
    api<Candidate[]>("projects/"+id+"/candidates").then(rows=>{if(active)setCandidates(rows);})
      .catch(()=>{if(active)setMessage(t("Adaylar yüklenemedi.","Candidates unavailable."));});
    return ()=>{active=false;};
  },[id,projects]);
  async function review(candidate:Candidate){
    setBusy(true);
    try{
      const next=await api<Document>("projects/"+candidate.id+"/editor");
      if(next.revision!==0||candidate.revision!==doc.revision)throw Error();
      const {transform}=await import("sucrase");
      const {checked,repaired}=checkCandidate(next.files,file=>transform(file.content,{
        transforms:file.path.endsWith(".ts")?["typescript"]:["typescript","jsx"]
      }));
      propose({next:checked,text:candidate.instruction});
      setMessage(repaired?t("Yerel onarım önerisi: ","Local repair suggestion: ")+repaired:
        t("Kabul etmeden önce değişiklikleri incele.","Review changes before accepting."));
    }catch{setMessage(t("Aday değişmiş veya sözdizimi geçersiz. Kaynak korundu.","Candidate changed or invalid syntax. Source preserved."));}
    finally{setBusy(false);}
  }

  const candidateKey=useRef({params:"",key:""});
  async function fork(){
    if(!quote)return;
    if(engine==="OPENAI"&&!confirm(t("Proje kodu ve son sohbetler OpenAI ile paylaşılacak. En fazla ","Project source and recent chat will be sent to OpenAI. Maximum credits: ")+quote.credits))return;
    const params=JSON.stringify([doc.revision,command,quote]);
    if(candidateKey.current.params!==params)candidateKey.current={params,key:crypto.randomUUID()};
    setBusy(true);
    try {
      await api("projects/"+id+"/candidates",{revision:doc.revision,requestId:candidateKey.current.key,
        instruction:command,model:quote.tier,quote:quote.credits});
      await refresh();
      setMessage(t("Aday ayrı proje olarak sıraya alındı.","Candidate queued as a separate project."));
      setCommand("");
    }catch(e){setMessage(e instanceof ApiError?e.message:t("Bağlantıyı kontrol et.","Check connection."));}
    finally{setBusy(false);}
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
    <Suspense fallback={<p>…</p>}><Code path={path} value={content} label={t("Dosya içeriği","File contents")} disabled={busy||!!proposal}
      change={v=>{setContent(v);setFailed(false);}}/></Suspense>
    {proposal && <div>
      {proposal.next.filter(f=>doc.files.find(old=>old.path===f.path)?.content!==f.content).map(f=>
        <details key={f.path} open><summary>{f.path}</summary>
          <pre>{compare(doc.files.filter(old=>old.path===f.path),[f])}</pre>
        </details>)}
      <button disabled={busy} onClick={async()=>{try{setFrame(await preview(proposal.next));}catch{setMessage(t("Öneri derlenemedi.","Proposal failed to compile."));}}}>{t("Öneriyi önizle","Preview proposal")}</button>
      <button disabled={busy} onClick={()=>commit(proposal.next,"💬 "+proposal.text)}>{t("Kabul et","Accept")}</button>
      <button disabled={busy} onClick={()=>{propose(undefined);setFrame("");}}>{t("Reddet","Reject")}</button>
    </div>}
    {undo && <button disabled={locked} onClick={()=>commit(undo.files,"↩ v"+undo.revision)}>{t("Öneriyi geri al","Undo proposal")}</button>}
    {error && <p role="alert">{t("Sözdizimi hatası.","Syntax error.")}
      {error.fix && <button disabled={busy||!!proposal} onClick={()=>propose({text:"Repair",next:files.map(f=>f.path===path?{path,content:content+error.fix}:f)})}>
        {t("Simülasyon · Onar","Simulation · Repair")} {error.fix}</button>}</p>}
    <div className="store-tabs">
      <button disabled={!dirty || busy || !!proposal} onClick={save}>{t("Dosyayı kaydet","Save file")}</button>
      {dirty && !proposal && <button disabled={busy} onClick={()=>choose(saved)}>{t("Geri al","Undo")}</button>}
      <button onClick={show}>{t("Önizle","Preview")}</button>
      {!locked && <a href={"/api/saas/projects/"+id+"/archive"} download>{t("ZIP indir","Download ZIP")}</a>}
      <button disabled={locked} onClick={toggleLanguage}>{en?"TR":"EN"}</button>
    </div>
    <p role="status">{busy?t("Kaydediliyor…","Saving…"):message}</p>
    {frame && <>
      <div className="store-tabs">
        {[390,768,1024].map((size,i)=><button key={size} aria-pressed={size===width} onClick={()=>setWidth(size)}>
          {[t("Mobil","Mobile"),"Tablet",t("Masaüstü","Desktop")][i]}</button>)}
        <button onClick={()=>setFrame("")}>{t("Önizlemeyi kapat","Close preview")}</button>
      </div>
      <div style={{overflow:"auto"}}><iframe ref={iframe} style={{width}} title={t("Uygulama önizlemesi","App preview")} sandbox="allow-scripts" referrerPolicy="no-referrer" srcDoc={frame} /></div>
    </>}
    <details>
      <summary>{t("Proje sohbeti · Yerel öneri 0 kredi","Project chat · Local suggestions 0 credits")}</summary>
      {versions.filter(v=>v.instruction.startsWith("💬")).reverse().map(v=><p key={v.revision}>{v.instruction} ✓ v{v.revision+1}</p>)}
      <small>{t("Başlık: Atlas · mavi arka plan · iletişim ekle · FAQ","Title: Atlas · blue background · add contact · FAQ")}</small>
      <input aria-label={t("Komut","Command")} value={command} maxLength={480} onChange={e=>setCommand(e.target.value)}/>
      <button disabled={locked||!command.trim()} onClick={()=>apply(command.trim())}>{t("Uygula","Apply")}</button>
      {candidates.filter(c=>c.revision===doc.revision).map(c=><button key={c.id} disabled={locked} onClick={()=>review(c)}>
        {t("Adayı incele","Review candidate")} · {c.engine==="OPENAI"?"OpenAI":t("Simülasyon","Simulation")} · {c.instruction}
      </button>)}
      {quote&&error&&<button disabled={locked} onClick={()=>setCommand(t("Sözdizimi hatasını analiz et ve yalnızca gerekli dosyaları onar: ","Analyze syntax error and repair only affected files: ")+path)}>{t("Onarım isteği hazırla","Prepare repair request")}</button>}
      {quote&&
        <details><summary>{engine==="OPENAI"?t("OpenAI · Ücretli aday","OpenAI · Paid candidate"):t("Ayrı aday proje · Ölçümlü simülasyon","Separate candidate · Metered simulation")}</summary>
          <p>{quote.tier} · {t("Tahmini","Estimate")} {quote.estimated} · {t("En fazla","Maximum")} {quote.credits} {engine==="OPENAI"?t("kredi","credits"):t("test kredisi","test credits")}</p>
          <button disabled={locked||balance<quote.credits||!command.trim()} onClick={fork}>{t("Kredi ayır ve kopya üret","Reserve credits and generate copy")}</button>
        </details>}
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
      <input aria-label={t("Projede ara","Search project")} placeholder={t("Projede ara","Search project")} value={search} onChange={e=>query(e.target.value)} />
      {[...doc.files].filter(f=>!search||(f.path+" "+f.content).toLowerCase().includes(search.toLowerCase())).sort((a,b)=>a.path.localeCompare(b.path)).map(f=><div key={f.path}>
        <button disabled={locked} aria-pressed={path===f.path} onClick={()=>choose(f)}>{f.path.split("/").join(" › ")}</button>
      </div>)}
      <input aria-label={t("Kaynak klasör","Source folder")} placeholder={t("Kaynak klasör (isteğe bağlı)","Source folder (optional)")} value={folder} onChange={e=>setFolder(e.target.value)}/>
      <input aria-label={t("Yeni dosya","New file")} placeholder="src/utils.ts" maxLength={200} value={name} onChange={e=>setName(e.target.value)}/>
      <div className="store-tabs">
        <button disabled={locked||!name} onClick={()=>{
          try {const next=move(files,folder||path,name); void commit(next,"→ "+name,next[files.findIndex(f=>f.path===path)].path);}
          catch {setMessage(t("Geçersiz yol veya çakışma.","Invalid path or conflict."));}
        }}>{t("Taşı / yeniden adlandır","Move / rename")}</button>
        <button disabled={locked||!name} onClick={()=>commit([...files,{path:name+"/README.md",content:""}],"+ "+name,name+"/README.md")}>{t("Klasör oluştur","Create folder")}</button>
        <button disabled={locked||!name} onClick={()=>commit([...files,{path:name,content:""}],"+ "+name,name)}>{t("Dosya oluştur","Create file")}</button>
        <button disabled={locked||files.length===1} onClick={()=>confirm(path+" ?")&&commit(files.filter(f=>f.path!==path),"− "+path)}>{t("Dosyayı sil","Delete file")}</button>
      </div>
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
    <Github key={id+":"+doc.revision} id={id} revision={doc.revision} locked={locked}/>
    {!locked&&<Privacy project={id}/>}
  </div>;
}
