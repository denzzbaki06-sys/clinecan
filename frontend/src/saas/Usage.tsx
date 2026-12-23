import { useEffect, useState } from "react";
import { api } from "./api";

type Usage = {
  id: string; email: string; jobs: number; inputs: number; cached: number; outputs: number;
  credits: number; held: number; micros: number; daily_limit: number; monthly_limit: number;
  provider_total: number; failed_cost: number; cancelled_cost: number; unreported: number;
};

export default function UsageReport() {
  const [rows, setRows] = useState<Usage[]>([]);
  const [status, setStatus] = useState("");
  async function load() {
    try {
      setRows(await api<Usage[]>("admin/usage"));
      setStatus("");
    } catch { setStatus("Rapor alınamadı."); }
  }
  useEffect(() => {
    api<Usage[]>("admin/usage").then(setRows).catch(() => setStatus("Rapor alınamadı."));
  }, []);
  async function update(row: Usage, data: FormData) {
    try {
      await api("admin/limits/" + row.id, {
        daily: Number(data.get("daily")), monthly: Number(data.get("monthly")),
      }, "PUT");
      await load();
      setStatus("Limitler kaydedildi.");
    } catch { setStatus("Limitler kaydedilemedi."); }
  }
  return <section>
    <small>YÖNETİCİ · TÜM ZAMANLAR</small>
    <h2>Kullanım ve maliyet</h2>
    <p>Hesaplanan toplam {(rows.reduce((sum, row) => sum + row.micros, 0) / 1e6).toFixed(6)} USD</p>
    <button onClick={load}>Yenile</button>
    <p role="status">{status}</p>
    {rows.map(row => <article key={row.id}>
      <h3>{row.email}</h3>
      <p>{row.jobs} istek · {row.inputs} giriş ({row.cached} önbellek) ve {row.outputs} çıkış tokenı</p>
      <p>{row.credits} kredi harcandı · {row.held} beklemede · {(row.micros / 1e6).toFixed(6)} USD</p>
      <p>Sağlayıcı · {(row.provider_total / 1e6).toFixed(6)} USD · İptal {(row.cancelled_cost / 1e6).toFixed(6)} USD · Hata {(row.failed_cost / 1e6).toFixed(6)} USD · Bedeli bilinmeyen {row.unreported}</p>
      <details><summary>Kredi limitleri (UTC)</summary>
        <form onSubmit={event => {
          event.preventDefault();
          void update(row, new FormData(event.currentTarget));
        }}>
          <label>Günlük<input type="number" name="daily" required min="0" defaultValue={row.daily_limit} /></label>
          <label>Aylık<input type="number" name="monthly" required min="0" defaultValue={row.monthly_limit} /></label>
          <button>Limitleri kaydet</button>
        </form>
      </details>
    </article>)}
  </section>;
}
