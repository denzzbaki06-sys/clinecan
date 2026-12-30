import {useEffect,useState} from "react";
import {tr} from "../locale";
import {api} from "./api";

function Simulation({id,locked}:{id:string;locked:boolean}) {
  const [state,setState]=useState("");
  const [busy,setBusy]=useState(false);
  const [result,setResult]=useState("");
  async function run(){
    setBusy(true);setResult("");
    const path="projects/"+id+"/github/";
    try {
      if(!state)setState((await api<{state:string}>(path+"start",{})).state);
      else {
        const data=await api<{files:string[];mode:string}>(path+"simulate",{state});
        setResult(data.mode+" · "+data.files.join(", "));setState("");
      }
    }catch{setState("");setResult(tr("Oturumu ve sürümü kontrol et.","Check session and revision."));}
    finally{setBusy(false);}
  }
  return <details><summary>GitHub · {tr("Simülasyon","Simulation")}</summary>
    <p>{tr("Yalnızca seçilen depo · Dosya yazma. GitHub’a veri gönderilmez.","Selected repository only · Write contents. No data sent to GitHub.")}</p>
    <button disabled={locked||busy} onClick={run}>{state?tr("Aktarımı simüle et","Simulate export"):tr("İzinleri incele","Review permissions")}</button>
    {state&&<button disabled={busy} onClick={()=>setState("")}>{tr("Vazgeç","Cancel")}</button>}
    <p>{result}</p>
  </details>;
}

type Status={enabled:boolean;login:string|null};
type Review={
  approval:string;
  target:{name:string;branch:string;head:string};
  changes:{path:string;before:string|null;after:string}[];
};

export default function Github({id,revision,locked}:{id:string;revision:number;locked:boolean}) {
  const [status,setStatus]=useState<Status>();
  const [message,setMessage]=useState("");
  const [busy,setBusy]=useState(false);
  const [url,setUrl]=useState("");
  const [repository,setRepository]=useState("");
  const [review,setReview]=useState<Review>();
  useEffect(()=>{
    let active=true;
    api<Status>("github").then(s=>{if(active)setStatus(s)}).catch(()=>{});
    return ()=>{active=false};
  },[]);
  async function run(task:()=>Promise<void>){
    setBusy(true);setMessage("");
    try {await task()}
    catch {
      setReview(undefined);setUrl("");
      setStatus(await api<Status>("github").catch(()=>undefined));
      setMessage(tr("İşlem doğrulanamadı. GitHub’da bağlantıyı, depo izinlerini ve son commit’i kontrol et.",
        "Could not verify the result. Check the GitHub connection, repository permissions and latest commit."));
    }finally{setBusy(false)}
  }
  if(!status?.enabled)return <Simulation id={id} locked={locked}/>;
  const blocked=busy||locked;
  return <details><summary>GitHub · {status.login||tr("Hesap bağla","Connect account")}</summary>
    {!status.login ? <>
      <p>{tr("Yalnızca seçili özel depolar için dosya yazma izni ver.","Grant contents write access only to selected private repositories.")}</p>
      <button disabled={blocked} onClick={()=>run(async()=>{
        setUrl((await api<{url:string}>("github/connect/"+id,{})).url);
      })}>{tr("Bağlantı başlat","Start connection")}</button>
      {url&&<p><a href={url} target="_blank" rel="noopener noreferrer">{tr("GitHub’da yetkilendir","Authorize on GitHub")}</a></p>}
      <button disabled={busy} onClick={()=>run(async()=>setStatus(await api<Status>("github")))}>
        {tr("Bağlantıyı kontrol et","Check connection")}</button>
    </> : <>
      <button disabled={busy} onClick={()=>run(async()=>{
        await api("github/disconnect",{});setReview(undefined);setUrl("");setStatus({enabled:true,login:null});setRepository("");
      })}>{tr("Bağlantıyı kaldır","Disconnect")}</button>
      <label>{tr("Özel depo","Private repository")}
        <input disabled={busy} placeholder="owner/repository" value={repository}
          onChange={e=>{setRepository(e.target.value);setReview(undefined);setMessage("")}}/></label>
      <button disabled={blocked||!repository.trim()} onClick={()=>run(async()=>{
        setReview(await api<Review>("github/preview",{project:id,revision,repository:repository.trim()}));
      })}>{tr("Değişiklikleri incele","Review changes")}</button>
      {review&&<>
        <p dir="ltr">{review.target.name} · {review.target.branch} · {review.target.head.slice(0,10)}</p>
        {review.changes.map(c=><details key={c.path}>
          <summary>{c.before===null?"+":"Δ"} {c.path}</summary>
          {c.before!==null&&<>{tr("Önce","Before")}<pre>{c.before}</pre></>}
          {tr("Sonra","After")}<pre>{c.after}</pre>
        </details>)}
        {review.changes.length===0?<p>{tr("Değişiklik yok.","No changes.")}</p>:<>
          <p>{tr("Bu commit depo otomasyonlarını tetikleyebilir. Dosyaları gizli bilgiler için incele.",
            "This commit may trigger repository automation. Check files for secrets.")}</p>
          <button disabled={blocked} onClick={()=>{
            const name=review.target.name+" · "+review.target.branch;
            if(!window.confirm(name+" — "+tr("Bu değişiklikler GitHub’a yazılsın mı?","Commit these changes to GitHub?")))return;
            void run(async()=>{
              setReview(undefined);
              const data=await api<{oid:string}>("github/commit",{approval:review.approval,approved:true});
              setMessage("Commit · "+data.oid);
            });
          }}>{tr("Onayla ve commit oluştur","Approve and commit")}</button>
          <button disabled={busy} onClick={()=>setReview(undefined)}>{tr("Vazgeç","Cancel")}</button>
        </>}
      </>}
    </>}
    <p role="status">{message}</p>
    <Simulation id={id} locked={locked}/>
  </details>;
}
