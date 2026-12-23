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
  CREATING: "Hazırlanıyor", PENDING: "Ödeme bekleniyor", PAID: "Ödendi", FAILED: "Başarısız",
  REFUNDED: "İade edildi", CHARGEBACK: "Ters ibraz", REFUND_PENDING: "İade doğrulanıyor",
};
const money = (kurus: number) => (kurus / 100).toLocaleString("tr-TR", {style:"currency", currency:"TRY"});
const provider = (name: string) => name === "DISABLED" ? "Kapalı" : name === "MOCK" ? "Simülasyon" : "iyzico sandbox";

export default function Store({ verified, refresh }: { verified: boolean; refresh: () => Promise<void> }) {
  const [catalog, setCatalog] = useState<Catalog>();
  const [orders, setOrders] = useState<Order[]>([]);
  const [choice, setChoice] = useState<{pack: Pack; key: string}>();
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState("");
  useEffect(() => {
    Promise.all([api<Catalog>("payments/catalog"), api<Order[]>("payments/orders")])
      .then(([data, rows]) => { setCatalog(data); setOrders(rows); })
      .catch(() => setMessage("Mağaza yüklenemedi."));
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
      setMessage(order?.state === "PAID" ? "Ödeme doğrulandı. Bakiyen güncellendi." : "Ödeme tamamlanmadı.");
    } catch {
      setMessage("Ödeme doğrulanamadı. Aynı siparişi tekrar kontrol et.");
    } finally { setBusy(false); }
  }

  return <>
    <section>
      <small>TEST MAĞAZASI · {catalog && provider(catalog.provider)}</small>
      <h2>Kredi paketleri</h2>
      <p>Gerçek tahsilat yapılmaz. Krediler yalnızca bu prototipte geçerlidir.</p>
      {!verified && <p>Satın almak için önce hesabındaki e-posta adresini doğrula.</p>}
      {catalog?.provider === "DISABLED" && <p>Ödemeler kapalı.</p>}
      <p>Free · 3 başlangıç kredisi · Ücretsiz</p>
      <div className="packs">{catalog?.packs.map(pack => <article key={pack.sku}>
        <small>{pack.title}</small>
        <h2>{pack.credits} kredi</h2>
        <p>{money(pack.price_kurus)}</p>
        <button disabled={catalog?.provider === "DISABLED" || !verified || busy} aria-pressed={choice?.pack.sku === pack.sku}
          onClick={() => {
            if (choice?.pack.sku !== pack.sku) setChoice({ pack, key: crypto.randomUUID() });
            setMessage("");
          }}>{pack.title} seç</button>
      </article>)}</div>
      {choice && <article>
        <h3>Ödeme özeti</h3>
        <p>{choice.pack.title} · {choice.pack.credits} kredi · {money(choice.pack.price_kurus)}</p>
        <p>{catalog?.provider === "MOCK" ? "Kart bilgisi gerekmez." :
          "iyzico test sayfasında yalnızca test kartı kullan."}</p>
        <button className="accent" disabled={busy} onClick={() => checkout()}>
          {catalog?.provider === "MOCK" ? "Test ödemesini onayla" : "iyzico sandbox’a git"}
        </button>
      </article>}
      <p role="status">{message}</p>
    </section>
    <section>
      <h2>Ödeme geçmişi</h2>
      {!orders.length && <p>Henüz sipariş yok.</p>}
      {orders.map(row => <article key={row.id}>
        <b>{labels[row.state]}</b> · {row.credits} kredi · {money(row.price_kurus)}
        <p>{new Date(row.created_at).toLocaleString("tr-TR")} · {provider(row.provider)} · {row.id}</p>
        {catalog?.provider === row.provider && row.state === "PENDING" && <button disabled={busy} onClick={() => checkout(row.id)}>
          {row.provider === "MOCK" ? "Test ödemesini tamamla" : "Ödemeyi kontrol et"}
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
    api<Sales>("admin/sales").then(setReport).catch(() => setMessage("Rapor alınamadı."));
  }, []);
  async function change(id: string, action: string, reference?: string) {
    if (action !== "check" && !window.confirm("Sipariş durumunu ve kullanıcının test bakiyesini güncellemek istiyor musun?")) return;
    setBusy(true);
    try {
      await api("admin/sales/" + id + "/" + action, {reference});
      setMessage("Sipariş güncellendi.");
    } catch {
      setMessage("İşlem doğrulanamadı. İade bekliyorsa sağlayıcı kaydını kontrol et.");
    } finally {
      try { setReport(await api<Sales>("admin/sales")); }
      catch { setMessage("Rapor alınamadı."); }
      setBusy(false);
    }
  }
  return <section>
    <small>YÖNETİCİ · TEST VERİLERİ</small>
    <h2>Satış ve gelir</h2>
    {report?.totals.map(t => <article key={t.provider}>
      <b>{provider(t.provider)} · {t.sales} satış</b>
      <h2>Net {money(t.net)}</h2>
      <p>Brüt {money(t.gross)} · İade {money(t.refunded)} · Ters ibraz {money(t.disputes)}</p>
    </article>)}
    <p role="status">{message}</p>
    {report?.orders.map(row => <article key={row.id}>
      <b>{row.email}</b> · {money(row.price_kurus)} · {labels[row.state]}
      <p>{provider(row.provider)} · {row.id} · {row.payment_id}</p>
      {row.state === "PENDING" && row.provider === "IYZICO_SANDBOX" && <>
        <p>{row.checks} doğrulama denemesi · {row.checks >= 24 ? "Manuel kontrol gerekli" :
          "Sonraki kontrol " + new Date(row.next_check).toLocaleString("tr-TR")}</p>
        <button disabled={busy} onClick={() => change(row.id,"check")}>Sağlayıcıdan doğrula</button>
      </>}
      {row.state === "PAID" && <button disabled={busy} onClick={() => change(row.id,"refund")}>Tam iade</button>}
      {["PAID","REFUND_PENDING"].includes(row.state) && <details>
        <summary>{row.state === "PAID" ? "Ters ibraz kaydet" : "Sağlayıcıda doğrulanmış iadeyi kaydet"}</summary>
        <form onSubmit={e => {
          e.preventDefault();
          void change(row.id, row.state === "PAID" ? "chargeback" : "reconcile",
            String(new FormData(e.currentTarget).get("reference")));
        }}>
          <label>Sağlayıcı kayıt numarası<input name="reference" required minLength={4} maxLength={80} /></label>
          <button disabled={busy}>Onaylı kaydı işle</button>
        </form>
      </details>}
    </article>)}
  </section>;
}
