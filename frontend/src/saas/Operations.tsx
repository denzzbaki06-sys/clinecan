import {useState} from "react";
import {api,ApiError} from "./api";
import {tr} from "../locale";

export function Privacy({project}:{project?:string}){
  const [message,status]=useState("");
  const [busy,setBusy]=useState(false);
  const target=project?"projects/"+project:"me";
  return <details>
    <summary>{project?tr("Projeyi sil","Delete project"):tr("Verilerim ve hesap kapatma","My data and account closure")}</summary>
    {!project&&<a href="/api/saas/me/export" download>{tr("Verilerimi indir","Download my data")}</a>}
    <p>{project?tr("Dosyalar ve tüm sürümler silinir. Ayrı kopyalar korunur.","Files and revisions will be erased. Separate copies remain."):
      tr("Hesabına, kredilerine ve tüm projelerine erişimin sona erer. Finansal kayıtlar ve süresi dolmamış yedekler saklanır.",
         "You lose access to your account, credits and projects. Financial records and unexpired backups remain.")}</p>
    <form onSubmit={async e=>{
      e.preventDefault();
      const form=e.currentTarget;
      const data=new FormData(form);
      if(!confirm(tr("Geri alınamaz. Devam edilsin mi?","This cannot be undone. Continue?"))) return;
      setBusy(true);
      try {
        await api(target+"/erase",{password:data.get("password"),confirm:project??"DELETE"});
        location.reload();
      }catch(error){
        status(error instanceof ApiError&&error.status===409?tr("Bekleyen işlemleri ve borcu kontrol et.","Check pending jobs, orders and debt."):
          tr("Silinemedi. Şifreni ve yetkilerini kontrol et.","Could not erase. Check password and permissions."));
      }finally{form.reset();setBusy(false);}
    }}>
      <label>{tr("Mevcut parola","Current password")}<input type="password" autoComplete="current-password" name="password" required/></label>
      <button disabled={busy}>{tr("Kalıcı olarak sil","Permanently erase")}</button>
    </form>
    <p>{message}</p>
  </details>;
}

type Health={paused:boolean;running:number;queued:number;stale:number;failures:number;unknown_cost:number};
export function Operations(){
  const [health,set]=useState<Health>();
  const [issues,setIssues]=useState(0);
  const [error,fail]=useState(false);
  async function load(toggle=false){
    try{
      if(toggle&&health&&confirm(tr("Üretim ve yeni sipariş ayarı değişsin mi?","Change generation and new order availability?")))
        await api("admin/operations",{paused:!health.paused},"PUT");
      set(await api<Health>("admin/operations"));fail(false);
      const report=await api<{state:string;total:number}[]>("admin/notifications");
      setIssues(report.filter(r=>["FAILED","UNKNOWN"].includes(r.state)).reduce((sum,r)=>sum+r.total,0));
    }catch{fail(true);}
  }
  return <details onToggle={e=>{if(e.currentTarget.open)void load();}}>
    <summary>{tr("Sistem izleme ve acil durdurma","Monitoring and emergency stop")}</summary>
    {health&&<>
      <p>{tr("Başarısız veya belirsiz e-posta gönderimleri","Failed or uncertain email attempts")} · {issues}</p>
      <p>{tr("Kuyruk / çalışan / takılan","Queued / running / stale")} · {health.queued} / {health.running} / {health.stale}</p>
      <p>{tr("Son saat hata / bilinmeyen maliyet","Failures last hour / unknown cost")} · {health.failures} / {health.unknown_cost}</p>
      <button onClick={()=>load(true)}>{health.paused?tr("Devam et","Resume"):tr("Üretimi ve yeni siparişleri durdur","Pause generation and new orders")}</button>
    </>}
    <button onClick={()=>load()}>{tr("Durumu getir","Refresh status")}</button>
    {error&&<p role="alert">{tr("Durum doğrulanamadı.","Status unconfirmed.")}</p>}
  </details>;
}

type Preferences={language:string;billing:boolean};
export function Notifications(){
  const [prefs,set]=useState<Preferences>();
  const [busy,wait]=useState(false);
  const [message,show]=useState("");
  async function sync(save=false){
    wait(true);show("");
    try{
      if(save&&prefs){
        await api("me/notifications",prefs,"PUT");
        show(tr("Tercihler güncellendi.","Preferences updated."));
      }else set(await api<Preferences>("me/notifications"));
    }catch{show(tr("Tercihler güncellenemedi. Tekrar dene.","Could not update preferences. Try again."))}
    finally{wait(false)}
  }
  return <details onToggle={e=>{if(e.currentTarget.open)void sync()}}>
    <summary>{tr("Bildirimler","Notifications")}</summary>
    {prefs&&<>
      <label>{tr("E-posta dili","Email language")}
        <select disabled={busy} value={prefs.language} onChange={e=>set({...prefs,language:e.target.value})}>
          <option value="tr">Türkçe</option><option value="en">English</option>
        </select>
      </label>
      <label><input type="checkbox" disabled={busy} checked={prefs.billing}
        onChange={e=>set({...prefs,billing:e.target.checked})}/>{tr("Kredi ve iade bildirimleri","Purchase and refund emails")}</label>
      <p>{tr("Hesap ve güvenlik e-postaları her zaman açık.","Account and security emails are always on.")}</p>
      <button disabled={busy} onClick={()=>sync(true)}>{tr("Tercihleri uygula","Apply preferences")}</button>
    </>}
    <p>{message}</p>
  </details>
}
