import { tr } from "../locale";
import { useEffect, useState } from "react";
import { api } from "./api";

type Pack = { sku: string; title: string; credits: number; price_kurus: number };
type Catalog = { provider: string; packs: Pack[] };
type Order = Omit<Pack, "title"> & {
  id: string; state: string; provider: string; created_at: string;
};
type Session = { id: string; state: string; provider: string; url?: string };
type Total = { provider: string; sales: number; gross: number; net: number; refunded: number; disputes: number };
type Sales = { totals: Total[]; orders: (Order & { email: string; payment_id?: string; checks: number; next_check: string })[] };
const labels: Record<string,string> = {
  CREATING: tr("Hazırlanıyor","Preparing"), PENDING: tr("Ödeme bekleniyor","Awaiting payment"), PAID: tr("Ödendi","Paid"), FAILED: tr("Başarısız","Failed"),
  REFUNDED: tr("İade edildi","Refunded"), CHARGEBACK: tr("Ters ibraz","Chargeback"), REFUND_PENDING: tr("İade doğrulanıyor","Verifying refund"),
};
const money = (kurus: number) => (kurus / 100).toLocaleString(tr("tr-TR","en-US"), {style:"currency", currency:"TRY"});
const provider = (name: string) => name === "DISABLED" ? tr("Kapalı","Disabled") : name === "MOCK" ? tr("Simülasyon","Simulation") : "iyzico sandbox";

export default function Store({ verified, refresh }: { verified: boolean; refresh: () => Promise<void> }) {
  const [catalog, setCatalog] = useState<Catalog>();
  const [orders, setOrders] = useState<Order[]>([]);
  const [choice, setChoice] = useState<{pack: Pack; key: string}>();
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState("");
  useEffect(() => {
    Promise.all([api<Catalog>("payments/catalog"), api<Order[]>("payments/orders")])
      .then(([data, rows]) => { setCatalog(data); setOrders(rows); })
      .catch(() => setMessage(tr("Mağaza yüklenemedi.","Could not load store.")));
  }, []);

  async function checkout(id?: string) {
    setBusy(true);
    setMessage("");
    try {
      if (!id && choice) {
        const session = await api<Session>("payments/orders", {sku: choice.pack.sku, credits: choice.pack.credits, price: choice.pack.price_kurus, requestId: choice.key});
        if (session.provider === "IYZICO_SANDBOX" && session.url) {
          window.location.assign(session.url);
          return;
        }
        id = session.id;
      }
      if (!id) return;
      await api("payments/orders/" + id + "/confirm", {});
      const rows = await api<Order[]>("payments/orders");
      setOrders(rows);
      await refresh();
      setChoice(undefined);
      const order = rows.find(row => row.id === id);
      setMessage(order?.state === "PAID" ? tr("Ödeme doğrulandı. Bakiyen güncellendi.","Payment verified. Balance updated.") : tr("Ödeme tamamlanmadı.","Payment incomplete."));
    } catch {
      setMessage(tr("Ödeme doğrulanamadı. Aynı siparişi tekrar kontrol et.","Could not confirm payment. Check the same order again."));
    } finally { setBusy(false); }
  }

  return <>
    <section>
      <small>{tr("TEST MAĞAZASI ·","TEST STORE ·")} {catalog && provider(catalog.provider)}</small>
      <h2>{tr("Kredi paketleri","Credit packs")}</h2>
      <p>{tr("Gerçek tahsilat yapılmaz. Krediler yalnızca bu prototipte geçerlidir.","No real charges. Credits only apply to this prototype.")}</p>
      {!verified && <p>{tr("Satın almak için önce hesabındaki e-posta adresini doğrula.","Verify your email before purchasing.")}</p>}
      {catalog?.provider === "DISABLED" && <p>{tr("Ödemeler kapalı.","Payments disabled.")}</p>}
      <p>{tr("Free · 3 başlangıç kredisi · Ücretsiz","Free · 3 starter credits · Free")}</p>
      <div className="packs">{catalog?.packs.map(pack => <article key={pack.sku}>
        <small>{pack.title}</small>
        <h2>{pack.credits} {tr("kredi","credits")}</h2>
        <p>{money(pack.price_kurus)}</p>
        <button disabled={catalog?.provider === "DISABLED" || !verified || busy} aria-pressed={choice?.pack.sku === pack.sku}
          onClick={() => {
            if (choice?.pack.sku !== pack.sku) setChoice({ pack, key: crypto.randomUUID() });
            setMessage("");
          }}>{pack.title} {tr("seç","select")}</button>
      </article>)}</div>
      {choice && <article>
        <h3>{tr("Ödeme özeti","Payment summary")}</h3>
        <p>{choice.pack.title} · {choice.pack.credits} {tr("kredi ·","credits ·")} {money(choice.pack.price_kurus)}</p>
        <p>{catalog?.provider === "MOCK" ? tr("Kart bilgisi gerekmez.","No card required.") :
          tr("iyzico test sayfasında yalnızca test kartı kullan.","Use test cards only on the iyzico test page.")}</p>
        <button className="accent" disabled={busy} onClick={() => checkout()}>
          {catalog?.provider === "MOCK" ? tr("Test ödemesini onayla","Confirm test payment") : tr("iyzico sandbox’a git","Open iyzico sandbox")}
        </button>
      </article>}
      <p role="status">{message}</p>
    </section>
    <section>
      <h2>{tr("Ödeme geçmişi","Payment history")}</h2>
      {!orders.length && <p>{tr("Henüz sipariş yok.","No orders yet.")}</p>}
      {orders.map(row => <article key={row.id}>
        <b>{labels[row.state]}</b> · {row.credits} {tr("kredi ·","credits ·")} {money(row.price_kurus)}
        <p>{new Date(row.created_at).toLocaleString(tr("tr-TR","en-US"))} · {provider(row.provider)} · {row.id}</p>
        {catalog?.provider === row.provider && row.state === "PENDING" && <button disabled={busy} onClick={() => checkout(row.id)}>
          {row.provider === "MOCK" ? tr("Test ödemesini tamamla","Complete test payment") : tr("Ödemeyi kontrol et","Check payment")}
        </button>}
      </article>)}
    </section>
  </>;
}

