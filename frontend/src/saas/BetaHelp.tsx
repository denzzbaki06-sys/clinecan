import {useRef,useState} from "react";
import {tr as t} from "../locale";
import {api,ApiError} from "./api";

type State="OPEN"|"REVIEW"|"RESOLVED";
type Ticket={id:string;kind:"IDEA"|"BUG";body:string;state:State;created_at:string};
const labels={
  OPEN:t("Açık","Open"),REVIEW:t("İnceleniyor","In review"),RESOLVED:t("Çözüldü","Resolved"),
  IDEA:t("Öneri","Suggestion"),BUG:t("Hata","Bug")
};
const states:State[]=["OPEN","REVIEW","RESOLVED"];

function Tickets({admin=false,verified=true}:{admin?:boolean;verified?:boolean}){
  const [items,setItems]=useState<Ticket[]>([]);
  const [busy,setBusy]=useState(false);
  const [message,show]=useState("");
  const [page,setPage]=useState(0);
  const [state,filter]=useState<State>("OPEN");
  const request=useRef({key:"",id:""});
  async function load(target=page,status=state,action?:()=>Promise<void>){
    setBusy(true);show("");
    try{
      if(action)await action();
      const rows=await api<Ticket[]>(admin?"admin/feedback?state="+status+"&page="+target:"feedback");
      setItems(rows);setPage(target);filter(status);
    }catch(error){
      const code=error instanceof ApiError?error.status:0;
      show(code===429?t("İstek sınırına ulaşıldı. Biraz bekle. Hesap başına saatte en fazla beş bildirim gönderilebilir.","Request limit reached. Try later. Each account can submit up to five reports per hour."):
        code===422?t("Gizli bilgileri çıkar ve en az beş karakter yaz.","Remove secrets and enter at least five characters."):
        t("Durum doğrulanamadı. Listeyi yenile.","Could not confirm the result. Refresh the list."));
    }finally{setBusy(false)}
  }
  return <details onToggle={e=>{if(e.currentTarget.open)void load(0)}}>
    <summary>{admin?t("Beta bildirimlerini yönet","Manage beta reports"):t("Hata bildir veya öneri paylaş","Report a bug or share feedback")}</summary>
    {admin?<label>{t("Durum filtresi","Filter by status")}
      <select value={state} disabled={busy} onChange={e=>load(0,e.target.value as State)}>
        {states.map(s=><option key={s} value={s}>{labels[s]}</option>)}
      </select></label>:verified?<form onSubmit={e=>{
        e.preventDefault();
        const form=e.currentTarget;
        const data=new FormData(form);
        const kind=data.get("kind"),body=String(data.get("body")).trim();
        const key=JSON.stringify([kind,body]);
        if(request.current.key!==key)request.current={key,id:crypto.randomUUID()};
        void load(0,state,async()=>{
          await api("feedback",{requestId:request.current.id,body,kind});
          form.reset();request.current.key="";
          show(t("Bildirimin alındı.","Report received."));
        });
      }}>
        <label>{t("Bildirim türü","Report type")}<select name="kind" disabled={busy}>
          <option value="BUG">{labels.BUG}</option><option value="IDEA">{labels.IDEA}</option>
        </select></label>
        <label>{t("Açıklama","Description")}<textarea name="body" required minLength={5} maxLength={1500} disabled={busy}
          placeholder={t("Hangi adımda ne oldu? Ne bekliyordun?","What happened and what did you expect?")}/></label>
        <p>{t("Yalnızca yazdığın metin yöneticilere iletilir. Şifre, anahtar veya kişisel veri ekleme.",
          "Only your text goes to administrators. Omit passwords, keys and personal data.")}</p>
        <button disabled={busy}>{t("Bildirim gönder","Send report")}</button>
      </form>:<p>{t("Göndermek için e-postanı doğrula.","Verify your email to submit.")}</p>}
    {message&&<p role="status">{message}</p>}
    <button disabled={busy} onClick={()=>load()}>{t("Listeyi yenile","Refresh list")}</button>
    {items.map(row=><article key={row.id}>
      <b>{labels[row.kind]} · {labels[row.state]}</b>
      <p>{new Date(row.created_at).toLocaleString()} · {row.id.slice(0,8)}</p>
      <p style={{whiteSpace:"pre-wrap"}}>{row.body}</p>
      {admin&&states.filter(s=>s!==row.state).map(s=><button key={s} disabled={busy}
        onClick={()=>load(page,state,()=>api("admin/feedback/"+row.id,{previous:row.state,state:s},"PUT"))}>{labels[s]}</button>)}
    </article>)}
    {admin&&<nav className="store-tabs">
      <button disabled={busy||!page} onClick={()=>load(page-1)}>{t("Önceki","Previous")}</button>
      <button disabled={busy||items.length<20} onClick={()=>load(page+1)}>{t("Sonraki","Next")}</button>
    </nav>}
  </details>
}

export function BetaInbox(){return <section><Tickets admin/></section>}

export function BetaHelp({verified,simulation}:{verified:boolean;simulation:boolean}){
  const dialog=useRef<HTMLDialogElement>(null);
  return <>
    <button aria-label={t("İlk adımlar ve geri bildirim","Get started and give feedback")}
      onClick={()=>dialog.current?.showModal()}>?</button>
    <dialog ref={dialog} aria-labelledby="beta-title" style={{margin:"auto",padding:0,width:"min(92vw,520px)",maxHeight:"85dvh",background:"transparent",border:0,color:"inherit"}}>
      <section style={{margin:0}}>
        <button style={{float:"right"}} onClick={()=>dialog.current?.close()}>{t("Kapat","Close")}</button>
        <h2 id="beta-title">{t("İlk adımlar","Get started")}</h2>
        {simulation&&<p>{t("Simülasyon · Örnek projeler gerçek AI çağrısı olmadan hazırlanır.","Simulation · Sample projects use no live AI.")}</p>}
        <ol style={{paddingInlineStart:"1.3em"}}>
          <li>{t("Davetle kaydol ve e-postandaki kodu gir.","Register by invitation and enter your email code.")}</li>
          <li>{t("Deneme kredilerini kontrol et. Mağazada yalnız simülasyonu kullan.","Check your trial credits. Use simulation only in the store.")}</li>
          <li>{t("Uygulama türünü seç, fikrini yaz ve kredi üst sınırını kontrol ederek proje oluştur.","Select a type, describe your idea and check the credit cap before creating a project.")}</li>
          <li>{t("Projeni aç, dosyayı düzenle ve kaydet. Önizlemeyi kontrol edip ZIP indir.","Open your project, edit and save a file. Check the preview and download the ZIP.")}</li>
        </ol>
        <Tickets verified={verified}/>
      </section>
    </dialog>
  </>
}
