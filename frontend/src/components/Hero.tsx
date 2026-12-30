import { tr } from "../locale";
import { suggestions } from "../types/suggestions";
export function Hero({
  onSuggest,
  busy,
}: {
  onSuggest: (text: string) => void;
  busy: boolean;
}) {
  return (
    <section className="hero">
      <div className="hero-badge">
        <span>✦</span> {tr("Kod yazmak hiç bu kadar kolay olmamıştı.","Coding has never been this easy.")}
      </div>
      <h1>
        {tr("Bugün","What are we")}
        <br />
        <em>{tr("ne kodluyoruz?","coding today?")}</em>
      </h1>
      <h2>
        {tr("Sen söyle, Can kodlasın.","You describe it, Can codes it.")} <span>☕️</span>
      </h2>
      <p>
        {tr("Fikirlerini gerçeğe dönüştüren yapay zeka kod asistanı.","Your AI coding assistant turns ideas into reality.")}
        <br />
        {tr("Clinecan analiz eder, planlar, kod yazar ve senin için doğrular.","Clinecan analyzes, plans, writes and verifies your code.")}
      </p>
      <div className="suggestions">
        {suggestions.map((s, i) => (
          <button key={s} disabled={busy} onClick={() => onSuggest(s)}>
            <span>{["◷", "⌘", "☷", "◇"][i]}</span>
            {s}
            <span>↗</span>
          </button>
        ))}
      </div>
    </section>
  );
}
