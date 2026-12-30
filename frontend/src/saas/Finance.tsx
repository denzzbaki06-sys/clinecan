import { tr } from "../locale";
import { useEffect, useState } from "react";
import { api } from "./api";

type Summary = { invoiced:number; realNet:number; realRevenue:number; commission:number; exchange:number; server:number; revenue: number; api: number; simulated: number; estimatedTry: number;
  fx: number; exposure: number; unknown: number; timeouts: number };

export default function Finance() {
  const [data,setData] = useState<Summary>();
  const [error,setError] = useState(false);
  useEffect(() => { api<Summary>("admin/finance").then(setData).catch(() => setError(true)); }, []);
  if (!data) return <p>{error ? tr("Finans raporu alınamadı.","Could not load financial report.") : tr("Yükleniyor…","Loading…")}</p>;
  return <section>
    <small>{tr("TEST VERİLERİ · TÜM ZAMANLAR","TEST DATA · ALL TIME")}</small>
    <h2>{tr("Simülasyon kârı ₺","Simulated profit ₺")}{data.estimatedTry.toFixed(4)}</h2>
    <p>{tr("Net test geliri ₺","Net test revenue ₺")}{(data.revenue / 100).toFixed(2)} {tr("· Fatura ile doğrulanan","· Invoiced")} {(data.invoiced / 1e6).toFixed(6)} {tr("USD · OpenAI (doğrulanan + tahmini)","USD · OpenAI (verified + estimated)")} {(data.api / 1e6).toFixed(6)} {tr("USD · Simülasyon","USD · Simulation")} {(data.simulated / 1e6).toFixed(6)} USD</p>
    <p>{tr("Hesaplama kuru ₺","Exchange rate ₺")}{data.fx}{tr("/USD. Vergi ve doğrulanmamış maliyetler hariç.","/USD. Excludes tax and unconfirmed costs.")}</p>
    <p>{tr("Gerçek gelir ₺","Actual revenue ₺")}{data.realRevenue} · Net ₺{data.realNet.toFixed(4)} {tr("· Kur farkı ₺","· FX difference ₺")}{data.exchange.toFixed(4)}</p>
    <p>{tr("Sunucu ₺","Server ₺")}{data.server} {tr("· Test komisyonu ₺","· Test fee ₺")}{data.commission.toFixed(2)}</p>
    <Pricing />
    <p>{data.timeouts} {tr("zaman aşımı ·","timeouts ·")} {data.unknown} {tr("belirsiz sonuç · Açık maliyet rezervasyonu","unknown results · Outstanding cost hold")} {(data.exposure / 1e6).toFixed(6)} USD</p>
  </section>;
}

type PricingData = {
  packs: { sku:string; credits:number; price_kurus:number }[];
  rates: { tier:string; uncached:number; cached:number; emitted:number }[];
  budget: { daily_micros:number; monthly_micros:number; server_kurus:number; commission_bp:number; fx_bp:number };
};

function Pricing() {
  const [data,setData] = useState<PricingData>();
  const [status,setStatus] = useState("");
  useEffect(() => { api<PricingData>("admin/pricing").then(setData).catch(() => setStatus(tr("Tarife alınamadı.","Could not load pricing."))); }, []);
  function row(key:string, labels:string[], values:number[]) {
    return <form key={key} onSubmit={async event => {
      event.preventDefault();
      const fields = new FormData(event.currentTarget);
      const [first,second,third=0,commission=0,spread=0] = labels.map(label => Number(fields.get(label)));
      try {
        await api("admin/pricing",{key,first,second,third,commission,spread},"PUT");
        setStatus(key + tr(" kaydedildi. Güncel rapor için sayfayı yenileyin."," saved. Refresh for current figures."));
      } catch { setStatus(tr("Kaydedilemedi. Fiyat tabanını ve sınırları kontrol edin.","Save failed. Check rate floors and limits.")); }
    }}>
      <h3>{key}</h3>
      {labels.map((label,i) => <label key={label}>{label}
        <input type="number" required min="0" name={label} defaultValue={values[i]}/>
      </label>)}
      <button>{tr("Kaydet","Save")}</button>
    </form>;
  }
  const b=data?.budget;
  return <details><summary>{tr("Fiyat ve bütçe yönetimi","Pricing and budget")}</summary>
    {data?.packs.map(p => row(p.sku,[tr("Kredi","Credits"),tr("Fiyat (kuruş)","Price (kuruş)")],[p.credits,p.price_kurus]))}
    <p>{tr("Model fiyatları milyon token başına binde bir USD cinsindendir.","Model prices are in thousandths of USD per million tokens.")}</p>
    {data?.rates.map(r => row(r.tier,[tr("Giriş","Input"),tr("Önbellek","Cached"),tr("Çıkış","Output")],[r.uncached,r.cached,r.emitted]))}
    {b && row("budget",[tr("Günlük (µUSD)","Daily (µUSD)"),tr("Aylık (µUSD)","Monthly (µUSD)"),tr("Toplam sunucu (kuruş)","Total server (kuruş)"),tr("Komisyon (baz puan)","Fee (basis points)"),tr("Kur farkı (baz puan)","FX difference (basis points)")],
      [b.daily_micros,b.monthly_micros,b.server_kurus,b.commission_bp,b.fx_bp])}
    <p role="status">{status}</p>
  </details>;
}
