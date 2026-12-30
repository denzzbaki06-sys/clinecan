import { tr, pageTitle } from "../locale";
import type { AgentResponse } from "../types/agent";
export type Page = "Ana Sayfa" | "Projelerim" | "Şablonlar" | "Ayarlar";
export function Sidebar({
  page,
  onPage,
  onNew,
  history,
  onSelect,
  busy,
}: {
  page: Page;
  onPage: (p: Page) => void;
  onNew: () => void;
  history: AgentResponse[];
  onSelect: (r: AgentResponse) => void;
  busy: boolean;
}) {
  return (
    <aside className="sidebar">
      <div className="brand">
        <div className="brand-row">
          <span className="brand-mark">
            c<span>›</span>
          </span>
          <strong>
            Clinecan<span className="brand-dot">.</span>
          </strong>
        </div>
        <p>{tr("Sen söyle, Can kodlasın. ☕️","You describe it, Can codes it. ☕️")}</p>
        <small>Autonomous AI Coding Agent</small>
      </div>
      <button className="new-project" onClick={onNew} disabled={busy}>
        <span>＋</span> {tr("Yeni Proje","New project")} <kbd>↗</kbd>
      </button>
      <nav aria-label={tr("Ana menü","Main menu")}>
        {(["Ana Sayfa", "Projelerim", "Şablonlar", "Ayarlar"] as Page[]).map(
          (p, i) => (
            <button
              key={p}
              onClick={() => onPage(p)}
              className={page === p ? "nav-item active" : "nav-item"}
            >
              <span aria-hidden="true">{["⌂", "▦", "◈", "⚙"][i]}</span>
              {pageTitle(p)}
              {p === page && <i />}
            </button>
          ),
        )}
      </nav>
      <div className="recent">
        <div className="eyebrow">
          {tr("SON PROJELER","RECENT PROJECTS")} <span>{history.length.toString().padStart(2, "0")}</span>
        </div>
        {history.length ? (
          history.map((r, i) => (
            <button
              key={i}
              disabled={busy}
              onClick={() => onSelect(r)}
              title={r.originalPrompt}
            >
              <span>⌁</span>
              {r.originalPrompt.slice(0, 27)}
            </button>
          ))
        ) : (
          <p>
            {tr("İlk fikrin burada yerini alsın.","Your first idea belongs here.")}
            <br />
            <span>{tr("Bir kahve, yeni bir başlangıç.","A coffee, a fresh start.")}</span>
          </p>
        )}
      </div>
      <div className="pro-card">
        <span className="pro-label">{tr("BİR SEVİYE DAHA İLERİ","LEVEL UP")}</span>
        <h3>
          Clinecan <em>Pro</em>
          <span>✦</span>
        </h3>
        <p>
          {tr("Büyük fikirler için","Big ideas need")}
          <br />
          {tr("biraz daha fazla kahve.","a little more coffee.")}
        </p>
        <div>
          {tr("Çok yakında","Coming soon")} <span>↗</span>
        </div>
      </div>
      <div className="sidebar-footer">
        <span className="avatar">D</span>
        <div>
          {tr("Geliştirici alanı","Developer area")}<small>{tr("Yerel çalışma alanı","Local workspace")}</small>
        </div>
        <span className="online-dot" />
      </div>
    </aside>
  );
}
