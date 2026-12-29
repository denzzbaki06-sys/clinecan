import { useEffect, useState } from "react";
import { api } from "./api";

type Summary = { invoiced:number; realNet:number; realRevenue:number; commission:number; exchange:number; server:number; revenue: number; api: number; simulated: number; estimatedTry: number;
  fx: number; exposure: number; unknown: number; timeouts: number };

export default function Finance() {
  const [data,setData] = useState<Summary>();
  const [error,setError] = useState(false);
  useEffect(() => { api<Summary>("admin/finance").then(setData).catch(() => setError(true)); }, []);
  if (!data) return <p>{error ? "Finans raporu alınamadı." : "Yükleniyor…"}</p>;
  return <section>
    <small>TEST VERİLERİ · TÜM ZAMANLAR</small>
    <h2>Simülasyon kârı ₺{data.estimatedTry.toFixed(4)}</h2>
    <p>Net test geliri ₺{(data.revenue / 100).toFixed(2)} · Fatura ile doğrulanan {(data.invoiced / 1e6).toFixed(6)} USD · OpenAI (doğrulanan + tahmini) {(data.api / 1e6).toFixed(6)} USD · Simülasyon {(data.simulated / 1e6).toFixed(6)} USD</p>
    <p>Hesaplama kuru ₺{data.fx}/USD. Vergi ve doğrulanmamış maliyetler hariç.</p>
    <p>Gerçek gelir ₺{data.realRevenue} · Net ₺{data.realNet.toFixed(4)} · Kur farkı ₺{data.exchange.toFixed(4)}</p>
    <p>Sunucu ₺{data.server} · Test komisyonu ₺{data.commission.toFixed(2)}</p>
    <Pricing />
    <p>{data.timeouts} zaman aşımı · {data.unknown} belirsiz sonuç · Açık maliyet rezervasyonu {(data.exposure / 1e6).toFixed(6)} USD</p>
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
  useEffect(() => { api<PricingData>("admin/pricing").then(setData).catch(() => setStatus("Tarife alınamadı.")); }, []);
  function row(key:string, labels:string[], values:number[]) {
    return <form key={key} onSubmit={async event => {
      event.preventDefault();
      const fields = new FormData(event.currentTarget);
      const [first,second,third=0,commission=0,spread=0] = labels.map(label => Number(fields.get(label)));
      try {
        await api("admin/pricing",{key,first,second,third,commission,spread},"PUT");
        setStatus(key + " kaydedildi. Güncel rapor için sayfayı yenileyin.");
      } catch { setStatus("Kaydedilemedi. Fiyat tabanını ve sınırları kontrol edin."); }
    }}>
      <h3>{key}</h3>
      {labels.map((label,i) => <label key={label}>{label}
        <input type="number" required min="0" name={label} defaultValue={values[i]}/>
      </label>)}
      <button>Kaydet</button>
    </form>;
  }
  const b=data?.budget;
  return <details><summary>Fiyat ve bütçe yönetimi</summary>
    {data?.packs.map(p => row(p.sku,["Kredi","Fiyat (kuruş)"],[p.credits,p.price_kurus]))}
    <p>Model fiyatları milyon token başına binde bir USD cinsindendir.</p>
    {data?.rates.map(r => row(r.tier,["Giriş","Önbellek","Çıkış"],[r.uncached,r.cached,r.emitted]))}
    {b && row("budget",["Günlük (µUSD)","Aylık (µUSD)","Toplam sunucu (kuruş)","Komisyon (baz puan)","Kur farkı (baz puan)"],
      [b.daily_micros,b.monthly_micros,b.server_kurus,b.commission_bp,b.fx_bp])}
    <p role="status">{status}</p>
  </details>;
}
