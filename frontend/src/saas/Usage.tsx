import { tr } from "../locale";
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
    } catch { setStatus(tr("Rapor alınamadı.","Report unavailable.")); }
  }
  useEffect(() => {
    api<Usage[]>("admin/usage").then(setRows).catch(() => setStatus(tr("Rapor alınamadı.","Report unavailable.")));
  }, []);
  async function update(row: Usage, data: FormData) {
    try {
      await api("admin/limits/" + row.id, {
        daily: Number(data.get("daily")), monthly: Number(data.get("monthly")),
      }, "PUT");
      await load();
      setStatus(tr("Limitler kaydedildi.","Limits saved."));
    } catch { setStatus(tr("Limitler kaydedilemedi.","Could not save limits.")); }
  }
  return <section>
    <small>{tr("YÖNETİCİ · TÜM ZAMANLAR","ADMIN · ALL TIME")}</small>
    <h2>{tr("Kullanım ve maliyet","Usage and cost")}</h2>
    <p>{tr("Hesaplanan toplam","Calculated total")} {(rows.reduce((sum, row) => sum + row.micros, 0) / 1e6).toFixed(6)} USD</p>
    <button onClick={load}>{tr("Yenile","Refresh")}</button>
    <p role="status">{status}</p>
    {rows.map(row => <article key={row.id}>
      <h3>{row.email}</h3>
      <p>{row.jobs} {tr("istek ·","requests ·")} {row.inputs} {tr("giriş (","input (")}{row.cached} {tr("önbellek) ve","cached) and")} {row.outputs} {tr("çıkış tokenı","output tokens")}</p>
      <p>{row.credits} {tr("kredi harcandı ·","credits spent ·")} {row.held} {tr("beklemede ·","pending ·")} {(row.micros / 1e6).toFixed(6)} USD</p>
      <p>{tr("Sağlayıcı ·","Provider ·")} {(row.provider_total / 1e6).toFixed(6)} {tr("USD · İptal","USD · Cancelled")} {(row.cancelled_cost / 1e6).toFixed(6)} {tr("USD · Hata","USD · Error")} {(row.failed_cost / 1e6).toFixed(6)} {tr("USD · Bedeli bilinmeyen","USD · Unknown cost")} {row.unreported}</p>
      <details><summary>{tr("Kredi limitleri (UTC)","Credit limits (UTC)")}</summary>
        <form onSubmit={event => {
          event.preventDefault();
          void update(row, new FormData(event.currentTarget));
        }}>
          <label>{tr("Günlük","Daily")}<input type="number" name="daily" required min="0" defaultValue={row.daily_limit} /></label>
          <label>{tr("Aylık","Monthly")}<input type="number" name="monthly" required min="0" defaultValue={row.monthly_limit} /></label>
          <button>{tr("Limitleri kaydet","Save limits")}</button>
        </form>
      </details>
    </article>)}
  </section>;
}
