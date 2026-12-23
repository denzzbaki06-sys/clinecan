import { useEffect, useState } from "react";
import { api } from "./api";

type Summary = { revenue: number; api: number; simulated: number; estimatedTry: number;
  fx: number; exposure: number; unknown: number; timeouts: number };

export default function Finance() {
  const [data,setData] = useState<Summary>();
  const [error,setError] = useState(false);
  useEffect(() => { api<Summary>("admin/finance").then(setData).catch(() => setError(true)); }, []);
  if (!data) return <p>{error ? "Finans raporu alınamadı." : "Yükleniyor…"}</p>;
  return <section>
    <small>TEST VERİLERİ · TÜM ZAMANLAR</small>
    <h2>Tahmini brüt kâr ₺{data.estimatedTry.toFixed(4)}</h2>
    <p>Net test geliri ₺{(data.revenue / 100).toFixed(2)} · OpenAI {(data.api / 1e6).toFixed(6)} USD · Simülasyon {(data.simulated / 1e6).toFixed(6)} USD</p>
    <p>Hesaplama kuru ₺{data.fx}/USD. Vergi, komisyon ve doğrulanmamış maliyetler hariç.</p>
    <p>{data.timeouts} zaman aşımı · {data.unknown} belirsiz sonuç · Açık maliyet rezervasyonu {(data.exposure / 1e6).toFixed(6)} USD</p>
  </section>;
}