export function SalesReport() {
  const [report, setReport] = useState<Sales>();
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    api<Sales>("admin/sales").then(setReport).catch(() => setMessage(tr("Rapor alınamadı.","Report unavailable.")));
  }, []);
  async function change(id: string, action: string, reference?: string) {
    if (action !== "check" && !window.confirm(tr("Sipariş durumunu ve kullanıcının test bakiyesini güncellemek istiyor musun?","Update the order status and test balance?"))) return;
    setBusy(true);
    try {
      await api("admin/sales/" + id + "/" + action, {reference});
      setMessage(tr("Sipariş güncellendi.","Order updated."));
    } catch {
      setMessage(tr("İşlem doğrulanamadı. İade bekliyorsa sağlayıcı kaydını kontrol et.","Could not verify. Check pending refunds with the provider."));
    } finally {
      try { setReport(await api<Sales>("admin/sales")); }
      catch { setMessage(tr("Rapor alınamadı.","Report unavailable.")); }
      setBusy(false);
    }
  }
  return <section>
    <small>{tr("YÖNETİCİ · TEST VERİLERİ","ADMIN · TEST DATA")}</small>
    <h2>{tr("Satış ve gelir","Sales and revenue")}</h2>
    {report?.totals.map(t => <article key={t.provider}>
      <b>{provider(t.provider)} · {t.sales} {tr("satış","sales")}</b>
      <h2>Net {money(t.net)}</h2>
      <p>{tr("Brüt","Gross")} {money(t.gross)} {tr("· İade","· Refund")} {money(t.refunded)} {tr("· Ters ibraz","· Chargeback")} {money(t.disputes)}</p>
    </article>)}
    <p role="status">{message}</p>
    {report?.orders.map(row => <article key={row.id}>
      <b>{row.email}</b> · {money(row.price_kurus)} · {labels[row.state]}
      <p>{provider(row.provider)} · {row.id} · {row.payment_id}</p>
      {row.state === "PENDING" && row.provider === "IYZICO_SANDBOX" && <>
        <p>{row.checks} {tr("doğrulama denemesi ·","verification attempts ·")} {row.checks >= 24 ? tr("Manuel kontrol gerekli","Manual review required") :
          tr("Sonraki kontrol ","Next check ") + new Date(row.next_check).toLocaleString(tr("tr-TR","en-US"))}</p>
        <button disabled={busy} onClick={() => change(row.id,"check")}>{tr("Sağlayıcıdan doğrula","Verify with provider")}</button>
      </>}
      {row.state === "PAID" && <button disabled={busy} onClick={() => change(row.id,"refund")}>{tr("Tam iade","Full refund")}</button>}
      {["PAID","REFUND_PENDING"].includes(row.state) && <details>
        <summary>{row.state === "PAID" ? tr("Ters ibraz kaydet","Record chargeback") : tr("Sağlayıcıda doğrulanmış iadeyi kaydet","Record provider-confirmed refund")}</summary>
        <form onSubmit={e => {
          e.preventDefault();
          void change(row.id, row.state === "PAID" ? "chargeback" : "reconcile",
            String(new FormData(e.currentTarget).get("reference")));
        }}>
          <label>{tr("Sağlayıcı kayıt numarası","Provider reference")}<input name="reference" required minLength={4} maxLength={80} /></label>
          <button disabled={busy}>{tr("Onaylı kaydı işle","Apply confirmed entry")}</button>
        </form>
      </details>}
    </article>)}
  </section>;
}
