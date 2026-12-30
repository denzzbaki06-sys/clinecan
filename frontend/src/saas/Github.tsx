import {useState} from "react";
import {tr} from "../locale";
import {api} from "./api";

export default function Github({id,locked}:{id:string;locked:boolean}) {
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
